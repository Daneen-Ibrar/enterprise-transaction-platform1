package com.enterprise.config;

/**
 * Central place for MDC key names. Prevents typos between the filter,
 * the aspects, the logback pattern, and any downstream log aggregation.
 */
public final class MdcKeys {

    private MdcKeys() {}

    public static final String CORRELATION_ID = "correlationId";
    public static final String TENANT_ID      = "tenantId";
    public static final String USER_ID        = "userId";
}