package com.mailpilot.delivery.tracking.application;

import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.delivery.sender.domain.SendingDomainRepository;
import com.mailpilot.delivery.sending.application.PersonalizedLinks;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.sending.domain.SendMessage;
import com.mailpilot.delivery.sending.domain.SendMessageRepository;
import com.mailpilot.delivery.tracking.application.TrackedHtml.Prepared;
import com.mailpilot.delivery.tracking.application.TrackingTokens.Tracked;
import com.mailpilot.delivery.tracking.domain.TrackEvent;
import com.mailpilot.delivery.tracking.domain.TrackEventRepository;
import java.net.InetAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Open and click tracking (T-02). When sending, {@link #forSend} makes a send's email trackable; each
 * recipient then gets their own signed open image and click links. When those are loaded, the open or
 * click is recorded with what it came from (device, system, browser, country and city; never the IP
 * address). Machines (image proxies loading ahead, link scanners, programs) are recorded but counted
 * apart. A click leads only to a link that was in the email.
 */
@Service
public class TrackingService {

    /** A send's email made trackable; {@link #finish} gives each recipient's own. */
    public static final class ForSend {

        private final Prepared prepared;
        private final String base;
        private final boolean opens;
        private final boolean clicks;
        private final TrackingTokens tokens;

        ForSend(Prepared prepared, String base, boolean opens, boolean clicks, TrackingTokens tokens) {
            this.prepared = prepared;
            this.base = base;
            this.opens = opens;
            this.clicks = clicks;
            this.tokens = tokens;
        }

        /** The HTML to personalize (its links are placeholders when clicks are tracked). */
        public String html() {
            return prepared.html();
        }

        /** One recipient's personalized email with their click links and open image. */
        public String finish(String personalized, UUID messageId) {
            return TrackedHtml.finish(
                    personalized,
                    clicks ? n -> base + "/t/c/" + tokens.click(messageId, n) : null,
                    opens ? base + "/t/o/" + tokens.open(messageId) : null);
        }
    }

    private final TrackEventRepository events;
    private final SendMessageRepository messages;
    private final SendJobRepository jobs;
    private final SendingDomainRepository domains;
    private final EventPublisher publisher;
    private final GeoIp geo;
    private final TrackingProperties props;
    private final TrackingTokens tokens;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public TrackingService(
            TrackEventRepository events,
            SendMessageRepository messages,
            SendJobRepository jobs,
            SendingDomainRepository domains,
            EventPublisher publisher,
            GeoIp geo,
            TrackingProperties props,
            Clock clock) {
        this.events = events;
        this.messages = messages;
        this.jobs = jobs;
        this.domains = domains;
        this.publisher = publisher;
        this.geo = geo;
        this.props = props;
        this.tokens = new TrackingTokens(props.secret());
        this.clock = clock;
    }

    /** The send's email made trackable, or empty when the send tracks nothing. Saves its links. */
    @Transactional
    public Optional<ForSend> forSend(SendJob job) {
        if (!job.isTrackOpens() && !job.isTrackClicks()) {
            return Optional.empty();
        }
        Prepared p = job.isTrackClicks() ? TrackedHtml.prepare(job.getHtml()) : new Prepared(job.getHtml(), List.of());
        if (events.countLinks(job.getId()) < p.links().size()) {
            for (int i = 0; i < p.links().size(); i++) {
                events.saveLink(job.getId(), i, p.links().get(i));
            }
        }
        return Optional.of(
                new ForSend(p, baseFor(job.getFromEmail()), job.isTrackOpens(), job.isTrackClicks(), tokens));
    }

    /**
     * Where the links start: the From domain's own tracking host once its CNAME is found, else the
     * configured address.
     */
    public String baseFor(String fromEmail) {
        String configured = props.baseUrl().replaceAll("/+$", "");
        int at = fromEmail == null ? -1 : fromEmail.lastIndexOf('@');
        if (at < 0) {
            return configured;
        }
        Optional<String> own =
                domains.trackingHostFor(fromEmail.substring(at + 1).toLowerCase(Locale.ROOT));
        if (own.isEmpty()) {
            return configured;
        }
        String scheme = URI.create(configured).getScheme();
        return (scheme == null ? "https" : scheme) + "://" + own.get();
    }

    /** The configured address open and click links start at (TRACKING_BASE_URL). */
    public String configuredBase() {
        return props.baseUrl().replaceAll("/+$", "");
    }

    /** Whether contacts on the internet can reach the configured address (T-05). */
    public boolean reachable() {
        return TrackingAddress.isPublic(props.baseUrl());
    }

    /** The host tracking hosts must be a CNAME to: the configured address's. */
    public String cnameTarget() {
        try {
            return URI.create(props.baseUrl()).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The open image was loaded. Unknown or changed tokens are ignored (the image is still returned). */
    @Transactional
    public void open(String token, String userAgent, InetAddress from) {
        Optional<Tracked> t = tokens.read(token);
        if (t.isEmpty() || t.get().link() != null) {
            return;
        }
        Optional<SendMessage> m = messages.findById(t.get().messageId());
        if (m.isEmpty() || events.countByMessageId(m.get().getId()) >= props.maxPerMessage()) {
            return;
        }
        SendJob job = jobs.findById(m.get().getJobId()).orElse(null);
        if (job == null) {
            return;
        }
        Instant now = Instant.now(clock);
        TrackEvent.From src = source(m.get(), userAgent, from, now);
        events.save(TrackEvent.open(of(m.get(), job), src, now));
        if (!src.machine()) {
            boolean first = events.openedAt(m.get().getId()).isEmpty();
            events.opened(m.get().getId(), now);
            if (first) {
                engaged(m.get(), job, TrackEvent.OPEN, null, src, now);
            }
        }
    }

    /**
     * A click link was followed: records it and returns where it leads (the email's own link for this
     * recipient), or empty for an unknown or changed link.
     */
    @Transactional
    public Optional<String> click(String token, String userAgent, InetAddress from) {
        Optional<Tracked> t = tokens.read(token);
        if (t.isEmpty() || t.get().link() == null) {
            return Optional.empty();
        }
        SendMessage m = messages.findById(t.get().messageId()).orElse(null);
        if (m == null) {
            return Optional.empty();
        }
        int idx = t.get().link();
        Optional<String> stored = events.link(m.getJobId(), idx);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        String target = PersonalizedLinks.fill(stored.get(), m.getData());
        if (!TrackedHtml.trackable(target)) {
            return Optional.empty();
        }
        SendJob job = jobs.findById(m.getJobId()).orElse(null);
        if (job == null || events.countByMessageId(m.getId()) >= props.maxPerMessage()) {
            return Optional.of(target);
        }
        Instant now = Instant.now(clock);
        TrackEvent.From src = source(m, userAgent, from, now);
        boolean firstOnLink = !src.machine() && !events.clickedBefore(m.getId(), idx);
        events.save(TrackEvent.click(of(m, job), idx, stored.get(), src, now));
        if (!src.machine()) {
            boolean firstOpen = events.openedAt(m.getId()).isEmpty();
            events.clicked(m.getId(), now);
            if (firstOpen) {
                engaged(m, job, TrackEvent.OPEN, null, src, now);
            }
            if (firstOnLink) {
                engaged(m, job, TrackEvent.CLICK, target, src, now);
            }
        }
        return Optional.of(target);
    }

    private TrackEvent.From source(SendMessage m, String userAgent, InetAddress from, Instant now) {
        UserAgents.Agent a = UserAgents.parse(userAgent);
        boolean early = m.getSentAt() != null && now.isBefore(m.getSentAt().plus(props.machineWindow()));
        Optional<GeoIp.Location> where = a.proxy() ? Optional.empty() : geo.locate(from);
        return new TrackEvent.From(
                a.machine() || early,
                a.device(),
                a.os(),
                a.browser(),
                where.map(GeoIp.Location::country).orElse(null),
                where.map(GeoIp.Location::city).orElse(null));
    }

    private static TrackEvent.Of of(SendMessage m, SendJob job) {
        return new TrackEvent.Of(m.getId(), job.getId(), job.getCampaignId(), m.getContactId());
    }

    private void engaged(SendMessage m, SendJob job, String kind, String url, TrackEvent.From src, Instant now) {
        publisher.publish(
                TrackingEvents.ENGAGED,
                "contact/" + m.getContactId(),
                new TrackingEvents.Engaged(
                        m.getContactId(),
                        job.getCampaignId(),
                        job.getCampaignName(),
                        m.getId(),
                        kind,
                        url == null || url.length() <= 2000 ? url : url.substring(0, 2000),
                        src.device(),
                        src.country(),
                        now));
    }
}
