package com.mailpilot.content.template.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.security.MailPilotSecurity;
import java.util.UUID;

/**
 * Who is asking. A template is seen by the person who made it, by everyone when it is shared with the team,
 * and by those whose view permission reaches every record (ALL scope). Changing one is limited the same way:
 * with an OWN-scoped permission, only one's own templates change; shared ones of others are read-only.
 *
 * @param all whether the view permission reaches every template, private ones of others included
 */
record Viewer(UUID id, boolean all) {

    static final String VIEW = "design.template.view";

    static Viewer current() {
        UUID id = ActorContext.current().orElseThrow(() -> new IllegalStateException("No signed-in user"));
        boolean all = MailPilotSecurity.currentUser()
                .map(p -> p.hasPermission(VIEW) && !p.ownRecordsOnly(VIEW))
                .orElse(false);
        return new Viewer(id, all);
    }

    boolean sees(boolean shared, UUID ownerId) {
        return shared || all || id.equals(ownerId);
    }

    /** Whether {@code permission} lets the asker change a template made by {@code ownerId}. */
    boolean mayChange(String permission, UUID ownerId) {
        return id.equals(ownerId) || MailPilotSecurity.ownerLimit(permission).isEmpty();
    }

    boolean mayChangeSharing(UUID ownerId) {
        return id.equals(ownerId) || (all && mayChange("design.template.update", ownerId));
    }
}
