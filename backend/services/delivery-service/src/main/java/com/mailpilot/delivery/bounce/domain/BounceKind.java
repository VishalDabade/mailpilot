package com.mailpilot.delivery.bounce.domain;

/**
 * What went wrong with an email (T-01). HARD: the address does not exist (it is suppressed at once). SOFT:
 * for now: mailbox full, server busy (suppressed after {@code 3} on different sends in 30 days). BLOCKED:
 * refused as spam or by the receiver's policy: about the sender, not the address, so it counts against the
 * From domain and the address is kept. COMPLAINT: the person marked it as spam (suppressed at once).
 */
public enum BounceKind {
    HARD,
    SOFT,
    BLOCKED,
    COMPLAINT
}
