package com.mailpilot.common.security;

import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Access to the current caller for application code (reference {@code HrmsSecurity}). */
public final class MailPilotSecurity {

    private MailPilotSecurity() {}

    public static MailPilotPrincipal currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof MailPilotAuthentication mp) {
            return mp.getPrincipal();
        }
        throw new PermissionDeniedException(ErrorCodes.PERMISSION_DENIED, "No signed-in user.");
    }
}
