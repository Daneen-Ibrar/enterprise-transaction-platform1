package com.enterprise.tenant;

/**
 * Thread-local tenant context.
 *
 * IMPORTANT: getTenantId() returns null when the context is unset, NOT 1L.
 * This is by design — see TenantFilterAspect which relies on the null check
 * to know when NOT to enable the filter (e.g. background jobs, schedulers).
 *
 * Any code that expects a tenant MUST call getRequiredTenantId(), which
 * throws if unset. That way, bugs surface loudly instead of silently
 * operating on tenant 1.
 */
public class TenantContext {

    private static final ThreadLocal<Long> currentTenantId = new ThreadLocal<>();

    public static void setTenantId(Long tenantId) {
        if (tenantId != null) {
            currentTenantId.set(tenantId);
        } else {
            currentTenantId.remove();
        }
    }

    /** Returns the current tenant, or null if not set. */
    public static Long getTenantId() {
        return currentTenantId.get();
    }

    /** Returns the current tenant, or throws if not set. */
    public static Long getRequiredTenantId() {
        Long tenantId = currentTenantId.get();
        if (tenantId == null) {
            throw new IllegalStateException(
                    "No tenant in context — this request reached a tenant-scoped operation without authentication");
        }
        return tenantId;
    }

    public static boolean hasTenantId() {
        return currentTenantId.get() != null;
    }

    public static void clear() {
        currentTenantId.remove();
    }
}