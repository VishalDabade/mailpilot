package com.mailpilot.common.audit.event;

public enum AuditAction {
    CREATE,
    UPDATE,
    SOFT_DELETE,
    RESTORE,
    DELETE,
    /** A sensitive value (PAN, Aadhaar …) was shown in full to the actor. */
    REVEAL,
    /** Records left the system in a file. */
    EXPORT,
    /** A restricted record (for example a contact export file) was opened by the actor. */
    VIEW
}
