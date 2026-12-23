package com.enterprise.security;

import com.enterprise.config.MdcKeys;
import com.enterprise.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Enriches MDC with tenantId and userId AFTER Spring Security has
 * populated the SecurityContext. Runs inside the security filter chain,
 * so unlike CorrelationIdFilter it can see the authenticated principal
 * and the tenant context (if the tenant filter aspect has fired).
 *
 * Ordered just after the security filters so authentication is
 * guaranteed to be complete.
 */
@Component
@Order(Integer.MIN_VALUE + 100)  // just after CorrelationIdFilter
public class MdcContextFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(MdcContextFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated()
                    && !"anonymousUser".equals(auth.getPrincipal())) {
                MDC.put(MdcKeys.USER_ID, auth.getName());
            }

            Long tenantId = TenantContext.getTenantId();
            if (tenantId != null) {
                MDC.put(MdcKeys.TENANT_ID, String.valueOf(tenantId));
            }

            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MdcKeys.USER_ID);
            MDC.remove(MdcKeys.TENANT_ID);
            // correlationId is cleared by CorrelationIdFilter, which wraps this one
        }
    }
}