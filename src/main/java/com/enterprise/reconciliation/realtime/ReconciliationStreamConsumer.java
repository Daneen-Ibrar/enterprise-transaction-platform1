package com.enterprise.reconciliation.realtime;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Consumes settled-transaction messages from a Redis Stream.
 *
 * Runs on a scheduler (every 2s by default) rather than a long-polling
 * thread — simpler to operate, easy to pause by flipping a flag, and
 * respects the pod lifecycle.
 *
 * Consumer groups provide at-least-once delivery: if this pod dies
 * mid-processing, another consumer (or this one after restart) picks up
 * from the last-acked message.
 *
 * Startup:
 *   Redis rejects XGROUP CREATE if the stream key does not exist. On a
 *   fresh deployment the stream is only created when the first publisher
 *   writes to it, so the consumer creates it explicitly before calling
 *   createGroup. The seed message is harmless — the listener skips it as
 *   a no-op because it has no valid transactionId, and the message is
 *   ack'd immediately.
 */
@Component
public class ReconciliationStreamConsumer {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationStreamConsumer.class);

    private final StringRedisTemplate redis;
    private final RealtimeReconciliationProperties properties;
    private final RealtimeReconciliationListener listener;

    private volatile boolean started = false;

    public ReconciliationStreamConsumer(StringRedisTemplate redis,
                                        RealtimeReconciliationProperties properties,
                                        RealtimeReconciliationListener listener) {
        this.redis = redis;
        this.properties = properties;
        this.listener = listener;
    }

    @PostConstruct
    public void init() {
        if (!properties.isEnabled() || !properties.isStreamEnabled()) {
            log.info("Realtime reconciliation stream consumer DISABLED (properties)");
            return;
        }

        String stream = properties.getStreamName();
        String group  = properties.getConsumerGroup();

        // ---- 1. Ensure the stream exists -------------------------------
        // Redis XGROUP CREATE fails with "The XGROUP subcommand requires the
        // key to exist" if the stream has never been written to. This
        // happens on a fresh deploy: no payments have settled yet, so
        // ReconciliationStreamPublisher has never called XADD.
        try {
            Boolean exists = redis.hasKey(stream);
            if (Boolean.FALSE.equals(exists)) {
                Map<String, String> seed = new HashMap<>();
                seed.put("seed", "true");
                redis.opsForStream().add(
                        StreamRecords.string(seed).withStreamKey(stream));
                log.info("Created reconciliation stream {} with seed message", stream);
            }
        } catch (Exception e) {
            log.warn("Could not check/create reconciliation stream {}: {} — will still attempt group creation",
                    stream, describe(e));
            // Continue; createGroup may still work if a concurrent publisher
            // created the stream between our check and createGroup.
        }

        // ---- 2. Create the consumer group ------------------------------
        try {
            redis.opsForStream().createGroup(stream, ReadOffset.from("0"), group);
            log.info("Realtime reconciliation stream consumer started: stream={}, group={}",
                    stream, group);
            started = true;
        } catch (Exception e) {
            String msg = describe(e);
            if (msg.contains("BUSYGROUP")) {
                log.info("Reconciliation consumer group already exists: {}", group);
                started = true;
            } else {
                // ✅ Log the root cause, not just "Error in execution".
                //    Lettuce wraps Redis errors in a generic exception; the
                //    actual Redis response is in the cause chain.
                log.warn("Could not create reconciliation consumer group: {} ({}), poll will be disabled until app restart",
                        msg, e.getClass().getSimpleName());
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        started = false;
    }

    /**
     * Every 2 seconds: read up to 10 new messages from the stream, process
     * each, ack it. Batching keeps Redis round-trips low.
     */
    @Scheduled(fixedDelayString = "${app.reconciliation.realtime.poll-ms:2000}")
    public void poll() {
        if (!started) {
            return;
        }
        try {
            List<MapRecord<String, Object, Object>> messages = redis.opsForStream().read(
                    Consumer.from(properties.getConsumerGroup(), properties.getConsumerName()),
                    StreamReadOptions.empty().count(10).block(Duration.ofMillis(500)),
                    StreamOffset.create(properties.getStreamName(), ReadOffset.lastConsumed()));

            if (messages == null || messages.isEmpty()) {
                return;
            }

            for (MapRecord<String, Object, Object> msg : messages) {
                Long transactionId = null;
                Long tenantId = null;
                try {
                    Map<Object, Object> fields = msg.getValue();

                    // ✅ Skip seed messages — the stream-creation seed has
                    //    no transactionId, and we should not attempt to
                    //    reconcile it.
                    if (fields.containsKey("seed")) {
                        redis.opsForStream().acknowledge(
                                properties.getStreamName(),
                                properties.getConsumerGroup(),
                                msg.getId());
                        continue;
                    }

                    transactionId = Long.parseLong(String.valueOf(fields.get("transactionId")));
                    tenantId = Long.parseLong(String.valueOf(fields.get("tenantId")));

                    // Idempotency: the in-process listener may have already
                    // processed this. handleInternal's existsRecent check
                    // guards against duplicate details.
                    listener.handleInternal(transactionId, tenantId);

                    redis.opsForStream().acknowledge(
                            properties.getStreamName(),
                            properties.getConsumerGroup(),
                            msg.getId());
                } catch (Exception e) {
                    log.error("Failed to process recon stream message {} (tx {}): {}",
                            msg.getId(), transactionId, describe(e));
                    // Do NOT ack — message will be redelivered on next poll.
                }
            }
        } catch (Exception e) {
            log.warn("Recon stream poll error: {}", describe(e));
        }
    }

    /**
     * Walk the cause chain to extract a meaningful message.
     * Lettuce wraps Redis errors in a generic `RedisSystemException`
     * whose getMessage() is often just "Error in execution"; the actual
     * Redis error text is in getCause().
     */
    private static String describe(Throwable t) {
        if (t == null) return "unknown";
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 5) {
            String m = cur.getMessage();
            if (m != null && !m.isBlank()) {
                if (sb.length() > 0) sb.append(" <- ");
                sb.append(m);
            }
            cur = cur.getCause();
            depth++;
        }
        return sb.length() > 0 ? sb.toString() : t.getClass().getSimpleName();
    }
}