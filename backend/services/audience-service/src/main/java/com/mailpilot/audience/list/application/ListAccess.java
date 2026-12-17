package com.mailpilot.audience.list.application;

import com.mailpilot.audience.list.domain.ContactList;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.util.Optional;
import java.util.UUID;

/**
 * Which lists the caller reaches with a permission: all, or only those they created (OWN scope). Others
 * are "not found". Contacts put on or taken off a list must be ones the caller can see.
 */
final class ListAccess {

    static final String VIEW = "audience.list.view";
    static final String UPDATE = "audience.list.update";
    static final String DELETE = "audience.list.delete";
    static final String CONTACT_VIEW = "audience.contact.view";

    private ListAccess() {}

    /** The creator to filter on, or empty for every record. */
    static Optional<UUID> ownerFilter(String permission) {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(permission))
                .map(MailPilotPrincipal::userId);
    }

    static ContactList check(ContactList l, String permission) {
        ownerFilter(permission).ifPresent(me -> {
            if (!me.equals(l.getCreatedBy())) {
                throw NotFoundException.of("List");
            }
        });
        return l;
    }
}
