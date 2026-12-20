package com.mailpilot.delivery.provider.application;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.provider.application.MailGateway.MailFailure;
import com.mailpilot.delivery.provider.application.MailGateway.SmtpSettings;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderInput;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderView;
import com.mailpilot.delivery.provider.application.ProviderViews.TestResult;
import com.mailpilot.delivery.provider.domain.EmailProvider;
import com.mailpilot.delivery.provider.domain.EmailProvider.Connection;
import com.mailpilot.delivery.provider.domain.EmailProvider.Limits;
import com.mailpilot.delivery.provider.domain.EmailProviderRepository;
import com.mailpilot.delivery.provider.domain.ProviderKind;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Email providers (D-02): the SMTP servers campaigns go out through, at most {@link #MAX_PROVIDERS}. One is
 * the default; the default cannot be turned off, and can be deleted only when it is the last one. Passwords
 * are stored encrypted and never returned. Amazon SES is used through its SMTP interface: its host follows
 * from the region, on port 587 with STARTTLS.
 */
@Service
public class ProviderService {

    public static final int MAX_PROVIDERS = 20;
    public static final int MAX_NAME = 100;

    /** The regions where Amazon SES offers SMTP. */
    public static final Set<String> SES_REGIONS = Set.of(
            "us-east-1",
            "us-east-2",
            "us-west-1",
            "us-west-2",
            "ca-central-1",
            "sa-east-1",
            "eu-west-1",
            "eu-west-2",
            "eu-west-3",
            "eu-central-1",
            "eu-central-2",
            "eu-north-1",
            "eu-south-1",
            "ap-south-1",
            "ap-southeast-1",
            "ap-southeast-2",
            "ap-southeast-3",
            "ap-northeast-1",
            "ap-northeast-2",
            "ap-northeast-3",
            "af-south-1",
            "me-south-1",
            "me-central-1",
            "il-central-1");

    private static final Pattern HOST =
            Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$|^\\[?[0-9A-Fa-f:.]+]?$");

    private final EmailProviderRepository providers;
    private final EnvelopeEncryptor crypto;
    private final MailGateway mail;
    private final Clock clock;

    public ProviderService(EmailProviderRepository providers, EnvelopeEncryptor crypto, MailGateway mail, Clock clock) {
        this.providers = providers;
        this.crypto = crypto;
        this.mail = mail;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ProviderView> list() {
        return providers.findAllByOrderByNameAscIdAsc().stream()
                .map(ProviderService::view)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProviderView get(UUID id) {
        return view(find(id));
    }

    /** The first provider becomes the default. */
    @Transactional
    public ProviderView create(ProviderInput in) {
        if (providers.count() >= MAX_PROVIDERS) {
            throw new BusinessRuleException(
                    "TOO_MANY_PROVIDERS", "There can be at most " + MAX_PROVIDERS + " email providers");
        }
        ProviderKind kind = kind(in.kind());
        String name = name(in.name(), null);
        EmailProvider p = EmailProvider.create(name, kind, connection(kind, in), limits(in));
        if (kind == ProviderKind.AMAZON_SES && blank(in.password())) {
            throw rule("PASSWORD_REQUIRED", "password", "Enter the SMTP password Amazon SES gave you");
        }
        if (!blank(in.password()) && p.connection().username() != null) {
            p.storePassword(crypto.encrypt(checkedPassword(in.password()), context(p.getId())));
        }
        p.makeDefault(providers.count() == 0);
        return view(providers.saveAndFlush(p));
    }

    /** Changing how to connect forgets the last connection test. */
    @Transactional
    public ProviderView update(UUID id, long expectedVersion, ProviderInput in) {
        EmailProvider p = find(id);
        checkVersion(p, expectedVersion);
        Connection before = p.connection();
        Connection after = connection(p.getKind(), in);
        String name = name(in.name(), p.getId());
        p.change(name, after, limits(in));
        boolean passwordChanged = false;
        if (in.clearPassword() || blank(after.username())) {
            passwordChanged = p.getPasswordEnc() != null;
            p.storePassword(null);
        } else if (!blank(in.password())) {
            p.storePassword(crypto.encrypt(checkedPassword(in.password()), context(p.getId())));
            passwordChanged = true;
        }
        if (p.getKind() == ProviderKind.AMAZON_SES && p.getPasswordEnc() == null) {
            throw rule("PASSWORD_REQUIRED", "password", "Enter the SMTP password Amazon SES gave you");
        }
        providers.saveAndFlush(p);
        if (passwordChanged || !before.equals(after)) {
            providers.forgetTest(id);
        }
        return view(find(id));
    }

    @Transactional
    public ProviderView makeDefault(UUID id) {
        EmailProvider p = find(id);
        if (!p.isEnabled()) {
            throw new BusinessRuleException("PROVIDER_OFF", "Turn this provider on before making it the default");
        }
        providers
                .findFirstByIsDefaultTrue()
                .filter(old -> !old.getId().equals(id))
                .ifPresent(old -> {
                    old.makeDefault(false);
                    providers.saveAndFlush(old);
                });
        p.makeDefault(true);
        return view(providers.saveAndFlush(p));
    }

    @Transactional
    public ProviderView enable(UUID id, boolean on) {
        EmailProvider p = find(id);
        if (!on && p.isDefault()) {
            throw new BusinessRuleException(
                    "DEFAULT_PROVIDER",
                    "The default provider cannot be turned off; make another one the default first");
        }
        p.enable(on);
        return view(providers.saveAndFlush(p));
    }

    @Transactional
    public void delete(UUID id) {
        EmailProvider p = find(id);
        List<String> domains = providers.domainsUsing(id);
        if (!domains.isEmpty()) {
            throw new BusinessRuleException(
                    "PROVIDER_IN_USE",
                    p.getName() + " sends for " + String.join(", ", domains)
                            + ". Choose another provider for " + (domains.size() == 1 ? "it" : "them")
                            + " first (Domains, the domain, Sends through).");
        }
        if (p.isDefault() && providers.count() > 1) {
            throw new BusinessRuleException(
                    "DEFAULT_PROVIDER", "Make another provider the default before deleting this one");
        }
        providers.delete(p);
    }

    /** Connects and signs in now; the result is kept with the provider. Not in a transaction: it waits on the network. */
    public TestResult test(UUID id) {
        EmailProvider p = find(id);
        Instant now = Instant.now(clock);
        try {
            mail.check(settings(p));
            providers.recordTest(id, now, true, "Connected and signed in");
            return new TestResult(true, "Connected and signed in", now);
        } catch (MailFailure e) {
            providers.recordTest(id, now, false, cut(e.getMessage()));
            return new TestResult(false, e.getMessage(), now);
        }
    }

    /**
     * Connects and signs in with these settings, without saving anything (the one-step account form checks
     * before it saves). The same rules as {@link #create}; a refusal throws {@link MailFailure}.
     */
    public String check(ProviderInput in) {
        ProviderKind kind = kind(in.kind());
        Connection c = connection(kind, in);
        if (blank(in.password())) {
            throw rule("PASSWORD_REQUIRED", "password", "Enter the password to sign in with");
        }
        mail.check(new SmtpSettings(c.host(), c.port(), c.security(), c.username(), checkedPassword(in.password())));
        return "Signed in to " + c.host() + ":" + c.port();
    }

    /** The SMTP host of the default provider (for the SPF advice of sending domains). */
    @Transactional(readOnly = true)
    public java.util.Optional<String> defaultHost() {
        return providers.findFirstByIsDefaultTrue().map(p -> p.connection().host());
    }

    /** A provider as sending-domain advice needs it. */
    public record ProviderBrief(UUID id, String name, String host, String username, boolean enabled) {}

    /** The default provider. */
    @Transactional(readOnly = true)
    public java.util.Optional<ProviderBrief> defaultProvider() {
        return providers.findFirstByIsDefaultTrue().map(ProviderService::brief);
    }

    /** The provider with this id, if it exists. */
    @Transactional(readOnly = true)
    public java.util.Optional<ProviderBrief> brief(UUID id) {
        return id == null ? java.util.Optional.empty() : providers.findById(id).map(ProviderService::brief);
    }

    private static ProviderBrief brief(EmailProvider p) {
        return new ProviderBrief(
                p.getId(), p.getName(), p.connection().host(), p.connection().username(), p.isEnabled());
    }

    /**
     * A provider to send campaigns through (D-04): its connection and limits.
     *
     * @param perSecond null: no limit (the same for the others)
     */
    public record SendingProvider(
            UUID id, String name, SmtpSettings settings, Integer perSecond, Integer perHour, Integer perDay) {}

    /** The given provider, or the default; it must exist and be on. */
    @Transactional(readOnly = true)
    public SendingProvider forSending(UUID id) {
        EmailProvider p = usable(id);
        Limits l = p.limits();
        return new SendingProvider(p.getId(), p.getName(), settings(p), l.perSecond(), l.perHour(), l.perDay());
    }

    // ---- for test emails (and later the sending engine)

    /** The given provider, or the default; it must be on. */
    EmailProvider usable(UUID id) {
        EmailProvider p = id == null
                ? providers
                        .findFirstByIsDefaultTrue()
                        .orElseThrow(() -> new BusinessRuleException(
                                "NO_PROVIDER", "Set up an email provider first (Deliverability, Email providers)"))
                : find(id);
        if (!p.isEnabled()) {
            throw new BusinessRuleException("PROVIDER_OFF", p.getName() + " is turned off");
        }
        return p;
    }

    SmtpSettings settings(EmailProvider p) {
        Connection c = p.connection();
        String password =
                p.getPasswordEnc() == null ? null : crypto.decryptToString(p.getPasswordEnc(), context(p.getId()));
        return new SmtpSettings(c.host(), c.port(), c.security(), c.username(), password);
    }

    // ---- helpers

    private EmailProvider find(UUID id) {
        return providers.findById(id).orElseThrow(() -> NotFoundException.of("EmailProvider"));
    }

    private static String context(UUID id) {
        return "smtp_password:" + id;
    }

    private Connection connection(ProviderKind kind, ProviderInput in) {
        String username = blank(in.username()) ? null : in.username().trim();
        if (username != null && username.length() > 320) {
            throw rule("USERNAME_TOO_LONG", "username", "At most 320 characters");
        }
        if (kind == ProviderKind.AMAZON_SES) {
            String region = in.region() == null ? "" : in.region().trim().toLowerCase(Locale.ROOT);
            if (!SES_REGIONS.contains(region)) {
                throw rule("INVALID_REGION", "region", "Choose the region of your Amazon SES account");
            }
            if (username == null) {
                throw rule("USERNAME_REQUIRED", "username", "Enter the SMTP user name Amazon SES gave you");
            }
            return new Connection(
                    "email-smtp." + region + ".amazonaws.com", 587, SmtpSecurity.STARTTLS, region, username);
        }
        String host = in.host() == null ? "" : in.host().trim();
        if (host.isEmpty()) {
            throw rule("HOST_REQUIRED", "host", "Enter the server's address, for example smtp.example.com");
        }
        if (host.length() > 255 || !HOST.matcher(host).matches()) {
            throw rule("INVALID_HOST", "host", "Enter only the server's name, for example smtp.example.com");
        }
        if (in.port() == null || in.port() < 1 || in.port() > 65535) {
            throw rule("INVALID_PORT", "port", "Enter a port from 1 to 65535 (usually 587, 465 or 25)");
        }
        SmtpSecurity security;
        try {
            security = SmtpSecurity.valueOf(
                    in.security() == null ? "" : in.security().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_SECURITY", "security", "Choose None, STARTTLS or SSL/TLS");
        }
        return new Connection(host.toLowerCase(Locale.ROOT), in.port(), security, null, username);
    }

    private static Limits limits(ProviderInput in) {
        return new Limits(
                limit(in.perSecond(), "perSecond", 100_000),
                limit(in.perHour(), "perHour", 100_000_000),
                limit(in.perDay(), "perDay", 1_000_000_000));
    }

    private static Integer limit(Integer value, String field, int max) {
        if (value == null) {
            return null;
        }
        if (value < 1 || value > max) {
            throw rule("INVALID_LIMIT", field, "Enter a number from 1 to " + String.format(Locale.ROOT, "%,d", max));
        }
        return value;
    }

    private String name(String raw, UUID self) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the provider a name");
        }
        if (n.length() > MAX_NAME) {
            throw rule("NAME_TOO_LONG", "name", "At most " + MAX_NAME + " characters");
        }
        if (providers.nameTaken(n, self == null ? new UUID(0L, 0L) : self)) {
            throw rule("PROVIDER_NAME_TAKEN", "name", "There is already a provider with this name");
        }
        return n;
    }

    private static String checkedPassword(String password) {
        if (password.length() > 500) {
            throw rule("PASSWORD_TOO_LONG", "password", "At most 500 characters");
        }
        return password;
    }

    private static ProviderKind kind(String raw) {
        try {
            return ProviderKind.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_KIND", "kind", "Choose SMTP or AMAZON_SES");
        }
    }

    private static void checkVersion(EmailProvider p, long expected) {
        if (!Objects.equals(p.getVersion(), expected)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this provider; reload it");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    static ProviderView view(EmailProvider p) {
        Connection c = p.connection();
        Limits l = p.limits();
        return new ProviderView(
                p.getId(),
                p.getName(),
                p.getKind().name(),
                c.host(),
                c.port(),
                c.security().name(),
                c.region(),
                c.username(),
                p.getPasswordEnc() != null,
                l.perSecond(),
                l.perHour(),
                l.perDay(),
                p.isEnabled(),
                p.isDefault(),
                p.getLastTestAt(),
                p.getLastTestOk(),
                p.getLastTestMessage(),
                p.getVersion() == null ? 0 : p.getVersion());
    }

    public static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
