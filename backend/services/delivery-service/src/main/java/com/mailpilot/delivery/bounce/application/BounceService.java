package com.mailpilot.delivery.bounce.application;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.delivery.bounce.domain.BounceEvent;
import com.mailpilot.delivery.bounce.domain.BounceEvent.About;
import com.mailpilot.delivery.bounce.domain.BounceEvent.Source;
import com.mailpilot.delivery.bounce.domain.BounceEventRepository;
import com.mailpilot.delivery.bounce.domain.BounceKind;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bounces and complaints (T-01): each is recorded once, the email it is about is marked, and the address is
 * put on audience-service's suppression list when it should get no more email: at once for a hard bounce or a
 * complaint, after {@link #SOFT_LIMIT} soft bounces on different sends within {@link #SOFT_WINDOW}. A
 * BLOCKED refusal is about the sender (spam filters, policy), so the address is kept.
 */
@Service
public class BounceService {

    public static final int SOFT_LIMIT = 3;
    public static final Duration SOFT_WINDOW = Duration.ofDays(30);
    /** How far back a report that does not name the email is matched by address. */
    static final Duration MATCH_WINDOW = Duration.ofDays(30);

    private final BounceEventRepository bounces;
    private final SendMessageRepository messages;
    private final SendJobRepository jobs;
    private final EventPublisher events;
    private final Clock clock;

    public BounceService(
            BounceEventRepository bounces,
            SendMessageRepository messages,
            SendJobRepository jobs,
            EventPublisher events,
            Clock clock) {
        this.bounces = bounces;
        this.messages = messages;
        this.jobs = jobs;
        this.events = events;
        this.clock = clock;
    }

    /**
     * The server refused an address while sending (in the sending worker's transaction; the email's status is
     * already set). A refused address is a hard bounce unless the words say it was spam filtering or policy;
     * other permanent refusals are recorded only when they are about the sender (BLOCKED).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refusedWhileSending(SendMessage m, SendJob job, UUID providerId, String reply, boolean addressRefused) {
        BounceKind kind = BounceClassifier.classify(null, reply);
        if (addressRefused) {
            kind = kind == BounceKind.BLOCKED ? BounceKind.BLOCKED : BounceKind.HARD;
        } else if (kind != BounceKind.BLOCKED) {
            return;
        }
        Instant now = Instant.now(clock);
        record(
                kind,
                m.getEmail().toLowerCase(Locale.ROOT),
                about(m, job, providerId),
                BounceClassifier.code(reply),
                reply,
                Source.SMTP,
                "smtp:" + m.getId(),
                now,
                now);
    }

    /**
     * A report read from a bounce mailbox. Returns how many bounces or complaints were new. The email it is
     * about is the one MailPilot's header names; without one, the last email sent to the address.
     */
    @Transactional
    public int fromReport(UUID mailboxId, long uid, ReportParser.Report report, Instant receivedAt) {
        Instant now = Instant.now(clock);
        Instant at = receivedAt == null || receivedAt.isAfter(now) ? now : receivedAt;
        SendMessage named = report.messageId() == null
                ? null
                : messages.findById(report.messageId()).orElse(null);
        int recorded = 0;
        for (ReportParser.Recipient r : report.recipients()) {
            if (r.kind() == null) {
                continue;
            }
            SendMessage m = named;
            if (m == null && r.email() != null) {
                m = messages.lastSentTo(r.email(), at.minus(MATCH_WINDOW)).orElse(null);
            }
            String email = m != null ? m.getEmail().toLowerCase(Locale.ROOT) : r.email();
            if (email == null) {
                continue;
            }
            SendJob job = m == null ? null : jobs.findById(m.getJobId()).orElse(null);
            String ref = "imap:" + mailboxId + ":" + (report.reportId() != null ? hash(report.reportId()) : "uid" + uid)
                    + ":" + email;
            BounceEvent e = record(
                    r.kind(),
                    email,
                    m == null ? About.UNKNOWN : about(m, job, m.getProviderId()),
                    r.status() != null ? r.status() : BounceClassifier.code(r.diagnostic()),
                    r.diagnostic(),
                    Source.MAILBOX,
                    ref,
                    at,
                    now);
            if (e == null) {
                continue;
            }
            recorded++;
            if (m != null) {
                if (r.kind() == BounceKind.COMPLAINT) {
                    m.complained(now);
                } else {
                    m.bouncedLater(describe(r.kind(), r.diagnostic()), now);
                }
                messages.save(m);
            }
        }
        return recorded;
    }

    /** Records it once (null when it was recorded before) and asks for suppression when due. */
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    private BounceEvent record(
            BounceKind kind,
            String email,
            About about,
            String code,
            String diagnostic,
            Source source,
            String ref,
            Instant occurredAt,
            Instant now) {
        if (bounces.existsBySourceRef(ref)) {
            return null;
        }
        BounceEvent e = bounces.saveAndFlush(
                BounceEvent.of(kind, email, about, code, diagnostic, source, ref, occurredAt, now));
        String reason = null;
        String note = null;
        switch (kind) {
            case HARD -> {
                reason = "HARD_BOUNCE";
                note = "Hard bounce" + (code == null ? "" : " (" + code + ")");
            }
            case COMPLAINT -> {
                reason = "COMPLAINT";
                note = "Marked a campaign email as spam";
            }
            case SOFT -> {
                if (bounces.softSendsSince(email, occurredAt.minus(SOFT_WINDOW)) >= SOFT_LIMIT) {
                    reason = "HARD_BOUNCE";
                    note = SOFT_LIMIT + " soft bounces within " + SOFT_WINDOW.toDays() + " days"
                            + (code == null ? "" : " (last " + code + ")");
                }
            }
            default -> {
                // BLOCKED is about the sender: the address is kept
            }
        }
        if (reason != null) {
            e.markSuppressed();
            bounces.save(e);
            events.publish(
                    BounceEvents.SUPPRESS_REQUESTED,
                    "address/" + email,
                    new BounceEvents.SuppressRequested(email, reason, cut(note), e.getId()));
        }
        return e;
    }

    static About about(SendMessage m, SendJob job, UUID providerId) {
        String from = job == null ? null : job.getFromEmail();
        String domain = from == null || from.indexOf('@') < 0
                ? null
                : from.substring(from.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        return new About(
                m.getId(),
                m.getJobId(),
                job == null ? null : job.getCampaignId(),
                providerId != null ? providerId : job == null ? null : job.getProviderId(),
                domain);
    }

    private static String describe(BounceKind kind, String diagnostic) {
        String what =
                switch (kind) {
                    case HARD -> "Bounced: the address does not exist";
                    case SOFT -> "Bounced for now (mailbox full or server busy)";
                    case BLOCKED -> "Blocked by the receiving server";
                    case COMPLAINT -> "Marked as spam";
                };
        return diagnostic == null ? what : what + ": " + diagnostic;
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }
}
