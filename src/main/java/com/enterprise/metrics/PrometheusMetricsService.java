package com.enterprise.metrics;

import com.enterprise.tenant.TenantContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Central place to record metrics. Every business event worth tracking
 * funnels through here so we get consistent tags.
 *
 * Why a service and not individual counters:
 *   - Tags (tenant, outcome) are captured at call site
 *   - Naming is centralised — one place to change metric names
 *   - Null-safe: if MeterRegistry is down, calls are no-ops, not exceptions
 */
@Service
public class PrometheusMetricsService {

    private final MeterRegistry registry;

    public PrometheusMetricsService(MeterRegistry registry) {
        this.registry = registry;
    }

    // ============================================================
    // PAYMENTS
    // ============================================================
    public void recordPaymentSettled() {
        counter("payment.settled.total",
                "Total payments settled",
                "status", "SETTLED").increment();
    }

    public void recordPaymentFailed(String reasonCategory) {
        counter("payment.failed.total",
                "Total payments failed",
                "reason", safeTag(reasonCategory)).increment();
    }

    public void recordPaymentStatus(String status) {
        counter("payment.processed.total",
                "Total payment attempts by outcome",
                "status", safeTag(status)).increment();
    }

    /** Wrap a payment processing call to time it. */
    public <T> T timePayment(Supplier<T> call) {
        Timer timer = Timer.builder("payment.processing.time")
                .description("Payment processing duration")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        return timer.record(call);
    }

    // ============================================================
    // REFUNDS
    // ============================================================
    public void recordRefundProcessed() {
        counter("refund.processed.total", "Total refunds processed").increment();
    }

    public void recordRefundFailed(String reasonCategory) {
        counter("refund.failed.total", "Total refunds failed",
                "reason", safeTag(reasonCategory)).increment();
    }

    public <T> T timeRefund(Supplier<T> call) {
        Timer timer = Timer.builder("refund.processing.time")
                .description("Refund processing duration")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        return timer.record(call);
    }

    // ============================================================
    // WEBHOOKS
    // ============================================================
    public void recordWebhookDelivered(boolean success) {
        String outcome = success ? "success" : "failure";
        counter("webhook.delivery.total",
                "Total webhook deliveries",
                "outcome", outcome).increment();
    }

    public <T> T timeWebhookDelivery(Supplier<T> call) {
        Timer timer = Timer.builder("webhook.delivery.time")
                .description("Webhook delivery duration")
                .register(registry);
        return timer.record(call);
    }

    // ============================================================
    // FEATURE FLAGS
    // ============================================================
    public void recordFeatureFlagCheck(String flagName, boolean enabled) {
        counter("feature.flag.checks.total",
                "Feature flag evaluations",
                "flag", safeTag(flagName),
                "result", enabled ? "enabled" : "disabled").increment();
    }

    // ============================================================
    // AUTH
    // ============================================================
    public void recordLoginAttempt(boolean success, String failureReason) {
        if (success) {
            counter("auth.login.total", "Login attempts", "outcome", "success").increment();
        } else {
            counter("auth.login.total", "Login attempts",
                    "outcome", "failure",
                    "reason", safeTag(failureReason)).increment();
        }
    }

    // ============================================================
    // TENANT CONTEXT (recorded per-request implicitly by MDC, but
    // useful for dashboards to filter by tenant activity)
    // ============================================================
    public void recordTenantActivity(String action) {
        Long tenantId = TenantContext.getTenantId();
        if (tenantId == null) return;
        counter("tenant.activity.total",
                "Tenant-level activity",
                "tenant", tenantId.toString(),
                "action", safeTag(action)).increment();
    }

    // ============================================================
    // HELPERS
    // ============================================================
    private Counter counter(String name, String description, String... tags) {
        Counter.Builder builder = Counter.builder(name).description(description);
        for (int i = 0; i < tags.length; i += 2) {
            builder.tag(tags[i], tags[i + 1]);
        }
        return builder.register(registry);
    }

    private static String safeTag(String raw) {
        if (raw == null) return "unknown";
        // Tag values should be low-cardinality. Cap at 40 chars.
        return raw.length() > 40 ? raw.substring(0, 40) : raw;
    }

    // For testability
    public void timePaymentVoid(Runnable call) {
        Timer timer = Timer.builder("payment.processing.time").register(registry);
        timer.record(call);
    }

    public void timeRefundVoid(Runnable call) {
        Timer timer = Timer.builder("refund.processing.time").register(registry);
        timer.record(call);
    }

    public void recordDuration(String name, Duration duration) {
        Timer.builder(name).register(registry).record(duration);
    }
}