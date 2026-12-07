package com.mailpilot.common.security;

import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Enforces {@link RequiresPermission}; a denial becomes HTTP 403 {@code PERMISSION_DENIED}. Company
 * permissions need a company in the token, so staff accounts are refused on company endpoints instead of
 * reaching code that requires a tenant.
 */
public class PermissionInterceptor implements HandlerInterceptor {

    private static final String PLATFORM_PREFIX = "platform.";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequiresPermission required =
                AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequiresPermission.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequiresPermission.class);
        }
        if (required == null) {
            return true;
        }
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        if (!required.value().startsWith(PLATFORM_PREFIX) && me.tenantId() == null) {
            // Company permissions apply inside a company only; MailPilot staff use the console APIs.
            throw new PermissionDeniedException("This is available to company accounts only.");
        }
        if (!me.hasPermission(required.value())) {
            throw new PermissionDeniedException("You do not have permission to do this.");
        }
        return true;
    }
}
