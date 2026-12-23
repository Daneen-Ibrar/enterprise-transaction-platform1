package com.enterprise.config;

import com.enterprise.reliability.DlqEntryRepository;
import com.enterprise.tenant.TenantRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MetricsConfig {

    @Bean
    public Timer paymentProcessingTimer(MeterRegistry registry) {
        return Timer.builder("payment.processing.time")
                .description("Time taken to process a payment")
                .publishPercentiles(0.5, 0.95, 0.99)
                .sla(java.time.Duration.ofMillis(100),
                     java.time.Duration.ofMillis(500),
                     java.time.Duration.ofSeconds(1))
                .register(registry);
    }

    @Bean
    public Timer refundProcessingTimer(MeterRegistry registry) {
        return Timer.builder("refund.processing.time")
                .description("Time taken to process a refund")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
    }

    @Bean
    public Counter paymentSettledCounter(MeterRegistry registry) {
        return Counter.builder("payment.settled.total")
                .description("Total payments settled successfully")
                .register(registry);
    }

    @Bean
    public Counter paymentFailedCounter(MeterRegistry registry) {
        return Counter.builder("payment.failed.total")
                .description("Total payments that failed")
                .register(registry);
    }

    @Bean
    public Counter webhookDeliveredCounter(MeterRegistry registry) {
        return Counter.builder("webhook.delivered.total")
                .description("Total webhook deliveries attempted")
                .register(registry);
    }

    @Bean
    public Counter webhookFailedCounter(MeterRegistry registry) {
        return Counter.builder("webhook.failed.total")
                .description("Total webhook deliveries that failed")
                .register(registry);
    }

    /**
     * DLQ depth — registered as a Gauge so it reflects the current
     * pending count each time Prometheus scrapes.
     */
    @Bean
    public Gauge dlqPendingGauge(MeterRegistry registry, DlqEntryRepository dlqRepo) {
        return Gauge.builder("dlq.pending.count", dlqRepo, repo -> {
            try {
                return repo.countByStatus("PENDING");
            } catch (Exception e) {
                return 0;
            }
        }).description("Number of PENDING DLQ entries").register(registry);
    }

    @Bean
    public Gauge activeTenantsGauge(MeterRegistry registry, TenantRepository tenantRepo) {
        return Gauge.builder("tenants.active.count", tenantRepo, repo -> {
            try {
                return repo.findAll().stream().filter(t -> t.isActive()).count();
            } catch (Exception e) {
                return 0;
            }
        }).description("Number of active tenants").register(registry);
    }
}