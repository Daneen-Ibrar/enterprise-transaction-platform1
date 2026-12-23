package com.enterprise.reconciliation.realtime;

import com.enterprise.events.TransactionSettledEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.HashMap;
import java.util.Map;

/**
 * Publishes each settled transaction to a Redis Stream so the check is
 * durable across JVM restarts. If a pod dies before processing, another
 * pod (or the same pod after restart) will pick the message up from the
 * last ack'd position.
 *
 * This complements the in-process listener: the listener gives <50ms
 * latency; the stream gives at-least-once delivery.
 */
@Component
public class ReconciliationStreamPublisher {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationStreamPublisher.class);

    private final StringRedisTemplate redis;
    private final RealtimeReconciliationProperties properties;

    public ReconciliationStreamPublisher(StringRedisTemplate redis,
                                         RealtimeReconciliationProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Async("reconciliationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTransactionSettled(TransactionSettledEvent event) {
        if (!properties.isEnabled() || !properties.isStreamEnabled()) {
            return;
        }
        if (event.getTransaction() == null
                || event.getTransaction().getId() == null
                || event.getTransaction().getTenantId() == null) {
            return;
        }

        try {
            Map<String, String> fields = new HashMap<>();
            fields.put("transactionId", String.valueOf(event.getTransaction().getId()));
            fields.put("tenantId", String.valueOf(event.getTransaction().getTenantId()));
            fields.put("amount", String.valueOf(event.getTransaction().getAmount()));

            MapRecord<String, String, String> record =
                    StreamRecords.string(fields).withStreamKey(properties.getStreamName());
            redis.opsForStream().add(record);
            log.debug("Published tx {} to stream {}", event.getTransaction().getId(),
                    properties.getStreamName());
        } catch (Exception e) {
            // Never let stream publish failure affect the caller
            log.warn("Failed to publish tx {} to recon stream: {}",
                    event.getTransaction().getId(), e.getMessage());
        }
    }
}