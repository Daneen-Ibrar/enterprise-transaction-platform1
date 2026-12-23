package com.enterprise.currency;

import com.enterprise.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-5 regression tests.
 *
 * Old ExchangeRateService cached by "from:to" only, so convert(100, GBP, USD)
 * and convert(500, GBP, USD) returned the same cached amount. These tests
 * verify the rate-cache fix and the throw-on-missing-rate fix.
 *
 * Note on setup: V16 seeded GBP→USD = 1.27. We UPsert to 2.0 rather than
 * delete-then-insert — V54 added `unique_currency_pair`, so a naive insert
 * would violate the constraint.
 */
class ExchangeRateCacheTest extends AbstractIntegrationTest {

    @Autowired ExchangeRateService exchangeRateService;
    @Autowired ExchangeRateRepository exchangeRateRepo;

    @Test
    void convertDifferentAmountsDoesNotShareCache() {
        // Upsert GBP→USD = 2.0
        ExchangeRate rate = exchangeRateRepo
                .findByFromCurrencyAndToCurrency("GBP", "USD")
                .orElseGet(() -> new ExchangeRate("GBP", "USD", new BigDecimal("2.000000")));
        rate.setRate(new BigDecimal("2.000000"));
        exchangeRateRepo.save(rate);

        // First conversion — populates cache
        BigDecimal first = exchangeRateService.convert(
                new BigDecimal("100.00"), "GBP", "USD");
        assertThat(first).isEqualByComparingTo("200.00");

        // Second conversion — if cache key omitted amount, this would be 200.00
        BigDecimal second = exchangeRateService.convert(
                new BigDecimal("500.00"), "GBP", "USD");
        assertThat(second).isEqualByComparingTo("1000.00");
    }

    @Test
    void convertWithNoRateThrows() {
        // P0-5: silent fallback was replaced with a throw.
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> {
            exchangeRateService.convert(new BigDecimal("10.00"), "XYZ", "ABC");
        });
    }
}