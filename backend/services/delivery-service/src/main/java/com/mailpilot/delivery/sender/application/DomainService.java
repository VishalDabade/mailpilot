package com.mailpilot.delivery.sender.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.events.notify.NotificationRequest.Recipient;
import com.mailpilot.common.events.notify.Notifier;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.provider.application.ProviderService;
import com.mailpilot.delivery.sender.application.DnsLookup.DnsFailure;
import com.mailpilot.delivery.sender.application.DomainViews.DnsRecordView;
import com.mailpilot.delivery.sender.application.DomainViews.DomainView;
import com.mailpilot.delivery.sender.domain.DomainStatus;
import com.mailpilot.delivery.sender.domain.SenderRepository;
import com.mailpilot.delivery.sender.domain.SendingDomain;
import com.mailpilot.delivery.sender.domain.SendingDomain.DkimKey;
import com.mailpilot.delivery.sender.domain.SendingDomainRepository;
import com.mailpilot.delivery.tracking.application.TrackingProperties;
import java.net.IDN;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sending domains (D-01): at most {@link #MAX_DOMAINS}. Adding one makes its ownership token and DKIM key
 * pair; checking reads its DNS records. A domain is verified when the ownership and DKIM records are found;
 * SPF (one record, naming the default provider when MailPilot knows it) and DMARC are checked and advised.
 * The person who added a domain is told when it becomes verified and when it stops passing.
 */
@Service
public class DomainService {

    public static final int MAX_DOMAINS = 50;
    public static final String DKIM_SELECTOR = "mailpilot";
    /** The encryption context of a domain's DKIM private key, followed by the domain's id. */
    static final String DKIM_KEY_CONTEXT = "dkim_key:";

    public static final String OWNERSHIP_LABEL = "_mailpilot";
    public static final String TOKEN_PREFIX = "mailpilot-verification=";

    static final String VERIFIED_KIND = "deliverability.domain_verified";
    static final String FAILING_KIND = "deliverability.domain_failing";

    /** Addresses on these belong to mail services, whose DNS nobody but the service can change. */
    private static final Set<String> MAIL_SERVICES = Set.of(
            "gmail.com",
            "googlemail.com",
            "yahoo.com",
            "yahoo.co.in",
            "yahoo.co.uk",
            "ymail.com",
            "outlook.com",
            "hotmail.com",
            "live.com",
            "msn.com",
            "icloud.com",
            "me.com",
            "mac.com",
            "aol.com",
            "proton.me",
            "protonmail.com",
            "gmx.com",
            "gmx.net",
            "gmx.de",
            "yandex.com",
            "yandex.ru",
            "mail.com",
            "rediffmail.com",
            "zoho.com",
            "zohomail.com",
            "zohomail.in",
            "tutanota.com",
            "fastmail.com",
            "qq.com",
            "163.com",
            "126.com");

    private static final Pattern LABEL = Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final Pattern DMARC_POLICY = Pattern.compile("(?i)(?:^|;)\\s*p\\s*=\\s*([a-z]+)");
    private static final Logger LOG = LoggerFactory.getLogger(DomainService.class);

    private final SendingDomainRepository domains;
    private final SenderRepository senders;
    private final DnsLookup dns;
    private final EnvelopeEncryptor crypto;
    private final ProviderService providers;
    private final Notifier notifier;
    private final SendingRules rules;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final String trackingTarget;

    // Checkstyle ParameterNumber: Spring constructor injection: one parameter per collaborator this use case needs.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public DomainService(
            SendingDomainRepository domains,
            SenderRepository senders,
            DnsLookup dns,
            EnvelopeEncryptor crypto,
            ProviderService providers,
            Notifier notifier,
            SendingRules rules,
            PlatformTransactionManager transactions,
            Clock clock,
            TrackingProperties tracking) {
        this.trackingTarget = hostOf(tracking.baseUrl());
        this.domains = domains;
        this.senders = senders;
        this.dns = dns;
        this.crypto = crypto;
        this.providers = providers;
        this.notifier = notifier;
        this.rules = rules;
        this.tx = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public List<DomainView> list() {
        return domains.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public DomainView get(UUID id) {
        return view(find(id));
    }

    /** The domain of an email address, when it is one of the sending domains. */
    @Transactional(readOnly = true)
    public java.util.Optional<DomainView> forEmail(String email) {
        if (email == null || email.indexOf('@') < 0) {
            return java.util.Optional.empty();
        }
        String name = email.substring(email.lastIndexOf('@') + 1).trim().toLowerCase(java.util.Locale.ROOT);
        return domains.findByName(name).map(this::view);
    }

    // ---- changing

    /** Adds a domain with a new ownership token and DKIM key pair. Check it after adding its DNS records. */
    @Transactional
    public DomainView add(String raw) {
        String name = domainName(raw);
        if (MAIL_SERVICES.contains(name)) {
            throw rule(
                    "MAIL_SERVICE_DOMAIN",
                    "name",
                    name + " belongs to a mail service; add a domain you own, such as yourcompany.com");
        }
        if (domains.findByName(name).isPresent()) {
            throw rule("DOMAIN_TAKEN", "name", name + " is already added");
        }
        if (domains.count() >= MAX_DOMAINS) {
            throw new BusinessRuleException(
                    "TOO_MANY_DOMAINS", "There can be at most " + MAX_DOMAINS + " sending domains");
        }
        byte[] token = new byte[16];
        random.nextBytes(token);
        String actorName = ActorContext.currentName().orElse("Someone");
        String actorEmail = MailPilotSecurity.currentUser().map(p -> p.email()).orElse(null);
        SendingDomain d = SendingDomain.create(name, HexFormat.of().formatHex(token), actorName, actorEmail);
        d.useDkim(newDkimKey(d.getId()));
        SendingDomain saved = domains.saveAndFlush(d);
        // senders added before the domain belong to it now
        senders.link(saved.getId(), name);
        return view(saved);
    }

    /**
     * Removed for good with its DKIM key. While verified domains are required, refused when senders use it;
     * otherwise its senders stay, without a domain.
     */
    @Transactional
    public void delete(UUID id) {
        SendingDomain d = find(id);
        long used = senders.countByDomainId(id);
        if (used > 0 && !rules.requireVerifiedDomain()) {
            senders.unlink(id);
        } else if (used > 0) {
            throw new BusinessRuleException(
                    "DOMAIN_IN_USE",
                    d.getName() + " has " + used + (used == 1 ? " sender" : " senders") + "; delete them first");
        }
        domains.delete(d);
    }

    /**
     * Reads the domain's DNS records now and keeps the result (without changing its version). Not in a
     * transaction: it waits on DNS.
     */
    public DomainView check(UUID id) {
        SendingDomain d = find(id);
        Instant now = Instant.now(clock);
        String include = spfInclude(d);
        Result r;
        try {
            r = lookUp(d, include);
        } catch (DnsFailure e) {
            domains.recordLookupFailure(id, cut("DNS could not be asked: " + e.getMessage()), now);
            return get(id);
        }
        DomainStatus before = d.getStatus();
        DomainStatus after = r.ownership() && r.dkim()
                ? DomainStatus.VERIFIED
                : before == DomainStatus.PENDING ? DomainStatus.PENDING : DomainStatus.NEEDS_ATTENTION;
        String problem = problem(r);
        String signing = providerSigning(d);
        Boolean tracking = trackingCname(d);
        tx.executeWithoutResult(s -> {
            domains.recordProviderDkim(id, signing);
            domains.recordTracking(id, tracking);
            domains.recordCheck(
                    id,
                    after.name(),
                    r.ownership(),
                    r.dkim(),
                    r.spf(),
                    r.dmarc(),
                    cut(r.spfFound()),
                    cut(r.dmarcFound()),
                    problem,
                    now);
            tell(d, before, after, problem);
        });
        return get(id);
    }

    /**
     * The name of the DKIM selector the provider gives (for providers whose names differ per account, such
     * as Amazon SES); null clears it. Checks the domain again.
     */
    public DomainView setDkimSelector(UUID id, String raw) {
        find(id);
        String selector = raw == null || raw.isBlank()
                ? null
                : raw.trim().toLowerCase(Locale.ROOT).replaceFirst("\\._domainkey.*$", "");
        if (selector != null && !selector.matches("[a-z0-9]([a-z0-9_-]{0,61}[a-z0-9])?")) {
            throw rule(
                    "INVALID_SELECTOR",
                    "selector",
                    "Enter only the name before ._domainkey, for example selector1 (letters, digits and dashes)");
        }
        if (selector != null && selector.equals(find(id).getDkimSelector())) {
            throw rule(
                    "MAILPILOT_SELECTOR",
                    "selector",
                    "That is MailPilot's own DKIM record; enter the name your email provider gives you");
        }
        domains.setCustomSelector(id, selector);
        return check(id);
    }

    /**
     * The provider DKIM selectors in DNS: the usual names and the typed one. A name counts when it has a key
     * or is a CNAME (to the provider's key). A name that cannot be asked is left out, not failed.
     */
    private String providerSigning(SendingDomain d) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>(ProviderGuides.allSelectors());
        if (d.getDkimCustomSelector() != null) {
            names.add(d.getDkimCustomSelector());
        }
        List<String> found = new ArrayList<>();
        for (String selector : names) {
            String host = selector + "._domainkey." + d.getName();
            try {
                boolean key = dns.txt(host).stream().anyMatch(t -> !dkimKeyOf(t).isEmpty());
                if (key || !dns.cname(host).isEmpty()) {
                    found.add(selector);
                }
            } catch (DnsFailure e) {
                LOG.debug("DKIM selector {} of {} could not be asked: {}", selector, d.getName(), e.getMessage());
            }
        }
        return found.isEmpty() ? null : cut(String.join(",", found));
    }

    /** Every domain, one after another (the daily re-check). */
    public int checkAll() {
        int checked = 0;
        for (UUID id : domains.allIds()) {
            try {
                check(id);
                checked++;
            } catch (RuntimeException e) {
                LOG.warn("Checking sending domain {} failed", id, e);
            }
        }
        return checked;
    }

    // ---- for senders

    /** The domain with this exact name, if added. */
    SendingDomain byName(String name) {
        return domains.findByName(name).orElse(null);
    }

    SendingDomain find(UUID id) {
        return domains.findById(id).orElseThrow(() -> NotFoundException.of("SendingDomain"));
    }

    // ---- the check

    /** What DNS has now. */
    record Result(
            boolean ownership,
            boolean dkim,
            boolean spf,
            boolean dmarc,
            String spfFound,
            String dmarcFound,
            int spfCount) {}

    private Result lookUp(SendingDomain d, String include) {
        String name = d.getName();
        boolean ownership = dns.txt(OWNERSHIP_LABEL + "." + name).stream()
                .anyMatch(t -> t.trim().equalsIgnoreCase(TOKEN_PREFIX + d.getVerifyToken()));
        String key = d.getDkimPublicKey();
        boolean dkim = dns.txt(d.getDkimSelector() + "._domainkey." + name).stream()
                .map(DomainService::dkimKeyOf)
                .anyMatch(key::equals);
        List<String> spfs = dns.txt(name).stream()
                .map(String::trim)
                .filter(t -> t.toLowerCase(Locale.ROOT).startsWith("v=spf1"))
                .toList();
        String spfFound = spfs.isEmpty() ? null : String.join(" | ", spfs);
        boolean spf = spfs.size() == 1 && (include == null || spfIncludes(spfs.get(0), include));
        List<String> dmarcs = dns.txt("_dmarc." + name).stream()
                .map(String::trim)
                .filter(t -> t.toLowerCase(Locale.ROOT).startsWith("v=dmarc1"))
                .toList();
        String dmarcFound = dmarcs.isEmpty() ? null : dmarcs.get(0);
        return new Result(ownership, dkim, spf, dmarcs.size() == 1, spfFound, dmarcFound, spfs.size());
    }

    private static String problem(Result r) {
        List<String> missing = new ArrayList<>();
        if (!r.ownership()) {
            missing.add("the ownership record");
        }
        if (!r.dkim()) {
            missing.add("the DKIM record");
        }
        return missing.isEmpty() ? null : "MailPilot could not find " + String.join(" or ", missing);
    }

    private void tell(SendingDomain d, DomainStatus before, DomainStatus after, String problem) {
        if (before == after || d.getAddedByEmail() == null) {
            return;
        }
        Recipient to = new Recipient(d.getCreatedBy(), d.getAddedByEmail(), d.getAddedByName());
        String link = "/deliverability/domains/" + d.getId();
        if (after == DomainStatus.VERIFIED) {
            notifier.notify(VERIFIED_KIND, to, Map.of("domain", d.getName()), link);
        } else if (after == DomainStatus.NEEDS_ATTENTION) {
            notifier.notify(
                    FAILING_KIND, to, Map.of("domain", d.getName(), "problem", problem == null ? "" : problem), link);
        }
    }

    // ---- the records to add

    private List<DnsRecordView> records(SendingDomain d, String include) {
        String name = d.getName();
        boolean checked = d.getLastCheckedAt() != null && d.getOwnershipOk() != null;
        List<DnsRecordView> out = new ArrayList<>();
        out.add(new DnsRecordView(
                "OWNERSHIP",
                "TXT",
                OWNERSHIP_LABEL + "." + name,
                TOKEN_PREFIX + d.getVerifyToken(),
                true,
                checked ? d.getOwnershipOk() : null,
                null,
                checked && !Boolean.TRUE.equals(d.getOwnershipOk())
                        ? "Add this TXT record exactly as shown. New records can take up to an hour to show."
                        : null));
        out.add(new DnsRecordView(
                "DKIM",
                "TXT",
                d.getDkimSelector() + "._domainkey." + name,
                "v=DKIM1; k=rsa; p=" + d.getDkimPublicKey(),
                true,
                checked ? d.getDkimOk() : null,
                null,
                checked && !Boolean.TRUE.equals(d.getDkimOk())
                        ? "Add this TXT record. The value is long: paste all of it; most DNS hosts split it on their"
                                + " own."
                        : null));
        out.add(spfRecord(d, include, checked));
        out.add(new DnsRecordView(
                "DMARC",
                "TXT",
                "_dmarc." + name,
                d.getDmarcFound() != null ? d.getDmarcFound() : "v=DMARC1; p=none;",
                false,
                checked ? d.getDmarcOk() : null,
                d.getDmarcFound(),
                checked && !Boolean.TRUE.equals(d.getDmarcOk())
                        ? "Add a DMARC record. Start with p=none; later p=quarantine or p=reject protects your domain"
                                + " from people sending in its name."
                        : dmarcAdvice(d.getDmarcFound())));
        return out;
    }

    private static DnsRecordView spfRecord(SendingDomain d, String include, boolean checked) {
        String found = d.getSpfFound();
        boolean several = found != null && found.contains(" | ");
        String suggested;
        if (found == null) {
            suggested = include == null ? "v=spf1 mx ~all" : "v=spf1 include:" + include + " ~all";
        } else if (several) {
            suggested = merged(found.split(" \\| "), include);
        } else {
            suggested = include == null || spfIncludes(found, include) ? found : withInclude(found, include);
        }
        // judged now, against the provider used now (the stored result may be from another provider)
        Boolean ok = !checked ? null : found != null && !several && (include == null || spfIncludes(found, include));
        String advice = null;
        if (checked && !Boolean.TRUE.equals(ok)) {
            if (found == null) {
                advice = include == null
                        ? "Add an SPF record, with the include your email provider gives you (for example"
                                + " include:provider.example)."
                        : "Add an SPF record that lets your email provider send for this domain.";
            } else if (several) {
                advice = "There is more than one SPF record; a domain may have only one. Replace them with this one.";
            } else {
                advice = "Your SPF record does not name your email provider. Change it to this value.";
            }
        } else if (include == null && found != null) {
            advice = "MailPilot does not know your default provider's SPF include; make sure your record has it.";
        }
        return new DnsRecordView("SPF", "TXT", d.getName(), suggested, false, ok, found, advice);
    }

    private static String dmarcAdvice(String found) {
        if (found == null) {
            return null;
        }
        Matcher m = DMARC_POLICY.matcher(found);
        if (m.find() && m.group(1).equalsIgnoreCase("none")) {
            return "Your DMARC policy is p=none: reports only. Once your emails pass, p=quarantine protects better.";
        }
        return null;
    }

    static boolean spfIncludes(String spf, String include) {
        return (" " + spf.toLowerCase(Locale.ROOT) + " ")
                .contains(" include:" + include.toLowerCase(Locale.ROOT) + " ");
    }

    /** Puts {@code include:x} before the record's last "all" (or at its end). */
    static String withInclude(String spf, String include) {
        String[] parts = spf.trim().split("\\s+");
        List<String> out = new ArrayList<>(List.of(parts));
        int at = out.size();
        for (int i = out.size() - 1; i > 0; i--) {
            if (out.get(i).toLowerCase(Locale.ROOT).matches("[+\\-~?]?all")
                    || out.get(i).startsWith("redirect=")) {
                at = i;
                break;
            }
        }
        out.add(at, "include:" + include);
        return String.join(" ", out);
    }

    /** Several SPF records joined into one, keeping each mechanism once. */
    private static String merged(String[] records, String include) {
        List<String> mechanisms = new ArrayList<>();
        String all = "~all";
        for (String r : records) {
            for (String part : r.trim().split("\\s+")) {
                String p = part.toLowerCase(Locale.ROOT);
                if (p.equals("v=spf1")) {
                    continue;
                }
                if (p.matches("[+\\-~?]?all")) {
                    all = part;
                } else if (!mechanisms.contains(part)) {
                    mechanisms.add(part);
                }
            }
        }
        if (include != null && !mechanisms.contains("include:" + include)) {
            mechanisms.add("include:" + include);
        }
        return "v=spf1 " + String.join(" ", mechanisms) + " " + all;
    }

    /** The {@code p=} of a DKIM record, without spaces or quotes. */
    static String dkimKeyOf(String record) {
        for (String tag : record.split(";")) {
            String t = tag.trim();
            if (t.startsWith("p=")) {
                return t.substring(2).replaceAll("[\\s\"]", "");
            }
        }
        return "";
    }

    // ---- helpers

    /** The SPF include of the provider the domain sends through, when MailPilot knows it. */
    private String spfInclude(SendingDomain d) {
        DomainHealth.Provider p = providerOf(d);
        return p == null ? null : SpfIncludes.forHost(p.host());
    }

    private DkimKey newDkimKey(UUID domainId) {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048, random);
            KeyPair pair = g.generateKeyPair();
            String publicKey =
                    Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
            String privateKey = crypto.encrypt(pair.getPrivate().getEncoded(), DKIM_KEY_CONTEXT + domainId);
            return new DkimKey(DKIM_SELECTOR, publicKey, privateKey);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA is not available", e);
        }
    }

    /** Lower-case ASCII; a pasted address or link is reduced to its domain. */
    static String domainName(String raw) {
        String n = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        n = n.replaceFirst("^[a-z]+://", "");
        int at = n.lastIndexOf('@');
        if (at >= 0) {
            n = n.substring(at + 1);
        }
        n = n.replaceFirst("[/?#:].*$", "").replaceFirst("\\.$", "");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Enter your domain, for example yourcompany.com");
        }
        try {
            n = IDN.toASCII(n, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_DOMAIN", "name", "This is not a domain name");
        }
        String[] labels = n.split("\\.");
        boolean ok = labels.length >= 2 && n.length() <= 253 && !labels[labels.length - 1].matches("\\d+");
        for (String l : labels) {
            ok &= LABEL.matcher(l).matches();
        }
        if (!ok) {
            throw rule("INVALID_DOMAIN", "name", "This is not a domain name; enter one like yourcompany.com");
        }
        return n;
    }

    /** The default provider (for addresses on no added domain), or null when there is none. */
    DomainHealth.Provider provider() {
        return providers.defaultProvider().map(p -> brief(p, false)).orElse(null);
    }

    /** The provider the domain sends through: its own, or the default. Null when there is none. */
    DomainHealth.Provider providerOf(SendingDomain d) {
        if (d != null && d.getProviderId() != null) {
            var own = providers.brief(d.getProviderId());
            if (own.isPresent()) {
                return brief(own.get(), true);
            }
        }
        return provider();
    }

    private static DomainHealth.Provider brief(ProviderService.ProviderBrief p, boolean chosen) {
        return new DomainHealth.Provider(p.name(), p.host(), p.username(), chosen, p.enabled());
    }

    /**
     * The domain's own tracking host (T-02), a subdomain such as track.example.com; empty clears it.
     * Checks the domain again, which looks for the CNAME.
     */
    public DomainView setTrackingHost(UUID id, String raw) {
        SendingDomain d = find(id);
        String host = raw == null || raw.isBlank()
                ? null
                : raw.trim()
                        .toLowerCase(Locale.ROOT)
                        .replaceFirst("^https?://", "")
                        .replaceAll("[/.]+$", "");
        if (host != null) {
            if (!host.matches("([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9-]{2,63}") || host.length() > 253) {
                throw rule("INVALID_TRACKING_HOST", "host", "Enter a host name such as track." + d.getName());
            }
            if (!host.endsWith("." + d.getName())) {
                throw rule(
                        "TRACKING_HOST_NOT_ON_DOMAIN",
                        "host",
                        "Use a subdomain of " + d.getName() + ", such as track." + d.getName());
            }
        }
        String chosen = host;
        tx.executeWithoutResult(s -> {
            SendingDomain fresh = find(id);
            fresh.trackWith(chosen);
            domains.saveAndFlush(fresh);
            domains.recordTracking(id, null);
        });
        return check(id);
    }

    /** Whether the tracking host is a CNAME to MailPilot's tracking address; null when there is none. */
    private Boolean trackingCname(SendingDomain d) {
        if (d.getTrackingHost() == null) {
            return null;
        }
        if (trackingTarget == null) {
            return false;
        }
        try {
            return dns.cname(d.getTrackingHost()).stream()
                    .map(c -> c.toLowerCase(Locale.ROOT).replaceAll("\\.$", ""))
                    .anyMatch(trackingTarget::equalsIgnoreCase);
        } catch (DnsFailure e) {
            LOG.debug("Tracking host {} could not be asked: {}", d.getTrackingHost(), e.getMessage());
            return d.getTrackingOk();
        }
    }

    private static String hostOf(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Sends the domain's emails through this provider; null: the default provider. */
    @Transactional
    public DomainView sendThrough(UUID id, UUID providerId) {
        SendingDomain d = find(id);
        if (providerId != null && providers.brief(providerId).isEmpty()) {
            throw rule("PROVIDER_NOT_FOUND", "providerId", "Choose one of your email providers");
        }
        d.sendThrough(providerId);
        return view(domains.saveAndFlush(d));
    }

    static DomainViews.HealthView health(SendingDomain d, DomainHealth.Provider provider) {
        boolean checked = d.getLastCheckedAt() != null && d.getOwnershipOk() != null;
        List<String> signing = d.getProviderDkimFound() == null
                ? List.of()
                : List.of(d.getProviderDkimFound().split(","));
        return DomainHealth.of(
                new DomainHealth.Found(
                        d.getName(),
                        checked,
                        d.getSpfFound(),
                        d.getDmarcFound(),
                        signing,
                        d.getDkimCustomSelector(),
                        Boolean.TRUE.equals(d.getDkimOk())),
                provider);
    }

    private DomainView view(SendingDomain d) {
        DomainHealth.Provider provider = providerOf(d);
        String include = provider == null ? null : SpfIncludes.forHost(provider.host());
        return new DomainView(
                d.getId(),
                d.getName(),
                d.getStatus().name(),
                records(d, include),
                d.getCheckProblem(),
                d.getLastCheckedAt(),
                d.getVerifiedAt(),
                d.getAddedByName(),
                d.getCreatedAt(),
                senders.countByDomainId(d.getId()),
                health(d, provider),
                d.getDkimCustomSelector(),
                d.getProviderId(),
                new DomainViews.TrackingHostView(d.getTrackingHost(), d.getTrackingOk(), trackingTarget),
                d.getVersion() == null ? 0 : d.getVersion());
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
