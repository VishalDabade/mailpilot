package com.mailpilot.delivery.sending.application;

import java.time.Instant;
import java.util.UUID;

/** What the sending APIs return. */
public final class SendingViews {

    private SendingViews() {}

    /**
     * A campaign's send.
     *
     * @param status WAITING, READY, SENDING, SENT, FAILED
     * @param queued not sent yet (queued or being sent)
     * @param deferred refused for now; tried again later
     * @param bounced refused at once because of the address
     * @param cancelled not sent because the send was cancelled
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record SendView(
            UUID sendId,
            UUID campaignId,
            String status,
            String fromEmail,
            String fromName,
            String providerName,
            int total,
            long queued,
            long sent,
            long deferred,
            long failed,
            long bounced,
            long complained,
            long cancelled,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt,
            String failureReason) {}

    /** One recipient in the sending log; opens and clicks by people (T-02). */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record MessageView(
            UUID id,
            String email,
            String status,
            int attempts,
            Instant sentAt,
            Instant nextAttemptAt,
            String lastError,
            String reply,
            Instant updatedAt,
            Instant openedAt,
            int opens,
            Instant clickedAt,
            int clicks) {}
}
