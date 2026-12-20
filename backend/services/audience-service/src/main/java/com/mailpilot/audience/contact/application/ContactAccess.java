package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.util.Optional;
import java.util.UUID;

/**
 * Which contacts the caller reaches with a permission: every contact, or only those they created when
 * a role gives it for their own records (OWN scope). Others are "not found", never "forbidden", so
 * their existence is not revealed.
 */
final class ContactAccess {

    static final String VIEW = "audience.contact.view";
    static final String CREATE = "audience.contact.create";
    static final String UPDATE = "audience.contact.update";
    static final String DELETE = "audience.contact.delete";
    static final String LIST_VIEW = "audience.list.view";
    static final String GROUP_VIEW = "audience.group.view";

    private ContactAccess() {}

    /** The creator to filter on, or empty for every contact. */
    static Optional<UUID> ownerFilter(String permission) {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(permission))
                .map(MailPilotPrincipal::userId);
    }

    static Contact check(Contact c, String permission) {
        ownerFilter(permission).ifPresent(me -> {
            if (!me.equals(c.getCreatedBy())) {
                throw NotFoundException.of("Contact");
            }
        });
        return c;
    }
}
