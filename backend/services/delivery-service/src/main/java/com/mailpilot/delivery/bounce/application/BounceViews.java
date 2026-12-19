package com.mailpilot.delivery.bounce.application;

import java.time.Instant;
import java.util.UUID;

/** What the bounce pages show (T-01). Passwords are never in them. */
public final class BounceViews {

    private BounceViews() {}

    public record MailboxInput(
            String name,
            String host,
            Integer port,
            String security,
            String username,
            String password,
            String folder,
            Boolean enabled,
            String authMethod,
            String tenantId,
            String clientId) {}

    /**
     * @param checkOk the last read worked (null: not read yet)
     * @param reportsFound bounces and complaints found in it so far
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record MailboxView(
            UUID id,
            String name,
            String host,
            int port,
            String security,
            String username,
            String folder,
            boolean enabled,
            String authMethod,
            String tenantId,
            String clientId,
            boolean hasPassword,
            Instant checkedAt,
            Boolean checkOk,
            String checkMessage,
            int reportsFound,
            int repliesFound,
            long version) {}

    /** What reading a mailbox now found. */
    public record ReadResult(
            boolean ok, int emailsRead, int reportsFound, int repliesFound, String message, MailboxView mailbox) {}

    @SuppressWarnings("checkstyle:ParameterNumber")
    public record BounceView(
            UUID id,
            String kind,
            String email,
            UUID campaignId,
            String fromDomain,
            String statusCode,
            String diagnostic,
            String source,
            boolean suppressed,
            Instant occurredAt) {}

    /**
     * A From domain's bounces and complaints over the last {@code days} days.
     *
     * @param level OK, WARN, FAIL, or NONE when nothing was sent
     * @param bounceRate hard and soft bounces per email sent, as a fraction
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record DomainRates(
            String domain,
            int days,
            long sent,
            long hard,
            long soft,
            long blocked,
            long complaints,
            double bounceRate,
            double blockedRate,
            double complaintRate,
            String level,
            String advice) {}
}
