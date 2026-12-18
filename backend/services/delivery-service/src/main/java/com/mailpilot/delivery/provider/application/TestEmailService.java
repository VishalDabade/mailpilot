package com.mailpilot.delivery.provider.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.delivery.provider.application.MailGateway.MailFailure;
import com.mailpilot.delivery.provider.application.MailGateway.Outgoing;
import com.mailpilot.delivery.provider.application.ProviderViews.TestEmailInput;
import com.mailpilot.delivery.provider.application.ProviderViews.TestEmailSent;
import com.mailpilot.delivery.provider.domain.EmailProvider;
import com.mailpilot.delivery.provider.domain.TestEmail;
import com.mailpilot.delivery.provider.domain.TestEmailRepository;
import com.mailpilot.delivery.sender.application.DomainViews.From;
import com.mailpilot.delivery.sender.application.SenderService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Test emails (D-02): an email (from the builder, or a sample from the providers page) sent now through a
 * provider to at most {@link #MAX_RECIPIENTS} addresses, with "[Test]" before the subject. Each person may
 * send a limited number per hour, since they use the provider's quota. Every try is recorded.
 */
@Service
public class TestEmailService {

    public static final int MAX_RECIPIENTS = 5;
    public static final int MAX_HTML_BYTES = 1_000_000;
    public static final int MAX_SUBJECT = 200;
    public static final String PREFIX = "[Test] ";

    static final Pattern EMAIL = Pattern.compile("^[^\\s@<>()\",;:\\\\\\[\\]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final Pattern SCRIPT = Pattern.compile("<\\s*script\\b", Pattern.CASE_INSENSITIVE);

    private final ProviderService providers;
    private final SenderService senders;
    private final FromDomains domains;
    private final TestEmailRepository log;
    private final MailGateway mail;
    private final Clock clock;
    private final int perHour;

    public TestEmailService(
            ProviderService providers,
            SenderService senders,
            FromDomains domains,
            TestEmailRepository log,
            MailGateway mail,
            Clock clock,
            @Value("${mailpilot.delivery.test-emails-per-hour:30}") int perHour) {
        this.providers = providers;
        this.senders = senders;
        this.domains = domains;
        this.log = log;
        this.mail = mail;
        this.clock = clock;
        this.perHour = perHour;
    }

    /** Not in a transaction: it waits on the mail server. A failure is recorded, then reported. */
    public TestEmailSent send(TestEmailInput in) {
        UUID me = ActorContext.current().orElseThrow(() -> new IllegalStateException("No signed-in user"));
        Instant now = Instant.now(clock);
        if (log.countBySentByAndSentAtAfter(me, now.minus(Duration.ofHours(1))) >= perHour) {
            throw new BusinessRuleException(
                    "TOO_MANY_TEST_EMAILS", "You can send " + perHour + " test emails an hour; try again later");
        }
        String from;
        String fromName;
        String replyTo;
        UUID senderId = null;
        if (in.senderId() != null || in.fromEmail() == null || in.fromEmail().isBlank()) {
            From sender = senders.from(in.senderId());
            senderId = sender.senderId();
            from = sender.email();
            fromName = sender.name();
            replyTo = sender.replyTo();
        } else {
            from = address(in.fromEmail(), "fromEmail", "Enter the address the email comes from");
            fromName = in.fromName() == null
                    ? null
                    : in.fromName().replaceAll("[\\p{Cntrl}\"<>]", "").trim();
            if (fromName != null && fromName.length() > 100) {
                throw ProviderService.rule("NAME_TOO_LONG", "fromName", "At most 100 characters");
            }
            replyTo = in.replyTo() == null || in.replyTo().isBlank()
                    ? null
                    : address(in.replyTo(), "replyTo", "Enter a valid reply-to address");
        }
        List<String> to = recipients(in.to());
        String subject = subject(in.subject());
        String html = in.html() == null ? "" : in.html();
        if (html.isBlank()) {
            throw ProviderService.rule("HTML_REQUIRED", "html", "The email is empty");
        }
        if (html.getBytes(StandardCharsets.UTF_8).length > MAX_HTML_BYTES) {
            throw ProviderService.rule("EMAIL_TOO_BIG", "html", "Emails can be at most 1 MB of HTML");
        }
        if (SCRIPT.matcher(html).find()) {
            throw ProviderService.rule("SCRIPT_NOT_ALLOWED", "html", "Emails cannot contain scripts");
        }
        // a chosen provider, else the one of the From's domain, else the default; signed like campaigns
        EmailProvider provider =
                providers.usable(in.providerId() != null ? in.providerId() : domains.providerFor(from));
        try {
            mail.send(
                    providers.settings(provider),
                    new Outgoing(from, empty(fromName), replyTo, to, subject, html, plainText(html), null)
                            .signedWith(domains.dkimFor(from).orElse(null)));
        } catch (MailFailure e) {
            log.save(TestEmail.of(me, now, provider.getId(), senderId, String.join(", ", to), subject, e.getMessage()));
            throw new BusinessRuleException("SEND_FAILED", e.getMessage());
        }
        TestEmail sent =
                log.save(TestEmail.of(me, now, provider.getId(), senderId, String.join(", ", to), subject, null));
        return new TestEmailSent(sent.getId(), provider.getName(), to);
    }

    private static List<String> recipients(List<String> raw) {
        List<String> to = new ArrayList<>();
        for (String r : raw == null ? List.<String>of() : raw) {
            if (r == null || r.isBlank()) {
                continue;
            }
            String a = address(r, "to", "Not a valid address: " + r.trim());
            if (to.stream().noneMatch(x -> x.equalsIgnoreCase(a))) {
                to.add(a);
            }
        }
        if (to.isEmpty()) {
            throw ProviderService.rule("TO_REQUIRED", "to", "Enter at least one address to send the test to");
        }
        if (to.size() > MAX_RECIPIENTS) {
            throw ProviderService.rule(
                    "TOO_MANY_RECIPIENTS", "to", "Send a test to at most " + MAX_RECIPIENTS + " addresses");
        }
        return to;
    }

    private static String subject(String raw) {
        String s = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", " ").trim();
        if (s.isEmpty()) {
            throw ProviderService.rule("SUBJECT_REQUIRED", "subject", "Enter a subject");
        }
        if (s.length() > MAX_SUBJECT) {
            throw ProviderService.rule("SUBJECT_TOO_LONG", "subject", "At most " + MAX_SUBJECT + " characters");
        }
        return s.startsWith(PREFIX) ? s : PREFIX + s;
    }

    static String address(String raw, String field, String message) {
        String a = raw == null ? "" : raw.trim();
        if (a.length() > 320 || !EMAIL.matcher(a).matches()) {
            throw ProviderService.rule("INVALID_EMAIL", field, message);
        }
        int at = a.lastIndexOf('@');
        return a.substring(0, at) + a.substring(at).toLowerCase(Locale.ROOT);
    }

    private static String empty(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    /** A plain-text part: the text of the HTML (see {@link MailText}). */
    static String plainText(String html) {
        return MailText.of(html);
    }
}
