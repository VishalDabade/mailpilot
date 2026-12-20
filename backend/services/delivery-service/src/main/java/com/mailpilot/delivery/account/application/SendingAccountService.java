package com.mailpilot.delivery.account.application;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.delivery.bounce.application.BounceMailboxService;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxInput;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxView;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import com.mailpilot.delivery.provider.application.MailGateway.MailFailure;
import com.mailpilot.delivery.provider.application.ProviderService;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderInput;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderView;
import com.mailpilot.delivery.sender.application.DomainService;
import com.mailpilot.delivery.sender.application.DomainViews.DomainView;
import com.mailpilot.delivery.sender.application.DomainViews.SenderView;
import com.mailpilot.delivery.sender.application.SenderService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sending accounts: one form that sets up an address end to end, the email provider it sends through (SMTP or
 * Amazon SES), the sender, and the mailbox read for replies and bounces (usually the same sign-in; Microsoft 365
 * by app sign-in). Everything is saved in one transaction, or nothing is; each part keeps its own rules and can
 * be changed later on its own page. The sender's domain, when added, sends through the new provider.
 *
 * <p>Needs {@code deliverability.provider.create} and {@code deliverability.sender.create}.
 */
@Service
public class SendingAccountService {

    public static final String PROVIDER_CREATE = "deliverability.provider.create";
    public static final String SENDER_CREATE = "deliverability.sender.create";

    /**
     * What the form sends. {@code kind}: SMTP or AMAZON_SES. {@code readInbox}: also read the mailbox for replies
     * and bounces. {@code imapAuth}: PASSWORD or MICROSOFT (then {@code imapPassword} is the client secret).
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record AccountInput(
            String email,
            String name,
            String replyTo,
            String kind,
            String smtpHost,
            Integer smtpPort,
            String smtpSecurity,
            String region,
            String smtpUsername,
            String smtpPassword,
            Boolean readInbox,
            String imapHost,
            Integer imapPort,
            String imapSecurity,
            String imapUsername,
            String imapPassword,
            String folder,
            String imapAuth,
            String tenantId,
            String clientId,
            Boolean makeDefault) {}

    /** One line of the connection test. {@code status}: OK, WARN or FAIL. */
    public record Check(String part, String status, String detail) {}

    /** What was created; {@code mailbox} null when the inbox is not read. */
    public record AccountView(ProviderView provider, SenderView sender, MailboxView mailbox, String domainStatus) {}

    private final ProviderService providers;
    private final SenderService senders;
    private final DomainService domains;
    private final BounceMailboxService mailboxes;

    public SendingAccountService(
            ProviderService providers, SenderService senders, DomainService domains, BounceMailboxService mailboxes) {
        this.providers = providers;
        this.senders = senders;
        this.domains = domains;
        this.mailboxes = mailboxes;
    }

    /** Signs in for sending and to the mailbox and looks at the domain, saving nothing. Waits on the network. */
    public List<Check> test(AccountInput in) {
        MailPilotSecurity.requireAny(SENDER_CREATE);
        List<Check> out = new ArrayList<>();
        try {
            out.add(new Check("SENDING", "OK", providers.check(provider(in))));
        } catch (MailFailure | BusinessRuleException e) {
            out.add(new Check("SENDING", "FAIL", e.getMessage()));
        }
        out.add(domain(in.email()));
        if (Boolean.TRUE.equals(in.readInbox())) {
            try {
                out.add(new Check("MAILBOX", "OK", mailboxes.check(mailbox(in))));
            } catch (MailboxFailure | BusinessRuleException e) {
                out.add(new Check("MAILBOX", "FAIL", e.getMessage()));
            }
        }
        return out;
    }

    /** Creates the provider, the sender and the mailbox together; a refusal of any part saves nothing. */
    @Transactional
    public AccountView create(AccountInput in) {
        MailPilotSecurity.requireAny(SENDER_CREATE);
        ProviderView provider = part("Sending", () -> providers.create(provider(in)));
        Optional<DomainView> domain = domains.forEmail(email(in.email()));
        domain.ifPresent(d -> domains.sendThrough(d.id(), provider.id()));
        SenderView sender = part("Sender", () -> senders.create(email(in.email()), in.name(), in.replyTo()));
        if (Boolean.TRUE.equals(in.makeDefault())) {
            providers.makeDefault(provider.id());
            sender = senders.makeDefault(sender.id());
        }
        MailboxView mailbox = Boolean.TRUE.equals(in.readInbox())
                ? part("Replies and bounces", () -> mailboxes.create(mailbox(in)))
                : null;
        return new AccountView(
                providers.get(provider.id()),
                sender,
                mailbox,
                domain.map(DomainView::status).orElse(null));
    }

    // ---- the parts

    private static ProviderInput provider(AccountInput in) {
        boolean ses = "AMAZON_SES".equalsIgnoreCase(in.kind());
        String username =
                blank(in.smtpUsername()) ? email(in.email()) : in.smtpUsername().trim();
        return new ProviderInput(
                cut(email(in.email()), ProviderService.MAX_NAME),
                ses ? "AMAZON_SES" : "SMTP",
                ses ? null : in.smtpHost(),
                ses ? null : in.smtpPort(),
                ses ? null : in.smtpSecurity(),
                ses ? in.region() : null,
                username,
                in.smtpPassword(),
                false,
                null,
                null,
                null);
    }

    private static MailboxInput mailbox(AccountInput in) {
        String label = blank(in.name()) ? email(in.email()) : in.name().trim() + " inbox";
        return new MailboxInput(
                cut(label, 100),
                in.imapHost(),
                in.imapPort(),
                in.imapSecurity(),
                blank(in.imapUsername()) ? email(in.email()) : in.imapUsername().trim(),
                in.imapPassword(),
                blank(in.folder()) ? "INBOX" : in.folder().trim(),
                true,
                blank(in.imapAuth()) ? "PASSWORD" : in.imapAuth(),
                in.tenantId(),
                in.clientId());
    }

    private Check domain(String raw) {
        String email = email(raw);
        if (!email.contains("@")) {
            return new Check("DOMAIN", "FAIL", "Enter the email address emails come from");
        }
        String name = email.substring(email.indexOf('@') + 1);
        return domains.forEmail(email)
                .map(d -> "VERIFIED".equals(d.status())
                        ? new Check("DOMAIN", "OK", name + " is verified; emails will be DKIM-signed")
                        : new Check(
                                "DOMAIN",
                                "WARN",
                                name + " is added but not verified yet; add its DNS records under Domains"))
                .orElseGet(() -> new Check(
                        "DOMAIN",
                        "WARN",
                        name + " is not added yet; add it under Domains so emails are signed and trusted"));
    }

    /** A refusal names the part of the form it is about. */
    private static <T> T part(String part, Supplier<T> step) {
        try {
            return step.get();
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException(e.getCode(), part + ": " + e.getMessage(), e.getDetails());
        }
    }

    private static String email(String raw) {
        String e = raw == null ? "" : raw.trim();
        int at = e.lastIndexOf('@');
        return at < 0 ? e : e.substring(0, at) + e.substring(at).toLowerCase(Locale.ROOT);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
