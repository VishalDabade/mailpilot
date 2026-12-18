package com.mailpilot.delivery.sender.application;

import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.sender.application.DomainViews.From;
import com.mailpilot.delivery.sender.application.DomainViews.SenderView;
import com.mailpilot.delivery.sender.domain.DomainStatus;
import com.mailpilot.delivery.sender.domain.Sender;
import com.mailpilot.delivery.sender.domain.SenderRepository;
import com.mailpilot.delivery.sender.domain.SendingDomain;
import com.mailpilot.delivery.sender.domain.SendingDomainRepository;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Senders (D-01): From addresses, at most {@link #MAX_SENDERS}. Whether they need a verified domain is a
 * sending rule ({@link SendingRules}), optional by default: then any address the email provider accepts can
 * send. Required, a sender is added only on a verified domain and sends only while it stays verified. One
 * sender is the default (the first added); the default can be deleted only when it is the last one.
 */
@Service
public class SenderService {

    public static final int MAX_SENDERS = 100;
    public static final int MAX_NAME = 100;

    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@<>()\",;:\\\\\\[\\]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");

    private final SenderRepository senders;
    private final SendingDomainRepository domains;
    private final DomainService domainService;
    private final SendingRules rules;

    public SenderService(
            SenderRepository senders,
            SendingDomainRepository domains,
            DomainService domainService,
            SendingRules rules) {
        this.senders = senders;
        this.domains = domains;
        this.domainService = domainService;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public List<SenderView> list() {
        Map<UUID, SendingDomain> byId =
                domains.findAll().stream().collect(Collectors.toMap(SendingDomain::getId, Function.identity()));
        boolean required = rules.requireVerifiedDomain();
        return senders.findAllByOrderByEmailAsc().stream()
                .map(s -> {
                    SendingDomain d = s.getDomainId() == null ? null : byId.get(s.getDomainId());
                    return view(s, d, required, domainService.providerOf(d));
                })
                .toList();
    }

    @Transactional
    public SenderView create(String rawEmail, String rawName, String rawReplyTo) {
        String email = address(rawEmail, "email", "Enter the address emails come from");
        String domainName = email.substring(email.indexOf('@') + 1);
        SendingDomain domain = domainService.byName(domainName);
        boolean required = rules.requireVerifiedDomain();
        if (required && domain == null) {
            throw DomainService.rule(
                    "DOMAIN_NOT_ADDED",
                    "email",
                    "Add and verify " + domainName + " under Domains first, then add senders on it");
        }
        if (required && domain.getStatus() != DomainStatus.VERIFIED) {
            throw DomainService.rule(
                    "DOMAIN_NOT_VERIFIED", "email", domainName + " is not verified yet; check its DNS records first");
        }
        if (senders.emailTaken(email)) {
            throw DomainService.rule("SENDER_TAKEN", "email", email + " is already a sender");
        }
        if (senders.count() >= MAX_SENDERS) {
            throw new BusinessRuleException("TOO_MANY_SENDERS", "There can be at most " + MAX_SENDERS + " senders");
        }
        Sender s = Sender.create(email, name(rawName), replyTo(rawReplyTo), domain == null ? null : domain.getId());
        s.makeDefault(senders.count() == 0);
        return view(senders.saveAndFlush(s), domain, required, domainService.providerOf(domain));
    }

    /** The name and reply-to; the address never changes (add another sender instead). */
    @Transactional
    public SenderView update(UUID id, long expectedVersion, String rawName, String rawReplyTo) {
        Sender s = find(id);
        if (!Objects.equals(s.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this sender; reload it");
        }
        s.change(name(rawName), replyTo(rawReplyTo));
        SendingDomain d = domainOf(s);
        return view(senders.saveAndFlush(s), d, rules.requireVerifiedDomain(), domainService.providerOf(d));
    }

    @Transactional
    public SenderView makeDefault(UUID id) {
        Sender s = find(id);
        senders.findFirstByIsDefaultTrue()
                .filter(old -> !old.getId().equals(id))
                .ifPresent(old -> {
                    old.makeDefault(false);
                    senders.saveAndFlush(old);
                });
        s.makeDefault(true);
        SendingDomain d = domainOf(s);
        return view(senders.saveAndFlush(s), d, rules.requireVerifiedDomain(), domainService.providerOf(d));
    }

    @Transactional
    public void delete(UUID id) {
        Sender s = find(id);
        if (s.isDefault() && senders.count() > 1) {
            throw new BusinessRuleException(
                    "DEFAULT_SENDER", "Make another sender the default before deleting this one");
        }
        senders.delete(s);
    }

    /** The From for an email: the given sender, or the default one (its domain verified, when required). */
    @Transactional(readOnly = true)
    public From from(UUID senderId) {
        Sender s = senderId == null
                ? senders.findFirstByIsDefaultTrue()
                        .orElseThrow(() ->
                                new BusinessRuleException("NO_SENDER", "Add a sender first (Deliverability, Senders)"))
                : find(senderId);
        SendingDomain d = domainOf(s);
        if (rules.requireVerifiedDomain() && (d == null || d.getStatus() != DomainStatus.VERIFIED)) {
            throw new BusinessRuleException(
                    "SENDER_CANNOT_SEND",
                    s.getEmail() + " cannot send: its domain is not verified. Check the domain's DNS records.");
        }
        return new From(s.getId(), s.getEmail(), s.getName(), s.getReplyTo());
    }

    // ---- helpers

    private SendingDomain domainOf(Sender s) {
        return s.getDomainId() == null
                ? null
                : domains.findById(s.getDomainId()).orElse(null);
    }

    private Sender find(UUID id) {
        return senders.findById(id).orElseThrow(() -> NotFoundException.of("Sender"));
    }

    private static String name(String raw) {
        String n =
                raw == null ? "" : raw.replaceAll("[\\p{Cntrl}\"<>]", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw DomainService.rule("NAME_REQUIRED", "name", "Enter the name people see, for example Acme News");
        }
        if (n.length() > MAX_NAME) {
            throw DomainService.rule("NAME_TOO_LONG", "name", "At most " + MAX_NAME + " characters");
        }
        return n;
    }

    private static String replyTo(String raw) {
        return raw == null || raw.isBlank() ? null : address(raw, "replyTo", "Enter a valid reply-to address");
    }

    private static String address(String raw, String field, String message) {
        String a = raw == null ? "" : raw.trim();
        if (a.length() > 320 || !EMAIL.matcher(a).matches()) {
            throw DomainService.rule("INVALID_EMAIL", field, message);
        }
        int at = a.lastIndexOf('@');
        return a.substring(0, at) + a.substring(at).toLowerCase(Locale.ROOT);
    }

    /**
     * {@code domainStatus}: VERIFIED, PENDING or NEEDS_ATTENTION, or NOT_ADDED when its domain is not added.
     * It can send unless verified domains are required and its domain is not verified.
     */
    /** Why this sender's emails may not arrive well through the provider used now; null when fine. */
    static String warning(String email, String domainName, SendingDomain d, DomainHealth.Provider provider) {
        if (provider == null) {
            return null;
        }
        ProviderGuides.Guide guide = ProviderGuides.forHost(provider.host());
        String user = provider.username();
        if (guide != null && guide.mailbox() && user != null && user.contains("@")) {
            String userDomain = user.substring(user.lastIndexOf('@') + 1).toLowerCase(java.util.Locale.ROOT);
            if (!user.equalsIgnoreCase(email) && !userDomain.equals(domainName)) {
                return guide.name() + " signs in as " + user + ": it may refuse to send as " + email
                        + " or send as " + userDomain + ". Make " + email + " a \"Send as\" alias of that mailbox,"
                        + " or add a provider that signs in with a " + domainName + " mailbox.";
            }
        }
        if (d == null) {
            return "Add " + domainName + " under Domains to see whether its emails reach the inbox.";
        }
        DomainViews.HealthView h = DomainService.health(d, provider);
        return switch (h.verdict()) {
            case DomainHealth.SPAM, DomainHealth.AT_RISK -> h.summary() + " (see the domain's What to fix).";
            default -> null;
        };
    }

    private static SenderView view(Sender s, SendingDomain d, boolean required, DomainHealth.Provider provider) {
        boolean verified = d != null && d.getStatus() == DomainStatus.VERIFIED;
        String domainName = s.getEmail().substring(s.getEmail().lastIndexOf('@') + 1);
        return new SenderView(
                s.getId(),
                s.getEmail(),
                s.getName(),
                s.getReplyTo(),
                s.getDomainId(),
                domainName,
                d == null ? "NOT_ADDED" : d.getStatus().name(),
                verified || !required,
                s.isDefault(),
                warning(s.getEmail(), domainName, d, provider),
                s.getVersion() == null ? 0 : s.getVersion());
    }
}
