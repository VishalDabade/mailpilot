package com.mailpilot.common.security.web;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.security.web.AccessDeniedRecorder.AccessDenial;
import com.mailpilot.common.security.web.AccessDeniedRecorder.Outcome;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Enforces {@link RequiresPermission} before a controller method runs. A refusal is recorded (access log), then
 * PermissionDeniedException is thrown and rendered as 403 by the global exception handler.
 */
public class PermissionInterceptor implements HandlerInterceptor {

    private final AccessDeniedRecorder recorder;

    public PermissionInterceptor(AccessDeniedRecorder recorder) {
        this.recorder = recorder;
    }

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
        if (required != null) {
            String[] permissions = required.value();
            boolean allowed = MailPilotSecurity.currentUser()
                    .map(user -> Arrays.stream(permissions).anyMatch(user::hasPermission))
                    .orElse(false);
            if (!allowed) {
                UUID userId = MailPilotSecurity.currentUser()
                        .map(MailPilotPrincipal::userId)
                        .orElse(null);
                recordSafely(AccessDenial.of(request, userId, String.join(",", permissions), Outcome.DENIED));
            }
            MailPilotSecurity.requireAny(permissions);
        }
        return true;
    }

    private void recordSafely(AccessDenial denial) {
        try {
            recorder.record(denial);
        } catch (RuntimeException e) {
            // Recording is best effort: the 403 must still be returned.
        }
    }
}
