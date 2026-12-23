package com.enterprise.api;

import com.enterprise.identity.UserRepository;
import com.enterprise.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Assigns a correlation ID to every request and populates MDC with
 * correlationId, tenantId, and userId so every log line carries them.
 *
 * Ordering:
 *   @Order(Integer.MIN_VALUE) puts this first in the filter chain, so
 *   every subsequent filter (security, api key, etc.) logs with the
 *   correct correlationId already in MDC.
 *
 * Note on tenantId:
 *   At the time this filter runs, TenantContext may not yet be set
 *   (TenantInterceptor sets it later, ApiKeyAuthenticationFilter sets it
 *   slightly later). We therefore ALSO expose a "late" setter that the
 *   interceptor and API filter can call — see MDCTenantSync below.
 *   For the common case, this filter captures whatever is present at
 *   entry (usually null for HTML requests, populated for API requests
 *   because ApiKeyAuthenticationFilter runs before this... wait, no, this
 *   filter runs first. So it's usually null. The MDCTenantSync in the
 *   interceptor handles it.)
 */
@Component
@Order(Integer.MIN_VALUE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    private static final String CORRELATION_HEADER = "X-Correlation-ID";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String correlationId = request.getHeader(CORRELATION_HEADER);
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = UUID.randomUUID().toString();
        }

        MDC.put("correlationId", correlationId);

        // tenantId — best effort at entry. The interceptor refines it.
        Long tenantId = TenantContext.getTenantId();
        if (tenantId != null) {
            MDC.put("tenantId", tenantId.toString());
        }

        // userId — from security context if already authenticated.
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !"anonymousUser".equals(auth.getPrincipal())) {
            MDC.put("userId", auth.getName());
        }

        response.setHeader(CORRELATION_HEADER, correlationId);

        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            MDC.clear();
        }
    }
}