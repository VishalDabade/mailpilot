package com.mailpilot.delivery.bounce.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.delivery.bounce.application.BounceViews.BounceView;
import com.mailpilot.delivery.bounce.application.BounceViews.DomainRates;
import com.mailpilot.delivery.bounce.domain.BounceEvent;
import com.mailpilot.delivery.bounce.domain.BounceEventRepository;
import com.mailpilot.delivery.bounce.domain.BounceKind;
import com.mailpilot.delivery.sending.domain.SendJob;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reading bounces and complaints (T-01): the latest, and each From domain's rates over {@link #DAYS} days.
 * The limits are the ones inbox providers publish: Gmail and Yahoo reject senders whose complaints pass
 * 0.3% (aim under 0.1%); bounces over 2% mean old or bought lists.
 */
@Service
public class BounceQueries {

    public static final int DAYS = 30;
    static final double COMPLAINTS_WARN = 0.001;
    static final double COMPLAINTS_FAIL = 0.003;
    static final double BOUNCES_WARN = 0.02;
    static final double BOUNCES_FAIL = 0.05;
    static final double BLOCKED_WARN = 0.02;
    static final double BLOCKED_FAIL = 0.05;

    private final BounceEventRepository bounces;
    private final Clock clock;

    public BounceQueries(BounceEventRepository bounces, Clock clock) {
        this.bounces = bounces;
        this.clock = clock;
    }

    /** The latest first; {@code kind} HARD, SOFT, BLOCKED or COMPLAINT; {@code q} part of an address. */
    @Transactional(readOnly = true)
    public Page<BounceView> list(int page, int size, String kindName, String q) {
        BounceKind kind = kindName == null || kindName.isBlank()
                ? null
                : BounceKind.valueOf(kindName.trim().toUpperCase(Locale.ROOT));
        List<Specification<BounceEvent>> parts = new ArrayList<>();
        if (kind != null) {
            parts.add((root, cq, cb) -> cb.equal(root.get("kind"), kind));
        }
        if (q != null && !q.isBlank()) {
            String like = "%"
                    + q.trim()
                            .toLowerCase(Locale.ROOT)
                            .replace("\\", "\\\\")
                            .replace("%", "\\%")
                            .replace("_", "\\_")
                    + "%";
            parts.add((root, cq, cb) ->
                    cb.or(cb.like(root.get("email"), like, '\\'), cb.like(root.get("fromDomain"), like, '\\')));
        }
        // with campaigns limited to one's own (OWN), only bounces of one's own sends are listed
        MailPilotSecurity.ownerLimit("campaign.campaign.view")
                .ifPresent(me -> parts.add((root, cq, cb) -> {
                    Subquery<UUID> mine = cq.subquery(UUID.class);
                    Root<SendJob> job = mine.from(SendJob.class);
                    mine.select(job.get("id")).where(cb.equal(job.get("ownerId"), me));
                    return root.get("jobId").in(mine);
                }));
        return bounces.findAll(
                        Specification.allOf(parts),
                        PageRequest.of(page, size, Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"))))
                .map(BounceQueries::view);
    }

    /** Every From domain that sent or bounced in the last {@link #DAYS} days, by name. */
    @Transactional(readOnly = true)
    public List<DomainRates> rates() {
        Instant since = Instant.now(clock).minus(Duration.ofDays(DAYS));
        Map<String, Long> sent = new HashMap<>();
        for (Object[] row : bounces.sentByDomain(since)) {
            sent.put((String) row[0], ((Number) row[1]).longValue());
        }
        Map<String, Map<BounceKind, Long>> counts = new HashMap<>();
        for (Object[] row : bounces.countByDomainAndKind(since)) {
            counts.computeIfAbsent((String) row[0], d -> new HashMap<>())
                    .put(BounceKind.valueOf((String) row[1]), ((Number) row[2]).longValue());
        }
        TreeSet<String> domains = new TreeSet<>(sent.keySet());
        domains.addAll(counts.keySet());
        List<DomainRates> out = new ArrayList<>();
        for (String d : domains) {
            out.add(rates(d, sent.getOrDefault(d, 0L), counts.getOrDefault(d, Map.of())));
        }
        return out;
    }

    /** One From domain's rates. */
    @Transactional(readOnly = true)
    public Optional<DomainRates> rates(String domain) {
        String d = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
        return rates().stream().filter(r -> r.domain().equals(d)).findFirst();
    }

    static DomainRates rates(String domain, long sent, Map<BounceKind, Long> n) {
        long hard = n.getOrDefault(BounceKind.HARD, 0L);
        long soft = n.getOrDefault(BounceKind.SOFT, 0L);
        long blocked = n.getOrDefault(BounceKind.BLOCKED, 0L);
        long complaints = n.getOrDefault(BounceKind.COMPLAINT, 0L);
        if (sent == 0) {
            return new DomainRates(domain, DAYS, 0, hard, soft, blocked, complaints, 0, 0, 0, "NONE", null);
        }
        double bounceRate = (double) (hard + soft) / sent;
        double blockedRate = (double) blocked / sent;
        double complaintRate = (double) complaints / sent;
        String level = "OK";
        List<String> advice = new ArrayList<>();
        if (complaintRate >= COMPLAINTS_WARN) {
            level = complaintRate >= COMPLAINTS_FAIL ? "FAIL" : "WARN";
            advice.add("Too many people mark these emails as spam (Gmail and Yahoo reject senders above 0.3%):"
                    + " send only to people who asked, say who you are, and make unsubscribing easy.");
        }
        if (bounceRate >= BOUNCES_WARN) {
            level = worse(level, bounceRate >= BOUNCES_FAIL ? "FAIL" : "WARN");
            advice.add("Many addresses do not exist: the lists are old or were not opted in. Bounced"
                    + " addresses are suppressed already; check where the rest came from.");
        }
        if (blockedRate >= BLOCKED_WARN) {
            level = worse(level, blockedRate >= BLOCKED_FAIL ? "FAIL" : "WARN");
            advice.add("Receiving servers refuse these emails as spam: fix What to fix on the domain (SPF, DKIM,"
                    + " DMARC) and check whether the domain or the provider is on a blocklist.");
        }
        return new DomainRates(
                domain,
                DAYS,
                sent,
                hard,
                soft,
                blocked,
                complaints,
                bounceRate,
                blockedRate,
                complaintRate,
                level,
                advice.isEmpty() ? null : String.join(" ", advice));
    }

    private static String worse(String a, String b) {
        return a.equals("FAIL") || b.equals("FAIL") ? "FAIL" : "WARN";
    }

    static BounceView view(BounceEvent e) {
        return new BounceView(
                e.getId(),
                e.getKind().name(),
                e.getEmail(),
                e.getCampaignId(),
                e.getFromDomain(),
                e.getStatusCode(),
                e.getDiagnostic(),
                e.getSource().name(),
                e.isSuppressed(),
                e.getOccurredAt());
    }
}
