package com.mailpilot.common.security;

import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Access to the current caller from application code. */
public final class MailPilotSecurity {

    private MailPilotSecurity() {}

    public static Optional<MailPilotPrincipal> currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof MailPilotAuthentication mailpilot
                ? Optional.of(mailpilot.getPrincipal())
                : Optional.empty();
    }

    /** Throws 403 PERMISSION_DENIED unless the caller has at least one of {@code permissions}. */
    public static MailPilotPrincipal requireAny(String... permissions) {
        MailPilotPrincipal user = currentUser()
                .orElseThrow(() -> new PermissionDeniedException(ErrorCodes.PERMISSION_DENIED, "Not authenticated"));
        if (Arrays.stream(permissions).noneMatch(user::hasPermission)) {
            throw new PermissionDeniedException("Requires one of: " + String.join(", ", permissions));
        }
        return user;
    }
}
