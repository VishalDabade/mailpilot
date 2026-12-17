package com.mailpilot.platform.notification.application;

import com.mailpilot.common.events.notify.NotificationRequest;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.platform.notification.application.NotificationViews.NotificationPage;
import com.mailpilot.platform.notification.application.NotificationViews.NotificationView;
import com.mailpilot.platform.notification.application.NotificationViews.OutgoingEmail;
import com.mailpilot.platform.notification.application.NotificationViews.PreferenceChoice;
import com.mailpilot.platform.notification.application.NotificationViews.PreferenceView;
import com.mailpilot.platform.notification.domain.Notification;
import com.mailpilot.platform.notification.domain.Notification.Message;
import com.mailpilot.platform.notification.domain.NotificationCatalog;
import com.mailpilot.platform.notification.domain.NotificationCatalog.Kind;
import com.mailpilot.platform.notification.domain.NotificationEmail;
import com.mailpilot.platform.notification.domain.NotificationEmailRepository;
import com.mailpilot.platform.notification.domain.NotificationPreference;
import com.mailpilot.platform.notification.domain.NotificationPreferenceRepository;
import com.mailpilot.platform.notification.domain.NotificationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/** The notification centre (F-06): turns requests into notifications and emails, per person's choices. */
@Service
public class NotificationService {

    public static final String KIND_LOCKED = "NOTIFICATION_LOCKED";

    /** The largest id there is: the first page starts below it. */
    private static final UUID NEWEST = new UUID(-1L, -1L);

    private static final Duration KEEP_READ = Duration.ofDays(90);
    private static final Duration KEEP_ANY = Duration.ofDays(365);
    private static final Duration KEEP_EMAIL_RECORDS = Duration.ofDays(30);

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;
    private final NotificationEmailRepository emails;
    private final NotificationTexts texts;
    private final NotificationProperties props;
    private final Clock clock;

    public NotificationService(
            NotificationRepository notifications,
            NotificationPreferenceRepository preferences,
            NotificationEmailRepository emails,
            NotificationTexts texts,
            NotificationProperties props,
            Clock clock) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.emails = emails;
        this.texts = texts;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Delivers one request to each recipient, by their choices. Delivering the same request again adds
     * nothing. An unknown kind is dropped with a warning: retrying would never help.
     */
    @Transactional
    public void deliver(UUID requestId, NotificationRequest request) {
        Optional<Kind> found = NotificationCatalog.find(request.kind());
        if (found.isEmpty()) {
            log.warn("Notification request {} has unknown kind {}; dropped", requestId, request.kind());
            return;
        }
        Kind kind = found.get();
        Instant now = now();
        for (Recipient to : request.recipients()) {
            if (to.userId() == null) {
                continue;
            }
            Channels channels = channels(kind, to.userId());
            Message message = texts.write(kind, to.userId(), request.params(), request.link());
            if (channels.inApp() && !notifications.existsByRequestIdAndUserId(requestId, to.userId())) {
                notifications.save(new Notification(UuidV7.generate(), to.userId(), requestId, message, now));
            }
            if (channels.email()
                    && to.email() != null
                    && !to.email().isBlank()
                    && !emails.existsByRequestIdAndUserId(requestId, to.userId())) {
                emails.save(new NotificationEmail(
                        UuidV7.generate(),
                        requestId,
                        new NotificationEmail.Recipient(to.userId(), to.email().trim(), to.name()),
                        message,
                        appLink(message.link()),
                        now));
            }
        }
    }

    // ---- the person's own notifications

    @Transactional(readOnly = true)
    public NotificationPage page(UUID userId, UUID before, boolean unreadOnly, int size) {
        int limit = Math.clamp(size, 1, 100);
        List<Notification> rows =
                notifications.page(userId, before == null ? NEWEST : before, unreadOnly, Limit.of(limit + 1));
        boolean more = rows.size() > limit;
        List<NotificationView> items =
                rows.stream().limit(limit).map(NotificationService::view).toList();
        return new NotificationPage(
                items, more ? items.getLast().id() : null, notifications.countByUserIdAndReadAtIsNull(userId));
    }

    @Transactional(readOnly = true)
    public long unreadCount(UUID userId) {
        return notifications.countByUserIdAndReadAtIsNull(userId);
    }

