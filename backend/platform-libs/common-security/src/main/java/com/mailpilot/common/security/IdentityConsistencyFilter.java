package com.mailpilot.common.security;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.error.ErrorCodes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Zero-trust check after token validation (reference {@code IdentityConsistencyFilter}): identity
 * headers set by the gateway must match the token, and a requested workspace must be in the
 * token's {@code ws} claim. Then binds tenant, workspace and actor for the request.
 */
public class IdentityConsistencyFilter extends OncePerRequestFilter {

    public static final String USER_HEADER = "X-User-Id";
    public static final String TENANT_HEADER = "X-Tenant-Id";
    public static final String WORKSPACE_HEADER = "X-Workspace-Id";

    private final SecurityErrorWriter errors;

    public IdentityConsistencyFilter(SecurityErrorWriter errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof MailPilotAuthentication mp)) {
            chain.doFilter(request, response);
            return;
        }
        MailPilotPrincipal me = mp.getPrincipal();

        String userHeader = request.getHeader(USER_HEADER);
        if (userHeader != null && !userHeader.equals(me.userId().toString())) {
            errors.write(
                    request,
                    response,
                    HttpStatus.FORBIDDEN,
                    ErrorCodes.IDENTITY_MISMATCH,
                    "The request identity does not match the token.");
            return;
        }
        String tenantHeader = request.getHeader(TENANT_HEADER);
        String tokenTenant = me.tenantId() == null ? null : me.tenantId().toString();
        if (tenantHeader != null && !tenantHeader.equals(tokenTenant)) {
            errors.write(
                    request,
                    response,
                    HttpStatus.FORBIDDEN,
                    ErrorCodes.TENANT_MISMATCH,
                    "The request tenant does not match the token.");
            return;
        }

        UUID workspaceId = null;
        String workspaceHeader = request.getHeader(WORKSPACE_HEADER);
        if (workspaceHeader != null) {
            workspaceId = parse(workspaceHeader);
            if (workspaceId == null || !me.canUseWorkspace(workspaceId)) {
                errors.write(
                        request,
                        response,
                        HttpStatus.FORBIDDEN,
                        ErrorCodes.WORKSPACE_ACCESS_DENIED,
                        "You do not have access to this workspace.");
                return;
            }
        }

        try (TenantContext.Scope ignored = TenantContext.bind(me.tenantId(), workspaceId, me.userId())) {
            chain.doFilter(request, response);
        }
    }

    private static UUID parse(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
