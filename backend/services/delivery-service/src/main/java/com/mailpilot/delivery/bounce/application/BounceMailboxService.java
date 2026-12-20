package com.mailpilot.delivery.bounce.application;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxInput;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxView;
import com.mailpilot.delivery.bounce.application.BounceViews.ReadResult;
import com.mailpilot.delivery.bounce.application.MailboxReader.Batch;
import com.mailpilot.delivery.bounce.application.MailboxReader.Fetched;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import com.mailpilot.delivery.bounce.application.MailboxReader.Settings;
import com.mailpilot.delivery.bounce.domain.BounceMailbox;
import com.mailpilot.delivery.bounce.domain.BounceMailboxRepository;
import com.mailpilot.delivery.bounce.domain.MailboxAuth;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import com.mailpilot.delivery.reply.application.ReplyService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bounce mailboxes (T-01): the mailboxes bounce reports and complaints arrive in, read every few minutes,
 * read-only. Replies to campaign emails arrive in the same mailboxes (the From addresses' inboxes); emails
 * that are not reports are handed to {@link ReplyService}, which keeps those that answer a MailPilot email. Reading is not in a transaction (it waits on the mail server); each report is recorded in its
 * own, and where reading got to is saved after each batch, so a failure never reads a report twice.
 */
@Service
public class BounceMailboxService {

    public static final int MAX_MAILBOXES = 50;
    /** Emails read per batch, and batches per read. */
    static final int BATCH = 200;

    static final int BATCHES = 5;
    /** A first read looks this many days back. */
    static final int FIRST_DAYS = 7;

    private static final Logger LOG = LoggerFactory.getLogger(BounceMailboxService.class);
    /** Microsoft 365's IMAP server. */
    static final String MICROSOFT_HOST = "outlook.office365.com";

    private static final Pattern GUID =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern TENANT_DOMAIN =
            Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+$");
    private static final Pattern HOST =
            Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*$");

    private final BounceMailboxRepository mailboxes;
    private final MailboxReader reader;
    private final BounceService bounces;
    private final ReplyService replies;
    private final MicrosoftTokens microsoft;
    private final EnvelopeEncryptor crypto;
    private final Clock clock;

    public BounceMailboxService(
            BounceMailboxRepository mailboxes,
            MailboxReader reader,
            BounceService bounces,
            ReplyService replies,
            MicrosoftTokens microsoft,
            EnvelopeEncryptor crypto,
            Clock clock) {
        this.microsoft = microsoft;
        this.mailboxes = mailboxes;
        this.reader = reader;
        this.bounces = bounces;
        this.replies = replies;
        this.crypto = crypto;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MailboxView> list() {
        return mailboxes.findAllByDeletedAtIsNullOrderByNameAsc().stream()
                .map(BounceMailboxService::view)
                .toList();
    }

    @Transactional
    public MailboxView create(MailboxInput in) {
        if (mailboxes.findAllByDeletedAtIsNullOrderByNameAsc().size() >= MAX_MAILBOXES) {
            throw new BusinessRuleException(
                    "TOO_MANY_MAILBOXES", "There can be at most " + MAX_MAILBOXES + " bounce mailboxes");
        }
        BounceMailbox.Connection c = connection(in);
        BounceMailbox m = BounceMailbox.create(name(in.name(), null), c);
        if (in.password() == null || in.password().isEmpty()) {
            throw secretRequired(c.auth());
        }
        m.storePassword(crypto.encrypt(password(in.password()), context(m.getId())));
        m.enable(in.enabled() == null || in.enabled());
        return view(mailboxes.saveAndFlush(m));
    }

    /** A new address or login reads again from the last days. An empty password keeps the old one. */
    @Transactional
    public MailboxView update(UUID id, long expectedVersion, MailboxInput in) {
        BounceMailbox m = find(id);
        if (!Objects.equals(m.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this mailbox; reload it");
        }
        BounceMailbox.Connection before = connectionOf(m);
        BounceMailbox.Connection after = connection(in);
        m.change(name(in.name(), id), after);
        boolean newPassword = in.password() != null && !in.password().isEmpty();
        if (before.auth() != after.auth() && !newPassword) {
            // a password is no client secret, and the other way round
            throw secretRequired(after.auth());
        }
        if (newPassword) {
            m.storePassword(crypto.encrypt(password(in.password()), context(id)));
        }
        if (in.enabled() != null) {
            m.enable(in.enabled());
        }
        mailboxes.saveAndFlush(m);
        if (!before.equals(after)) {
            mailboxes.restartReading(id);
        }
        return view(find(id));
    }

    @Transactional
    public void delete(UUID id) {
        BounceMailbox m = find(id);
        m.markDeleted(Instant.now(clock));
        mailboxes.saveAndFlush(m);
    }

    /** Reads the mailbox now ("Check now"). */
    public ReadResult readNow(UUID id) {
        BounceMailbox m = mailboxes.findByIdAndDeletedAtIsNull(id).orElseThrow(() -> NotFoundException.of("Mailbox"));
        ReadResult r = read(m);
        return new ReadResult(r.ok(), r.emailsRead(), r.reportsFound(), r.repliesFound(), r.message(), view(find(id)));
    }

    /**
     * Signs in to the mailbox with these settings and opens its folder, without saving or reading anything
     * (the one-step account form checks before it saves). The same rules as {@link #create}.
     */
    public String check(MailboxInput in) throws MailboxFailure {
        BounceMailbox.Connection c = connection(in);
        if (in.password() == null || in.password().isEmpty()) {
            throw secretRequired(c.auth());
        }
        String secret = password(in.password());
        boolean viaMicrosoft = c.auth() == MailboxAuth.MICROSOFT;
        if (viaMicrosoft) {
            secret = microsoft.token(c.tenant(), c.clientId(), secret);
        }
        reader.read(
                new Settings(c.host(), c.port(), c.security(), c.username(), secret, c.folder(), viaMicrosoft),
                null,
                null,
                0,
                1);
        return (viaMicrosoft ? "Signed in with Microsoft; " : "Signed in; ") + c.folder() + " can be read";
    }

    /** Reads every switched-on mailbox (the timer calls this). Returns the reports found. */
    public int readAll() {
        int found = 0;
        for (BounceMailbox m : mailboxes.findAllByDeletedAtIsNullOrderByNameAsc()) {
            if (m.isEnabled()) {
                found += read(m).reportsFound();
            }
        }
        return found;
    }

    private ReadResult read(BounceMailbox m) {
        Instant now = Instant.now(clock);
        String password;
        try {
            password = crypto.decryptToString(m.getPasswordEnc(), context(m.getId()));
        } catch (RuntimeException e) {
            mailboxes.recordFailure(m.getId(), now, "The saved password could not be read; enter it again");
            return new ReadResult(false, 0, 0, 0, "The saved password could not be read; enter it again", null);
        }
        boolean viaMicrosoft = m.getAuth() == MailboxAuth.MICROSOFT;
        if (viaMicrosoft) {
            try {
                password = microsoft.token(m.getTenant(), m.getClientId(), password);
            } catch (MailboxFailure e) {
                mailboxes.recordFailure(m.getId(), now, cut(e.getMessage()));
                return new ReadResult(false, 0, 0, 0, e.getMessage(), null);
            }
        }
        Settings s = new Settings(
                m.getHost(), m.getPort(), m.getSecurity(), m.getUsername(), password, m.getFolder(), viaMicrosoft);
        Long validity = m.getUidValidity();
        Long last = m.getLastUid();
        int read = 0;
        int found = 0;
        int answers = 0;
        Instant started = Instant.now(clock);
        try {
            for (int i = 0; i < BATCHES; i++) {
                Batch b = reader.read(s, validity, last, BATCH, FIRST_DAYS);
                int foundNow = 0;
                int answersNow = 0;
                for (Fetched f : b.emails()) {
                    read++;
                    Optional<ReportParser.Report> report =
                            f.headersOnly() ? Optional.empty() : ReportParser.parse(f.raw());
                    if (report.isPresent()) {
                        try {
                            foundNow += bounces.fromReport(m.getId(), f.uid(), report.get(), f.receivedAt());
                        } catch (RuntimeException e) {
                            LOG.warn("A report in bounce mailbox {} could not be recorded", m.getName(), e);
                        }
                    } else {
                        try {
                            if (replies.record(
                                    m.getId(), m.getUsername(), f.uid(), f.raw(), f.receivedAt(), f.headersOnly())) {
                                answersNow++;
                            }
                        } catch (RuntimeException e) {
                            LOG.warn("An email in mailbox {} could not be kept as a reply", m.getName(), e);
                        }
                    }
                }
                found += foundNow;
                answers += answersNow;
                validity = b.uidValidity();
                last = b.lastUid();
                String message = read == 0
                        ? "No new emails"
                        : read + (read == 1 ? " email" : " emails") + " read, " + found
                                + (found == 1 ? " bounce or complaint" : " bounces or complaints") + ", " + answers
                                + (answers == 1 ? " reply" : " replies");
                mailboxes.recordRead(m.getId(), validity, last, Instant.now(clock), message, foundNow, answersNow);
                if (!b.more()) {
                    return new ReadResult(true, read, found, answers, message, null);
                }
            }
            return new ReadResult(
                    true, read, found, answers, "Read " + read + " emails; the rest are read next time", null);
        } catch (MailboxFailure e) {
            mailboxes.recordFailure(m.getId(), Instant.now(clock), cut(e.getMessage()));
            return new ReadResult(false, read, found, answers, e.getMessage(), null);
        } finally {
            if (answers > 0) {
                tellOwners(m, started);
            }
        }
    }

    /** Campaign owners hear about new replies in the app; a failure to tell them never fails the read. */
    private void tellOwners(BounceMailbox m, Instant since) {
        try {
            replies.tellOwners(m.getId(), since);
        } catch (RuntimeException e) {
            LOG.warn("Owners could not be told about new replies in mailbox {}", m.getName(), e);
        }
    }

    // ---- rules

    private BounceMailbox find(UUID id) {
        return mailboxes.findByIdAndDeletedAtIsNull(id).orElseThrow(() -> NotFoundException.of("Mailbox"));
    }

    private static BounceMailbox.Connection connectionOf(BounceMailbox m) {
        return new BounceMailbox.Connection(
                m.getHost(),
                m.getPort(),
                m.getSecurity(),
                m.getUsername(),
                m.getFolder(),
                m.getAuth(),
                m.getTenant(),
                m.getClientId());
    }

    private static BounceMailbox.Connection connection(MailboxInput in) {
        MailboxAuth auth;
        try {
            auth = in.authMethod() == null || in.authMethod().isBlank()
                    ? MailboxAuth.PASSWORD
                    : MailboxAuth.valueOf(in.authMethod().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_AUTH_METHOD", "authMethod", "Choose Password or Microsoft 365");
        }
        boolean ms = auth == MailboxAuth.MICROSOFT;
        String tenant = null;
        String clientId = null;
        if (ms) {
            tenant = in.tenantId() == null ? "" : in.tenantId().trim();
            if (tenant.isEmpty()) {
                throw rule(
                        "TENANT_REQUIRED", "tenantId", "Enter the Directory (tenant) ID from the app's Overview page");
            }
            if (tenant.length() > 100
                    || !(GUID.matcher(tenant).matches()
                            || TENANT_DOMAIN.matcher(tenant).matches())) {
                throw rule(
                        "INVALID_TENANT",
                        "tenantId",
                        "Enter the Directory (tenant) ID, such as 1b2c3d4e-…, or a domain such as contoso.onmicrosoft.com");
            }
            clientId = in.clientId() == null ? "" : in.clientId().trim();
            if (clientId.isEmpty()) {
                throw rule(
                        "CLIENT_ID_REQUIRED",
                        "clientId",
                        "Enter the Application (client) ID from the app's Overview page");
            }
            if (!GUID.matcher(clientId).matches()) {
                throw rule("INVALID_CLIENT_ID", "clientId", "The Application (client) ID looks like 1b2c3d4e-5f6a-…");
            }
            tenant = tenant.toLowerCase(Locale.ROOT);
            clientId = clientId.toLowerCase(Locale.ROOT);
        }
        String host = in.host() == null || in.host().isBlank()
                ? (ms ? MICROSOFT_HOST : "")
                : in.host().trim();
        if (host.isEmpty()) {
            throw rule("HOST_REQUIRED", "host", "Enter the IMAP server, for example imap.hostinger.com");
        }
        if (host.length() > 255 || !HOST.matcher(host).matches()) {
            throw rule("INVALID_HOST", "host", "Enter only the server's name, for example imap.example.com");
        }
        Integer port = in.port() == null && ms ? Integer.valueOf(993) : in.port();
        if (port == null || port < 1 || port > 65535) {
            throw rule("INVALID_PORT", "port", "Enter a port from 1 to 65535 (usually 993)");
        }
        SmtpSecurity security;
        try {
            String chosen = in.security() == null || in.security().isBlank() ? (ms ? "SSL" : "") : in.security();
            security = SmtpSecurity.valueOf(chosen.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_SECURITY", "security", "Choose SSL/TLS, STARTTLS or None");
        }
        String username = in.username() == null ? "" : in.username().trim();
        if (username.isEmpty() || username.length() > 320) {
            throw rule("USERNAME_REQUIRED", "username", "Enter the mailbox's sign-in name (usually its address)");
        }
        if (ms && !username.contains("@")) {
            throw rule("USERNAME_NOT_ADDRESS", "username", "Enter the mailbox's email address");
        }
        String folder = in.folder() == null || in.folder().isBlank()
                ? "INBOX"
                : in.folder().trim();
        if (folder.length() > 200) {
            throw rule("FOLDER_TOO_LONG", "folder", "At most 200 characters");
        }
        return new BounceMailbox.Connection(
                host.toLowerCase(Locale.ROOT), port, security, username, folder, auth, tenant, clientId);
    }

    private String name(String raw, UUID self) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the mailbox a name");
        }
        if (n.length() > 100) {
            throw rule("NAME_TOO_LONG", "name", "At most 100 characters");
        }
        if (mailboxes.nameTaken(n, self == null ? new UUID(0L, 0L) : self)) {
            throw rule("MAILBOX_NAME_TAKEN", "name", "There is already a mailbox with this name");
        }
        return n;
    }

    private static BusinessRuleException secretRequired(MailboxAuth auth) {
        return auth == MailboxAuth.MICROSOFT
                ? rule("SECRET_REQUIRED", "password", "Enter the app's client secret (its Value)")
                : rule("PASSWORD_REQUIRED", "password", "Enter the mailbox's password");
    }

    private static String password(String p) {
        if (p.length() > 500) {
            throw rule("PASSWORD_TOO_LONG", "password", "At most 500 characters");
        }
        return p;
    }

    private static String context(UUID id) {
        return "bounce_mailbox:" + id;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    static MailboxView view(BounceMailbox m) {
        return new MailboxView(
                m.getId(),
                m.getName(),
                m.getHost(),
                m.getPort(),
                m.getSecurity().name(),
                m.getUsername(),
                m.getFolder(),
                m.isEnabled(),
                m.getAuth().name(),
                m.getTenant(),
                m.getClientId(),
                m.getPasswordEnc() != null,
                m.getCheckedAt(),
                m.getCheckOk(),
                m.getCheckMessage(),
                m.getReportsFound(),
                m.getRepliesFound(),
                m.getVersion() == null ? 0 : m.getVersion());
    }

    static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
