package com.mailpilot.audience.contact.domain;

/**
 * Why an address is on the suppression list. A contact with a suppressed address gets the matching
 * status: a hard bounce makes it BOUNCED, a complaint COMPLAINED, anything else SUPPRESSED.
 */
public enum SuppressionReason {
    HARD_BOUNCE("Hard bounce", ContactStatus.BOUNCED),
    COMPLAINT("Spam complaint", ContactStatus.COMPLAINED),
    INVALID("Invalid address", ContactStatus.SUPPRESSED),
    MANUAL("Manual", ContactStatus.SUPPRESSED);

    private final String label;
    private final ContactStatus status;

    SuppressionReason(String label, ContactStatus status) {
        this.label = label;
        this.status = status;
    }

    public String label() {
        return label;
    }

    public ContactStatus status() {
        return status;
    }

    /** How an address came onto the list. */
    public enum Source {
        MANUAL,
        IMPORT,
        CONTACT,
        BULK,
        BOUNCE,
        COMPLAINT,
        API
    }
}
