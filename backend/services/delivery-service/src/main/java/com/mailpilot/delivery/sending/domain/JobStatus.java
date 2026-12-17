package com.mailpilot.delivery.sending.domain;

/** WAITING for the email and recipients, READY to send, SENDING, then SENT or FAILED (CANCELLED with D-06). */
public enum JobStatus {
    WAITING,
    READY,
    SENDING,
    /** Stopped for a while (D-06); resume goes on where it stopped. */
    PAUSED,
    SENT,
    FAILED,
    CANCELLED
}
