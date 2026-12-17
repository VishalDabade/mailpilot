package com.mailpilot.audience.contact.domain;

import java.util.Set;

/** Whether a contact may get marketing email (project_plan.md section 6). Only SUBSCRIBED may. */
public enum ContactStatus {
    SUBSCRIBED,
    UNSUBSCRIBED,
    /** Double opt-in not confirmed yet (forms, G-01). */
    PENDING,
    BOUNCED,
    COMPLAINED,
    SUPPRESSED;

    /** The statuses a person may set by hand; the others are set by the system. */
    public static final Set<ContactStatus> SET_BY_HAND = Set.of(SUBSCRIBED, UNSUBSCRIBED);
}
