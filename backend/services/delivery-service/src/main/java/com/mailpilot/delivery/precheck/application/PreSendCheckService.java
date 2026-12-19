package com.mailpilot.delivery.precheck.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.bounce.application.BounceQueries;
import com.mailpilot.delivery.precheck.application.LinkProber.Outcome;
import com.mailpilot.delivery.precheck.application.LinkProber.Probe;
import com.mailpilot.delivery.precheck.application.PreSendViews.Group;
import com.mailpilot.delivery.precheck.application.PreSendViews.Input;
import com.mailpilot.delivery.precheck.application.PreSendViews.Item;
import com.mailpilot.delivery.precheck.application.PreSendViews.Level;
import com.mailpilot.delivery.precheck.application.PreSendViews.Report;
import com.mailpilot.delivery.sender.application.DomainService;
import com.mailpilot.delivery.sender.application.DomainViews.DomainView;
import com.mailpilot.delivery.sender.application.DomainViews.From;
import com.mailpilot.delivery.sender.application.DomainViews.HealthView;
import com.mailpilot.delivery.sender.application.SenderService;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Checks before sending a campaign (D-05): the subject and preview text, the sender (its domain's inbox
 * readiness, judged against the provider the domain sends through), the content, every link and image opened
 * from the server, and the signs spam filters weigh. FAIL items are to be fixed before sending; WARN items are
 * advice. What a site answered is kept {@link #CACHE_FOR} in memory, so checking again is quick and sites are
 * not asked over and over. Each person may run {@link #perMinute} checks a minute.
 */
@Service
public class PreSendCheckService {

    public static final int MAX_ADDRESSES = 60;
    public static final long LARGE_IMAGE_BYTES = 1_000_000;
    static final Duration CACHE_FOR = Duration.ofMinutes(10);
    private static final int CACHE_MAX = 5_000;
    private static final Set<String> FREE_MAILBOXES = Set.of(
            "gmail.com",
            "googlemail.com",
            "yahoo.com",
            "ymail.com",
            "outlook.com",
            "hotmail.com",
            "live.com",
            "msn.com",
            "aol.com",
            "icloud.com",
            "me.com",
            "proton.me",
            "protonmail.com",
            "gmx.com",
            "zoho.com",
            "yandex.com",
            "mail.com",
            "rediffmail.com");

    private record Cached(Probe probe, Instant at) {}

    private final LinkProber prober;
    private final SenderService senders;
    private final DomainService domains;
    private final BounceQueries rates;
    private final Clock clock;
    private final int perMinute;
    private final Duration deadline;
    private final PublicLinksCheck publicLinks;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Instant>> runs = new ConcurrentHashMap<>();

    public PreSendCheckService(
            LinkProber prober,
            SenderService senders,
            DomainService domains,
            BounceQueries rates,
            PublicLinksCheck publicLinks,
            Clock clock,
            @Value("${mailpilot.delivery.pre-send.checks-per-minute:20}") int perMinute,
            @Value("${mailpilot.delivery.pre-send.deadline:25s}") Duration deadline) {
        this.prober = prober;
        this.senders = senders;
        this.domains = domains;
        this.rates = rates;
        this.publicLinks = publicLinks;
        this.clock = clock;
        this.perMinute = perMinute;
        this.deadline = deadline;
    }

    /** Not in a transaction: it waits on other sites. */
    public Report check(Input in) {
        limit();
        EmailScan scan = EmailScan.of(in.html());
        List<Item> items = new ArrayList<>();
        items.addAll(ContentRules.subject(in.subject(), in.previewText()));
        items.addAll(sender(in.senderId()));
        items.addAll(ContentRules.content(scan));

        Map<URI, String> links = ContentRules.webAddresses(scan, false);
        Map<URI, String> images = ContentRules.webAddresses(scan, true);
        Map<URI, Boolean> toOpen = new LinkedHashMap<>();
        links.keySet().forEach(u -> toOpen.put(u, false));
        images.keySet().forEach(u -> toOpen.put(u, true)); // an address used for both is checked as an image
        int skipped = Math.max(0, toOpen.size() - MAX_ADDRESSES);
        Map<URI, Boolean> first = new LinkedHashMap<>();
        toOpen.entrySet().stream().limit(MAX_ADDRESSES).forEach(e -> first.put(e.getKey(), e.getValue()));
        Map<URI, Probe> opened = open(first);

        List<Item> linkItems = new ArrayList<>(ContentRules.links(scan));
        links.forEach((uri, label) -> {
            Probe p = opened.get(uri);
            if (p != null && !Boolean.TRUE.equals(toOpen.get(uri))) {
                linkResult(label, uri, p).ifPresent(linkItems::add);
            }
        });
        if (skipped > 0) {
            linkItems.add(Item.warn(
                    Group.LINKS,
                    skipped + " addresses were not opened",
                    "Only the first " + MAX_ADDRESSES + " are checked; open the rest yourself."));
        }
        if (linkItems.stream().noneMatch(i -> i.level() != Level.OK)) {
            long n = scan.links().size();
            linkItems.add(Item.ok(
                    Group.LINKS,
                    n == 0 ? "The email has no links" : n == 1 ? "The link works" : "All " + n + " links work"));
        }
        linkItems.addAll(publicLinks.check());
        items.addAll(linkItems);

        List<Item> imageItems = new ArrayList<>(ContentRules.images(scan));
        images.forEach((uri, label) -> {
            Probe p = opened.get(uri);
            if (p != null) {
                imageResult(label, uri, p).ifPresent(imageItems::add);
            }
        });
        if (imageItems.stream().noneMatch(i -> i.level() != Level.OK)) {
            int n = scan.images().size();
            imageItems.add(Item.ok(
                    Group.IMAGES,
                    n == 0 ? "The email has no images" : n == 1 ? "The image loads" : "All " + n + " images load"));
        }
        items.addAll(imageItems);
        items.addAll(ContentRules.spam(scan));

        items.sort(Comparator.comparing(Item::group)
                .thenComparing(i -> i.level() == Level.FAIL ? 0 : i.level() == Level.WARN ? 1 : 2));
        int failures = (int) items.stream().filter(i -> i.level() == Level.FAIL).count();
        int warnings = (int) items.stream().filter(i -> i.level() == Level.WARN).count();
        String verdict = failures > 0 ? "BLOCKED" : warnings > 0 ? "WARNINGS" : "READY";
        return new Report(verdict, failures, warnings, opened.size(), Instant.now(clock), List.copyOf(items));
    }

    // ---- the sender

    private List<Item> sender(UUID senderId) {
        From from;
        try {
            from = senders.from(senderId);
        } catch (BusinessRuleException | NotFoundException e) {
            return List.of(Item.fail(Group.SENDER, "The sender cannot send", e.getMessage()));
        }
        String email = from.email();
        String domain = email.substring(email.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        List<Item> out = new ArrayList<>();
        Optional<DomainView> found = domains.forEmail(email);
        if (found.isEmpty()) {
            if (FREE_MAILBOXES.contains(domain)) {
                out.add(Item.warn(
                        Group.SENDER,
                        "Sending as a " + domain + " address",
                        domain + " publishes a DMARC policy, so inboxes reject or junk emails from its addresses"
                                + " sent through other servers. Send from your own domain."));
            } else {
                out.add(Item.warn(
                        Group.SENDER,
                        domain + " is not one of your domains",
                        "Add it under Deliverability, Domains: MailPilot then checks its DNS and signs its"
                                + " emails with DKIM."));
            }
            return out;
        }
        HealthView h = found.get().health();
        String via = h.providerName() == null ? "" : " through " + h.providerName();
        switch (h.verdict()) {
            case "GOOD" -> out.add(Item.ok(Group.SENDER, email + " is ready for the inbox" + via));
            case "AT_RISK" ->
                out.add(Item.warn(
                        Group.SENDER,
                        "Emails from " + domain + " may land in spam",
                        h.summary() + " See What to fix on the domain's page."));
            case "SPAM" ->
                out.add(Item.warn(
                        Group.SENDER,
                        "Emails from " + domain + " are likely to land in spam",
                        h.summary() + " See What to fix on the domain's page."));
            case "NO_PROVIDER" ->
                out.add(Item.fail(
                        Group.SENDER,
                        "There is no email provider to send through",
                        "Add one under Deliverability, Email providers."));
            default ->
                out.add(Item.warn(
                        Group.SENDER,
                        domain + " has not been checked yet",
                        "Open it under Deliverability, Domains and press Check now."));
        }
        rates.rates(domain)
                .filter(r -> r.level().equals("WARN") || r.level().equals("FAIL"))
                .ifPresent(r -> out.add(Item.warn(
                        Group.SENDER,
                        String.format(
                                Locale.ROOT,
                                "Emails from %s bounce or are marked as spam too often (%.1f%% bounces, %.2f%%"
                                        + " complaints in %d days)",
                                domain,
                                r.bounceRate() * 100,
                                r.complaintRate() * 100,
                                r.days()),
                        r.advice())));
        return out;
    }

    // ---- links and images

    private Map<URI, Probe> open(Map<URI, Boolean> addresses) {
        Map<URI, Probe> out = new LinkedHashMap<>();
        Map<URI, Future<Probe>> pending = new LinkedHashMap<>();
        Instant now = Instant.now(clock);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Map.Entry<URI, Boolean> e : addresses.entrySet()) {
                Cached c = cache.get(key(e.getKey(), e.getValue()));
                if (c != null && c.at().isAfter(now.minus(CACHE_FOR))) {
                    out.put(e.getKey(), c.probe());
                } else {
                    pending.put(e.getKey(), pool.submit(() -> prober.probe(e.getKey(), e.getValue())));
                }
            }
            long until = System.nanoTime() + deadline.toNanos();
            for (Map.Entry<URI, Future<Probe>> e : pending.entrySet()) {
                Probe p;
                try {
                    p = e.getValue().get(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (TimeoutException | ExecutionException ex) {
                    e.getValue().cancel(true);
                    p = Probe.of(Outcome.NO_ANSWER);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    p = Probe.of(Outcome.NO_ANSWER);
                }
                out.put(e.getKey(), p);
                if (p.outcome() != Outcome.NO_ANSWER) {
                    remember(key(e.getKey(), addresses.get(e.getKey())), p, now);
                }
            }
            pool.shutdownNow();
        }
        return out;
    }

    private void remember(String key, Probe p, Instant now) {
        if (cache.size() >= CACHE_MAX) {
            cache.entrySet().removeIf(e -> e.getValue().at().isBefore(now.minus(CACHE_FOR)));
            if (cache.size() >= CACHE_MAX) {
                cache.clear();
            }
        }
        cache.put(key, new Cached(p, now));
    }

    private static String key(URI uri, boolean image) {
        return (image ? "i " : "l ") + uri;
    }

    static Optional<Item> linkResult(String label, URI uri, Probe p) {
        String host = uri.getHost();
        String where = ContentRules.cut(uri.toString());
        return switch (p.outcome()) {
            case OK -> Optional.empty();
            case BROKEN ->
                Optional.of(Item.fail(
                        Group.LINKS,
                        label + " is broken (" + p.status() + ")",
                        where + " does not exist. Fix the link."));
            case UNKNOWN_HOST ->
                Optional.of(Item.fail(
                        Group.LINKS,
                        label + " goes to a site that does not exist",
                        host + " was not found. Check the spelling."));
            case PRIVATE ->
                Optional.of(Item.fail(
                        Group.LINKS,
                        label + " goes to a private address (" + host + ")",
                        "Your contacts cannot open it. Use the site's public address."));
            case REFUSED ->
                Optional.of(Item.warn(
                        Group.LINKS,
                        label + ": the site refused the check (" + p.status() + ")",
                        "It may still open in a browser; open " + where + " yourself to be sure."));
            case ERROR ->
                Optional.of(Item.warn(
                        Group.LINKS,
                        label + ": the site had a problem" + (p.status() > 0 ? " (" + p.status() + ")" : ""),
                        "Open " + where + " yourself; if it fails, fix the link or the site."));
            case NO_ANSWER, NOT_IMAGE ->
                Optional.of(Item.warn(
                        Group.LINKS,
                        label + ": the site did not answer in time",
                        "Open " + where + " yourself to be sure it works."));
        };
    }

    static Optional<Item> imageResult(String label, URI uri, Probe p) {
        String where = ContentRules.cut(uri.toString());
        return switch (p.outcome()) {
            case OK ->
                p.bytes() > LARGE_IMAGE_BYTES
                        ? Optional.of(Item.warn(
                                Group.IMAGES,
                                label + " is large (" + String.format(Locale.ROOT, "%.1f", p.bytes() / 1_000_000.0)
                                        + " MB)",
                                "It loads slowly on phones. Make it smaller (under 1 MB; 200 KB is plenty)."))
                        : Optional.empty();
            case BROKEN, UNKNOWN_HOST ->
                Optional.of(Item.fail(
                        Group.IMAGES, label + " does not load", where + " was not found. Choose the image again."));
            case PRIVATE ->
                Optional.of(Item.fail(
                        Group.IMAGES,
                        label + " is on a private address (" + uri.getHost() + ")",
                        "Your contacts cannot load it. Put it in the media library or on a public site."));
            case NOT_IMAGE ->
                Optional.of(Item.fail(
                        Group.IMAGES,
                        label + " is not an image",
                        where + " gives " + (p.contentType() == null ? "something else" : p.contentType()) + "."));
            case REFUSED, ERROR, NO_ANSWER ->
                Optional.of(Item.warn(
                        Group.IMAGES,
                        label + " could not be loaded" + (p.status() > 0 ? " (" + p.status() + ")" : ""),
                        "Open " + where + " yourself to be sure it shows."));
        };
    }

    // ---- limit

    private void limit() {
        UUID me = ActorContext.current().orElse(new UUID(0, 0));
        Instant now = Instant.now(clock);
        Deque<Instant> mine = runs.computeIfAbsent(me, k -> new ArrayDeque<>());
        synchronized (mine) {
            while (!mine.isEmpty() && mine.peekFirst().isBefore(now.minus(Duration.ofMinutes(1)))) {
                mine.pollFirst();
            }
            if (mine.size() >= perMinute) {
                throw new BusinessRuleException(
                        "TOO_MANY_CHECKS", "You can run " + perMinute + " checks a minute; try again shortly");
            }
            mine.addLast(now);
        }
    }
}
