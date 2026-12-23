package com.enterprise.reconciliation.realtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Surfaces realtime reconciliation stats in /actuator/health so ops can
 * see at a glance: is the listener running? how many failures recently?
 */
@Component
public class RealtimeReconciliationHealthIndicator implements HealthIndicator {

    private final RealtimeReconciliationProperties properties;
    private final MeterRegistry meterRegistry;

    public RealtimeReconciliationHealthIndicator(RealtimeReconciliationProperties properties,
                                                  MeterRegistry meterRegistry) {
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public Health health() {
        if (!properties.isEnabled()) {
            return Health.up().withDetail("status", "disabled").build();
        }

        double okCount = value("ok");
        double missingCount = value("missing_ledger");
        double mismatchCount = value("amount_mismatch");

        Health.Builder builder = Health.up()
                .withDetail("enabled", true)
                .withDetail("streamEnabled", properties.isStreamEnabled())
                .withDetail("autoRepair", properties.isAutoRepair())
                .withDetail("checks_ok", okCount)
                .withDetail("checks_missing_ledger", missingCount)
                .withDetail("checks_amount_mismatch", mismatchCount);

        // Surface a warning if there are unexplained mismatches
        if (missingCount > 0 || mismatchCount > 0) {
            builder.withDetail("warning", "Realtime reconciliation has detected discrepancies — see dashboard");
        }
        return builder.build();
    }

    private double value(String result) {
        Counter c = meterRegistry.find("reconciliation.realtime.total")
                .tag("result", result).counter();
        return c != null ? c.count() : 0.0;
    }
}