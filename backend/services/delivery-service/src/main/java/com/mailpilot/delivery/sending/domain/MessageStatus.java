package com.mailpilot.delivery.sending.domain;

/**
 * One recipient's email. SENT: the provider accepted it (whether it was delivered is reported later, T-01).
 * DEFERRED: a temporary refusal, tried again later. BOUNCED: refused for good at once (no such address).
 * FAILED: given up (a permanent error, or temporary ones too many times).
 */
public enum MessageStatus {
    QUEUED,
    SENDING,
    SENT,
    DEFERRED,
    FAILED,
    BOUNCED,
    /** Sent, then marked as spam by the person (T-01). */
    COMPLAINED,
    /** Not sent: its send was cancelled first (D-06). */
    CANCELLED
}
