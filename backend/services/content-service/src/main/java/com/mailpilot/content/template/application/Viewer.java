package com.mailpilot.content.template.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.security.MailPilotSecurity;
import java.util.UUID;

/**
 * Who is asking, for templates that are not shared: only the person who made one, or a Super Admin, sees it.
 *
 * @param all a Super Admin, who sees every template
 */
record Viewer(UUID id, boolean all) {

    static final String SUPER_ADMIN = "SUPER_ADMIN";

    static Viewer current() {
        UUID id = ActorContext.current().orElseThrow(() -> new IllegalStateException("No signed-in user"));
        boolean all = MailPilotSecurity.currentUser()
                .map(p -> p.roles() != null && p.roles().contains(SUPER_ADMIN))
                .orElse(false);
        return new Viewer(id, all);
    }

    boolean sees(boolean shared, UUID ownerId) {
        return shared || all || id.equals(ownerId);
    }

    boolean mayChangeSharing(UUID ownerId) {
        return all || id.equals(ownerId);
    }
}
