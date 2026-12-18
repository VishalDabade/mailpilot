package com.mailpilot.campaign.campaign.application;

import com.mailpilot.campaign.campaign.application.CampaignViews.AudienceView;
import com.mailpilot.campaign.campaign.application.CampaignViews.CampaignView;
import com.mailpilot.campaign.campaign.application.CampaignViews.Changes;
import com.mailpilot.campaign.campaign.application.CampaignViews.Checklist;
import com.mailpilot.campaign.campaign.domain.Audience;
import com.mailpilot.campaign.campaign.domain.Campaign;
import com.mailpilot.campaign.campaign.domain.CampaignRepository;
import com.mailpilot.campaign.campaign.domain.CampaignStatus;
import com.mailpilot.campaign.campaign.domain.SendMode;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.notify.NotificationRequest;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Campaigns (D-03): drafts built section by section: To (lists, groups and segments, and ones left out),
 * From (a sender), Subject and preview text, Send time and Content (the campaign's own email in
 * content-service). Only drafts change; archived campaigns are kept out of the way until restored. A
 * role may give the campaign permissions for one's own campaigns only (OWN): others are "not found".
 */
@Service
public class CampaignService {

    public static final String VIEW = "campaign.campaign.view";
    public static final String UPDATE = "campaign.campaign.update";
    public static final String DELETE = "campaign.campaign.delete";
    public static final String DEFAULT_NAME = "Untitled campaign";
    public static final int MAX_CHOSEN = 20;
    public static final int MAX_SUBJECT = 150;
    public static final int MAX_PREVIEW = 200;
    /** A scheduled time must leave this long to look things over. */
    public static final Duration SCHEDULE_AHEAD = Duration.ofMinutes(5);

    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@<>()\",;:\\\\\\[\\]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");

    private final CampaignRepository campaigns;
    private final EventPublisher events;
    private final Notifier notifier;
    private final Clock clock;

    public CampaignService(CampaignRepository campaigns, EventPublisher events, Notifier notifier, Clock clock) {
        this.campaigns = campaigns;
        this.events = events;
        this.notifier = notifier;
        this.clock = clock;
    }

    // ---- reading

    /**
     * Filters: {@code status} (a status, or ARCHIVED for archived ones; without it archived ones are left
     * out) and {@code owner:eq:me}.
     */
    @Transactional(readOnly = true)
    public Page<CampaignView> list(PageQuery query) {
        return campaigns.findAll(spec(query), query.toPageable()).map(CampaignService::view);
    }

    @Transactional(readOnly = true)
    public CampaignView get(UUID id) {
        return view(find(id, VIEW));
    }

    // ---- changing

    @Transactional
    public CampaignView create(String name) {
        Campaign c = Campaign.create(name(name, DEFAULT_NAME), actorName(), actorEmail());
        return view(campaigns.saveAndFlush(c));
    }

    /** Changes the given sections of a draft. */
    @Transactional
    public CampaignView update(UUID id, long expectedVersion, Changes ch) {
        Campaign c = editable(id, expectedVersion);
        if (ch.setup() != null) {
            c.setup(name(ch.setup().name(), null), description(ch.setup().description()));
        }
        if (ch.recipients() != null) {
            Integer estimate = ch.recipients().estimate();
            if (estimate != null && estimate < 0) {
                throw rule("INVALID_ESTIMATE", "recipients", "The recipient count cannot be negative");
            }
            String summary = trim(ch.recipients().summary(), 300);
            c.sendTo(audience(ch.recipients().audience()), estimate, summary);
        }
        if (ch.from() != null) {
            c.from(from(ch.from()));
        }
        if (ch.subject() != null) {
            String subject = text(ch.subject().subject(), MAX_SUBJECT, "subject", "subject line");
            String preview = text(ch.subject().previewText(), MAX_PREVIEW, "previewText", "preview text");
            c.subject(subject, preview);
        }
        if (ch.sendTime() != null) {
            sendTime(c, ch.sendTime());
        }
        if (ch.content() != null) {
            c.content(ch.content().contentId());
        }
        if (ch.tracking() != null) {
            Boolean opens = ch.tracking().opens();
            Boolean clicks = ch.tracking().clicks();
            c.tracking(opens == null ? c.isTrackOpens() : opens, clicks == null ? c.isTrackClicks() : clicks);
        }
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /** A new draft like this one; {@code contentId} is the copy of its email the caller made, if any. */
    @Transactional
    public CampaignView copy(UUID id, UUID contentId) {
        Campaign source = find(id, VIEW);
        String name = "Copy of " + source.getName();
        Campaign c = source.copy(
                name.length() > 200 ? name.substring(0, 200).trim() : name, contentId, actorName(), actorEmail());
        return view(campaigns.saveAndFlush(c));
    }

    @Transactional
    public CampaignView archive(UUID id, boolean archived) {
        Campaign c = find(id, UPDATE);
        if (archived && c.getArchivedAt() == null) {
            c.archive(Instant.now(clock));
        } else if (!archived) {
            c.restore();
        }
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /**
     * Sends a finished draft now (D-04): it becomes Processing, and delivery-service, with the recipients
     * from audience-service and the email from content-service, sends it and reports back. Scheduled sends
     * come with D-06.
     */
    @Transactional
    public CampaignView send(UUID id, long expectedVersion) {
        Campaign c = ready(id, expectedVersion);
        if (c.getSendMode() == SendMode.SCHEDULED) {
            throw new BusinessRuleException(
                    "SCHEDULED_SEND", "This campaign is set to be scheduled; schedule it, or choose Send now");
        }
        dispatch(c, ownContacts());
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /**
     * Schedules a finished draft (D-06): it goes out by itself at its time, through the same steps as Send.
     * The time must be at least {@link #SCHEDULE_AHEAD} ahead and at most a year.
     */
    @Transactional
    public CampaignView schedule(UUID id, long expectedVersion) {
        Campaign c = ready(id, expectedVersion);
        if (c.getSendMode() != SendMode.SCHEDULED || c.getScheduledAt() == null) {
            throw new BusinessRuleException("NO_TIME", "Choose Schedule and a time under Send time first");
        }
        checkTime(c.getScheduledAt());
        c.schedule(ownContacts());
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /** A new time for a scheduled campaign; it stays scheduled. */
    @Transactional
    public CampaignView reschedule(UUID id, long expectedVersion, Instant at, String zone) {
        Campaign c = scheduled(id, expectedVersion);
        try {
            ZoneId.of(zone == null ? "" : zone.trim());
        } catch (DateTimeException e) {
            throw rule("INVALID_TIME_ZONE", "timeZone", "Choose a time zone");
        }
        if (at == null) {
            throw rule("TIME_REQUIRED", "scheduledAt", "Choose the date and time to send");
        }
        checkTime(at);
        c.sendTime(SendMode.SCHEDULED, at, zone.trim());
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /** Takes a campaign off the schedule: a draft again, to change or send later. */
    @Transactional
    public CampaignView unschedule(UUID id, long expectedVersion) {
        Campaign c = scheduled(id, expectedVersion);
        c.unschedule();
        c.touch(actorName());
        return view(campaigns.saveAndFlush(c));
    }

    /** Sends the scheduled campaigns whose time has come (the timer calls this every minute). */
    @Transactional
    public int dispatchDue() {
        Instant now = Instant.now(clock);
        int sent = 0;
        for (UUID id : campaigns.dueNow(now)) {
            Campaign c = campaigns.findById(id).orElse(null);
            if (c == null || c.getStatus() != CampaignStatus.SCHEDULED) {
                continue;
            }
            dispatch(c, c.getOwnContactsOf());
            campaigns.saveAndFlush(c);
            sent++;
        }
        return sent;
    }

    /** Pauses a send: emails not sent yet wait; resume goes on where it stopped. */
    @Transactional
    public CampaignView pause(UUID id) {
        return control(id, "PAUSE", CampaignStatus.PAUSED, Set.of(CampaignStatus.PROCESSING, CampaignStatus.SENDING));
    }

    @Transactional
    public CampaignView resume(UUID id) {
        return control(id, "RESUME", CampaignStatus.SENDING, Set.of(CampaignStatus.PAUSED));
    }

    /** Stops a send for good: emails not sent yet are not sent. */
    @Transactional
    public CampaignView cancel(UUID id) {
        return control(
                id,
                "CANCEL",
                CampaignStatus.CANCELLED,
                Set.of(CampaignStatus.PROCESSING, CampaignStatus.SENDING, CampaignStatus.PAUSED));
    }

    private CampaignView control(UUID id, String action, CampaignStatus to, Set<CampaignStatus> from) {
        Campaign c = find(id, UPDATE);
        if (!from.contains(c.getStatus())) {
            throw new BusinessRuleException(
                    "NOT_POSSIBLE",
                    "A " + c.getStatus().name().toLowerCase(Locale.ROOT) + " campaign cannot be "
                            + switch (action) {
                                case "PAUSE" -> "paused";
                                case "RESUME" -> "resumed";
                                default -> "cancelled";
                            });
        }
        c.control(to);
        c.touch(actorName());
        campaigns.saveAndFlush(c);
        events.publish(
                SendEvents.CONTROL,
                "campaign/" + c.getId(),
                new SendEvents.Control(c.getSendId(), c.getId(), action, actorName()));
        return view(c);
    }

    /** A finished draft (all five sections). */
    private Campaign ready(UUID id, long expectedVersion) {
        Campaign c = editable(id, expectedVersion);
        Checklist list = checklist(c);
        if (list.done() < 5) {
            throw new BusinessRuleException(
                    "NOT_READY", "Finish all five sections first (" + list.done() + " of 5 are done)");
        }
        return c;
    }

    private Campaign scheduled(UUID id, long expectedVersion) {
        Campaign c = find(id, UPDATE);
        if (!Objects.equals(c.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this campaign; reload it");
        }
        if (c.getStatus() != CampaignStatus.SCHEDULED) {
            throw new BusinessRuleException("NOT_SCHEDULED", "This campaign is not scheduled");
        }
        return c;
    }

    private void checkTime(Instant at) {
        Instant now = Instant.now(clock);
        if (at.isBefore(now.plus(SCHEDULE_AHEAD))) {
            throw rule("TIME_TOO_SOON", "scheduledAt", "Choose a time at least 5 minutes from now");
        }
        if (at.isAfter(now.plus(Duration.ofDays(366)))) {
            throw rule("TIME_TOO_LATE", "scheduledAt", "Choose a time within a year");
        }
    }

    /** The signed-in person's OWN contact scope, or null for all contacts. */
    private static UUID ownContacts() {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly("audience.contact.view"))
                .map(MailPilotPrincipal::userId)
                .orElse(null);
    }

    /** Asks audience, content and delivery to send it now. */
    private void dispatch(Campaign c, UUID ownContactsOf) {
        UUID sendId = UuidV7.generate();
        c.requestSend(sendId, Instant.now(clock));
        Audience a = c.getRecipients();
        Campaign.From f = c.getFrom();
        events.publish(
                SendEvents.SEND_REQUESTED,
                "campaign/" + c.getId(),
                new SendEvents.SendRequested(
                        sendId,
                        c.getId(),
                        c.getName(),
                        c.getCreatedBy(),
                        c.getContentId(),
                        f.senderId(),
                        f.name(),
                        f.email(),
                        f.replyTo(),
                        c.getSubject(),
                        c.getPreviewText(),
                        new SendEvents.Audience(
                                a.lists(),
                                a.groups(),
                                a.segments(),
                                a.excludeLists(),
                                a.excludeGroups(),
                                a.excludeSegments()),
                        ownContactsOf,
                        c.isTrackOpens(),
                        c.isTrackClicks()));
    }

    /** What delivery-service reports about a send; the owner is told when it ends. */
    @Transactional
    public void progress(SendEvents.Progressed p) {
        Campaign c = campaigns.findById(p.campaignId()).orElse(null);
        if (c == null || !Objects.equals(c.getSendId(), p.sendId())) {
            return;
        }
        CampaignStatus status;
        try {
            status = CampaignStatus.valueOf(p.status());
        } catch (IllegalArgumentException | NullPointerException e) {
            return;
        }
        boolean ended = c.getStatus() != status && (status == CampaignStatus.SENT || status == CampaignStatus.FAILED);
        if (c.getStatus() == CampaignStatus.CANCELLED && status != CampaignStatus.CANCELLED) {
            // cancelled here first: delivery only confirms it
            status = CampaignStatus.CANCELLED;
        } else if (c.getStatus() == CampaignStatus.PAUSED && status == CampaignStatus.SENDING) {
            // a report from before the pause took effect
            status = CampaignStatus.PAUSED;
        }
        c.progress(status, p.total(), p.sent(), p.failed(), trim(p.reason(), 500), Instant.now(clock));
        campaigns.saveAndFlush(c);
        if (ended && c.getOwnerEmail() != null) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("campaign", c.getName());
            params.put("sent", String.valueOf(p.sent()));
            params.put("total", String.valueOf(p.total()));
            params.put("failed", String.valueOf(p.failed()));
            params.put("reason", p.reason() == null ? "" : p.reason());
            notifier.notify(
                    status == CampaignStatus.SENT ? "campaign.sent" : "campaign.failed",
                    new NotificationRequest.Recipient(c.getCreatedBy(), c.getOwnerEmail(), c.getOwnerName()),
                    params,
                    "/campaigns/" + c.getId());
        }
    }

    /** Only drafts are deleted, for good (their email is deleted by the caller). */
    @Transactional
    public void delete(UUID id) {
        Campaign c = find(id, DELETE);
        if (c.getStatus() != CampaignStatus.DRAFT) {
            throw new BusinessRuleException("NOT_A_DRAFT", "Only draft campaigns can be deleted; archive it instead");
        }
        campaigns.delete(c);
    }

    // ---- rules

    private Campaign editable(UUID id, long expectedVersion) {
        Campaign c = find(id, UPDATE);
        if (!Objects.equals(c.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this campaign; reload it");
        }
        if (c.getArchivedAt() != null) {
            throw new BusinessRuleException("ARCHIVED", "Restore this campaign before changing it");
        }
        if (c.getStatus() != CampaignStatus.DRAFT) {
            throw new BusinessRuleException("NOT_A_DRAFT", "Only draft campaigns can be changed");
        }
        return c;
    }

    private static Audience audience(AudienceView a) {
        if (a == null) {
            return Audience.NONE;
        }
        Audience out = new Audience(
                ids(a.lists(), "lists"),
                ids(a.groups(), "groups"),
                ids(a.segments(), "segments"),
                ids(a.excludeLists(), "excludeLists"),
                ids(a.excludeGroups(), "excludeGroups"),
                ids(a.excludeSegments(), "excludeSegments"));
        if (overlap(out.lists(), out.excludeLists())
                || overlap(out.groups(), out.excludeGroups())
                || overlap(out.segments(), out.excludeSegments())) {
            throw rule(
                    "SENT_AND_LEFT_OUT", "recipients", "A list, group or segment cannot be both sent to and left out");
        }
        return out;
    }

    private static List<UUID> ids(List<UUID> raw, String field) {
        List<UUID> out = raw == null ? new ArrayList<>() : new ArrayList<>(new LinkedHashSet<>(raw));
        out.removeIf(Objects::isNull);
        if (out.size() > MAX_CHOSEN) {
            throw rule("TOO_MANY_CHOSEN", field, "Choose at most " + MAX_CHOSEN);
        }
        return out;
    }

    private static boolean overlap(List<UUID> a, List<UUID> b) {
        return a.stream().anyMatch(b::contains);
    }

    private static Campaign.From from(CampaignViews.From f) {
        if (f.senderId() == null) {
            return new Campaign.From(null, null, null, null);
        }
        String email = address(f.email(), "email", "The sender's address is missing");
        String name = f.name() == null
                ? ""
                : f.name().replaceAll("[\\p{Cntrl}\"<>]", "").trim();
        if (name.isEmpty() || name.length() > 100) {
            throw rule("INVALID_FROM_NAME", "name", "Enter a From name of at most 100 characters");
        }
        String replyTo = f.replyTo() == null || f.replyTo().isBlank()
                ? null
                : address(f.replyTo(), "replyTo", "Enter a valid reply-to address");
        return new Campaign.From(f.senderId(), name, email, replyTo);
    }

    private void sendTime(Campaign c, CampaignViews.SendTime t) {
        SendMode mode;
        try {
            mode = SendMode.valueOf(t.mode() == null ? "" : t.mode().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_SEND_MODE", "mode", "Choose Send now or Schedule");
        }
        if (mode == SendMode.NOW) {
            c.sendTime(SendMode.NOW, null, null);
            return;
        }
        if (t.scheduledAt() == null) {
            throw rule("TIME_REQUIRED", "scheduledAt", "Choose the date and time to send");
        }
        String zone = t.timeZone() == null ? "" : t.timeZone().trim();
        try {
            ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw rule("INVALID_TIME_ZONE", "timeZone", "Choose a time zone");
        }
        if (t.scheduledAt().isBefore(Instant.now(clock).plus(SCHEDULE_AHEAD))) {
            throw rule("TIME_TOO_SOON", "scheduledAt", "Choose a time at least 5 minutes from now");
        }
        c.sendTime(SendMode.SCHEDULED, t.scheduledAt(), zone);
    }

    static Checklist checklist(Campaign c) {
        Campaign.From f = c.getFrom();
        boolean sendTime = c.getSendMode() == SendMode.NOW || (c.getScheduledAt() != null && c.getTimeZone() != null);
        return new Checklist(
                c.getRecipients().chosen(),
                f.senderId() != null,
                c.getSubject() != null && !c.getSubject().isBlank(),
                sendTime,
                c.getContentId() != null);
    }

    // ---- access

    /** One's own campaigns only, when a role gives the permission for one's own records. */
    private static Optional<UUID> ownerFilter(String permission) {
        return MailPilotSecurity.currentUser()
                .filter(u -> u.ownRecordsOnly(permission))
                .map(MailPilotPrincipal::userId);
    }

    private Campaign find(UUID id, String permission) {
        Campaign c = campaigns.findById(id).orElseThrow(() -> NotFoundException.of("Campaign"));
        ownerFilter(permission).ifPresent(me -> {
            if (!me.equals(c.getCreatedBy())) {
                throw NotFoundException.of("Campaign");
            }
        });
        return c;
    }

    private static Specification<Campaign> spec(PageQuery query) {
        List<Specification<Campaign>> parts = new ArrayList<>();
        ownerFilter(VIEW).ifPresent(me -> parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me)));
        boolean archived = false;
        for (FilterCriterion f : query.filters()) {
            switch (f.field()) {
                case "status" -> {
                    List<CampaignStatus> statuses = new ArrayList<>();
                    for (String v : f.values()) {
                        String s = v.trim().toUpperCase(Locale.ROOT);
                        if (s.equals("ARCHIVED")) {
                            archived = true;
                        } else {
                            try {
                                statuses.add(CampaignStatus.valueOf(s));
                            } catch (IllegalArgumentException e) {
                                throw invalid(f.field());
                            }
                        }
                    }
                    if (!statuses.isEmpty()) {
                        parts.add((root, cq, cb) -> root.get("status").in(statuses));
                    }
                }
                case "owner" -> {
                    UUID me = ActorContext.current().orElseThrow();
                    if (!f.values().equals(List.of("me"))) {
                        throw invalid(f.field());
                    }
                    parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me));
                }
                default -> throw invalid(f.field());
            }
        }
        boolean showArchived = archived;
        parts.add((root, cq, cb) ->
                showArchived ? cb.isNotNull(root.get("archivedAt")) : cb.isNull(root.get("archivedAt")));
        query.search().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(text -> {
            String like = "%"
                    + text.toLowerCase(Locale.ROOT)
                            .replace("\\", "\\\\")
                            .replace("%", "\\%")
                            .replace("_", "\\_")
                    + "%";
            parts.add((root, cq, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), like, '\\'),
                    cb.like(cb.lower(root.get("subject")), like, '\\')));
        });
        return Specification.allOf(parts);
    }

    // ---- helpers

    private static String name(String raw, String fallback) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            if (fallback != null) {
                return fallback;
            }
            throw rule("NAME_REQUIRED", "name", "Give the campaign a name");
        }
        if (n.length() > 200) {
            throw rule("NAME_TOO_LONG", "name", "At most 200 characters");
        }
        return n;
    }

    private static String description(String raw) {
        String d = raw == null ? "" : raw.trim();
        if (d.length() > 1000) {
            throw rule("DESCRIPTION_TOO_LONG", "description", "At most 1,000 characters");
        }
        return d.isEmpty() ? null : d;
    }

    /** One line of text, or null when empty. */
    private static String text(String raw, int max, String field, String what) {
        String t = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
        if (t.length() > max) {
            throw rule("TOO_LONG", field, "The " + what + " can be at most " + max + " characters");
        }
        return t.isEmpty() ? null : t;
    }

    private static String trim(String raw, int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String t = raw.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String address(String raw, String field, String message) {
        String a = raw == null ? "" : raw.trim();
        if (a.length() > 320 || !EMAIL.matcher(a).matches()) {
            throw rule("INVALID_EMAIL", field, message);
        }
        return a;
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    private static String actorEmail() {
        return MailPilotSecurity.currentUser().map(MailPilotPrincipal::email).orElse(null);
    }

    static CampaignView view(Campaign c) {
        Audience a = c.getRecipients();
        Campaign.From f = c.getFrom();
        Checklist list = checklist(c);
        return new CampaignView(
                c.getId(),
                c.getName(),
                c.getDescription(),
                c.getType(),
                c.getStatus().name(),
                c.getArchivedAt() != null,
                new AudienceView(
                        a.lists(), a.groups(), a.segments(), a.excludeLists(), a.excludeGroups(), a.excludeSegments()),
                c.getRecipientsEstimate(),
                c.getRecipientsSummary(),
                f.senderId(),
                f.name(),
                f.email(),
                f.replyTo(),
                c.getSubject(),
                c.getPreviewText(),
                new CampaignViews.Tracking(c.isTrackOpens(), c.isTrackClicks()),
                c.getSendMode().name(),
                c.getScheduledAt(),
                c.getTimeZone(),
                c.getContentId(),
                c.getCreatedBy(),
                c.getOwnerName(),
                c.getUpdatedByName(),
                c.getCreatedAt(),
                c.getUpdatedAt(),
                list,
                list.done(),
                c.getVersion() == null ? 0 : c.getVersion(),
                c.getSendRequestedAt() == null
                        ? null
                        : new CampaignViews.Sending(
                                c.getSendRequestedAt(),
                                c.getSendingStartedAt(),
                                c.getSentAt(),
                                c.getRecipientsTotal(),
                                c.getSentCount(),
                                c.getFailedCount(),
                                c.getFailureReason()));
    }

    private static BadRequestException invalid(String field) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY,
                "invalid value for '" + field + "'",
                List.of(new ApiFieldError(field, "INVALID_VALUE", "invalid value for '" + field + "'")));
    }

    static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
