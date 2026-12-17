package com.mailpilot.audience.group.application;

import com.mailpilot.audience.group.domain.ContactGroup;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import java.util.Optional;
import java.util.UUID;

/**
 * Which groups the caller reaches with a permission: all, or only those they created (OWN scope). Others
 * are "not found". Contacts put in or taken out of a group must be ones the caller can see.
 */
final class GroupAccess {

    static final String VIEW = "audience.group.view";
    static final String CREATE = "audience.group.create";
    static final String UPDATE = "audience.group.update";
    static final String DELETE = "audience.group.delete";
    static final String CONTACT_VIEW = "audience.contact.view";
    static final String LIST_VIEW = "audience.list.view";

    private GroupAccess() {}

    /** The creator to filter on, or empty for every record. */
    static Optional<UUID> ownerFilter(String permission) {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(permission))
                .map(MailPilotPrincipal::userId);
    }

    static ContactGroup check(ContactGroup g, String permission) {
        ownerFilter(permission).ifPresent(me -> {
            if (!me.equals(g.getCreatedBy())) {
                throw NotFoundException.of("Group");
            }
        });
        return g;
    }

    /** Refuses without {@code permission} at all. */
    static void require(String permission, String why) {
        if (!MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission(permission))
                .orElse(false)) {
            throw new PermissionDeniedException(why);
        }
    }

    /** The creator the caller's contacts are limited to, or null for all; without contact access, refused. */
    static UUID contactOwner() {
        require(CONTACT_VIEW, "Seeing contacts is needed to change who is in a group");
        return ownerFilter(CONTACT_VIEW).orElse(null);
    }
}