    /** Only one's own: someone else's notification is "not found", never "forbidden". */
    @Transactional
    public NotificationView markRead(UUID userId, UUID id) {
        Notification n = notifications
                .findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException(ErrorCodes.NOT_FOUND, "Notification not found"));
        n.markRead(now());
        return view(n);
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return notifications.markAllRead(userId, now());
    }

    // ---- preferences

    @Transactional(readOnly = true)
    public List<PreferenceView> preferences(UUID userId) {
        Map<String, NotificationPreference> own = preferences.findAllByKeyUserId(userId).stream()
                .collect(Collectors.toMap(NotificationPreference::getKind, Function.identity()));
        return NotificationCatalog.ALL.stream()
                .map(kind -> {
                    Channels c = channels(kind, own.get(kind.code()));
                    return new PreferenceView(
                            kind.code(),
                            kind.category().name(),
                            kind.label(),
                            kind.description(),
                            c.inApp(),
                            c.email(),
                            kind.emailAvailable(),
                            kind.locked());
                })
                .toList();
    }

    /** Kinds not listed keep their current choice. Security notices cannot be switched off. */
    @Transactional
    public List<PreferenceView> choose(UUID userId, List<PreferenceChoice> choices) {
        List<ApiFieldError> problems = new ArrayList<>();
        for (int i = 0; i < choices.size(); i++) {
            PreferenceChoice c = choices.get(i);
            Optional<Kind> kind = NotificationCatalog.find(c.kind());
            if (kind.isEmpty()) {
                problems.add(new ApiFieldError("preferences[" + i + "].kind", "UNKNOWN", "Unknown notification"));
            } else if (kind.get().locked() && (!c.inApp() || (kind.get().emailAvailable() && !c.email()))) {
                problems.add(new ApiFieldError(
                        "preferences[" + i + "]", KIND_LOCKED, kind.get().label() + " cannot be switched off"));
            }
        }
        if (!problems.isEmpty()) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "Some choices are not possible", problems);
        }
        Instant now = now();
        for (PreferenceChoice c : choices) {
            Kind kind = NotificationCatalog.find(c.kind()).orElseThrow();
            NotificationPreference p = preferences
                    .findById(new NotificationPreference.Key(userId, kind.code()))
                    .orElseGet(() -> new NotificationPreference(userId, kind.code()));
            p.choose(c.inApp(), kind.emailAvailable() && c.email(), now);
            preferences.save(p);
        }
        return preferences(userId);
    }

    // ---- emails

    /**
     * Sends the emails that are due, at most one batch; a failure waits and tries again later.
     *
     * @return emails sent
     */
    @Transactional
    public int sendDue(EmailSender sender) {
        int sent = 0;
        for (NotificationEmail e : emails.lockDue(now(), props.batchSize())) {
            try {
                sender.send(new OutgoingEmail(
                        e.getId(), e.getToAddress(), e.getToName(), e.getSubject(), e.getBody(), e.getLink()));
                e.sent(now());
                sent++;
            } catch (Exception ex) {
                e.failed(ex.getClass().getSimpleName() + ": " + ex.getMessage(), now());
                log.warn(
                        "Notification email {} ({}) not sent, attempt {}: {}",
                        e.getId(),
                        e.getKind(),
                        e.getAttempts(),
                        ex.getMessage());
            }
        }
        return sent;
    }

    /** Read notifications after 90 days, any after a year, finished email records after 30 days. */
    @Transactional
    public int removeOld() {
        Instant now = now();
        int removed = notifications.deleteOld(now.minus(KEEP_READ), now.minus(KEEP_ANY));
        emails.deleteFinishedBefore(now.minus(KEEP_EMAIL_RECORDS));
        return removed;
    }

    private record Channels(boolean inApp, boolean email) {}

    private Channels channels(Kind kind, UUID userId) {
        return channels(
                kind,
                preferences
                        .findById(new NotificationPreference.Key(userId, kind.code()))
                        .orElse(null));
    }

    /** Security notices always show; email only where this centre sends it. */
    private static Channels channels(Kind kind, NotificationPreference own) {
        boolean inApp = kind.locked() || (own == null ? kind.inAppByDefault() : own.isInApp());
        boolean email = kind.emailAvailable()
                && ((kind.locked() && kind.emailByDefault()) || (own == null ? kind.emailByDefault() : own.isEmail()));
        return new Channels(inApp, email);
    }

    private String appLink(String path) {
        return path == null
                ? null
                : UriComponentsBuilder.fromUri(props.appUrl())
                        .path(path)
                        .build()
                        .toUriString();
    }

    private static NotificationView view(Notification n) {
        return new NotificationView(
                n.getId(),
                n.getKind(),
                n.getCategory(),
                n.getTitle(),
                n.getBody(),
                n.getLink(),
                n.getCreatedAt(),
                n.getReadAt());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
