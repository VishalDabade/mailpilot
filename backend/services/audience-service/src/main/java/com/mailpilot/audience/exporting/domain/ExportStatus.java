package com.mailpilot.audience.exporting.domain;

/** Queued → running → done (file kept 7 days, then expired) or failed. */
public enum ExportStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    EXPIRED
}
