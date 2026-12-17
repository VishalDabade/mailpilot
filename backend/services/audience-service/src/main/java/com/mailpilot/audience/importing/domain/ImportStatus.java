package com.mailpilot.audience.importing.domain;

/** Uploaded → (started) queued → running → done, failed or cancelled. The run is updated with queries, not through the entity, so cancelling never clashes with progress. */
public enum ImportStatus {
    UPLOADED,
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED;

    public boolean finished() {
        return this == DONE || this == FAILED || this == CANCELLED;
    }
}
