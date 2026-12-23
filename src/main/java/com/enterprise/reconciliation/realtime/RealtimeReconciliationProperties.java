package com.enterprise.reconciliation.realtime;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * All realtime-reconciliation behaviour is configurable via application.yml
 * (or env vars). Defaults favour safety: async, auto-repair on, stream on.
 */
@Component
@ConfigurationProperties(prefix = "app.reconciliation.realtime")
public class RealtimeReconciliationProperties {

    /** Master switch. Feature flag RECONCILIATION_REALTIME is checked too. */
    private boolean enabled = true;

    /** If true, MISSING_LEDGER is auto-repaired immediately (with webhook alert). */
    private boolean autoRepair = true;

    /** If true, use Redis Streams for durability across JVM restarts. */
    private boolean streamEnabled = true;

    /** Redis stream name (only used if streamEnabled). */
    private String streamName = "recon:transactions";

    /** Consumer group name (only used if streamEnabled). */
    private String consumerGroup = "recon-consumers";

    /** Consumer name within the group (set per-pod). */
    private String consumerName = "consumer-1";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isAutoRepair() { return autoRepair; }
    public void setAutoRepair(boolean autoRepair) { this.autoRepair = autoRepair; }
    public boolean isStreamEnabled() { return streamEnabled; }
    public void setStreamEnabled(boolean streamEnabled) { this.streamEnabled = streamEnabled; }
    public String getStreamName() { return streamName; }
    public void setStreamName(String streamName) { this.streamName = streamName; }
    public String getConsumerGroup() { return consumerGroup; }
    public void setConsumerGroup(String consumerGroup) { this.consumerGroup = consumerGroup; }
    public String getConsumerName() { return consumerName; }
    public void setConsumerName(String consumerName) { this.consumerName = consumerName; }
}