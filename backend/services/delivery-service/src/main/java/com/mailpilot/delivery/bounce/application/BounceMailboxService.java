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
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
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
 * read-only. Reading is not in a transaction (it waits on the mail server); each report is recorded in its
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
    private static final Pattern HOST =
            Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*$");

    private final BounceMailboxRepository mailboxes;
    private final MailboxReader reader;
    private final BounceService bounces;
    private final EnvelopeEncryptor crypto;
    private final Clock clock;

    public BounceMailboxService(
            BounceMailboxRepository mailboxes,
            MailboxReader reader,
            BounceService bounces,
            EnvelopeEncryptor crypto,
            Clock clock) {
        this.mailboxes = mailboxes;
        this.reader = reader;
        this.bounces = bounces;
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
        BounceMailbox m = BounceMailbox.create(name(in.name(), null), connection(in));
        if (in.password() == null || in.password().isEmpty()) {
            throw rule("PASSWORD_REQUIRED", "password", "Enter the mailbox's password");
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
        return new ReadResult(r.ok(), r.emailsRead(), r.reportsFound(), r.message(), view(find(id)));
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
            return new ReadResult(false, 0, 0, "The saved password could not be read; enter it again", null);
        }
        Settings s = new Settings(m.getHost(), m.getPort(), m.getSecurity(), m.getUsername(), password, m.getFolder());
        Long validity = m.getUidValidity();
        Long last = m.getLastUid();
        int read = 0;
        int found = 0;
        try {
            for (int i = 0; i < BATCHES; i++) {
                Batch b = reader.read(s, validity, last, BATCH, FIRST_DAYS);
                int foundNow = 0;
                for (Fetched f : b.emails()) {
                    read++;
                    Optional<ReportParser.Report> report = ReportParser.parse(f.raw());
                    if (report.isPresent()) {
                        try {
                            foundNow += bounces.fromReport(m.getId(), f.uid(), report.get(), f.receivedAt());
                        } catch (RuntimeException e) {
                            LOG.warn("A report in bounce mailbox {} could not be recorded", m.getName(), e);
                        }
                    }
                }
                found += foundNow;
                validity = b.uidValidity();
                last = b.lastUid();
                String message = read == 0
                        ? "No new emails"
                        : read + (read == 1 ? " email" : " emails") + " read, " + found
                                + (found == 1 ? " bounce or complaint" : " bounces or complaints");
                mailboxes.recordRead(m.getId(), validity, last, Instant.now(clock), message, foundNow);
                if (!b.more()) {
                    return new ReadResult(true, read, found, message, null);
                }
            }
            return new ReadResult(true, read, found, "Read " + read + " emails; the rest are read next time", null);
        } catch (MailboxFailure e) {
            mailboxes.recordFailure(m.getId(), Instant.now(clock), cut(e.getMessage()));
            return new ReadResult(false, read, found, e.getMessage(), null);
        }
    }

    // ---- rules

    private BounceMailbox find(UUID id) {
        return mailboxes.findByIdAndDeletedAtIsNull(id).orElseThrow(() -> NotFoundException.of("Mailbox"));
    }

    private static BounceMailbox.Connection connectionOf(BounceMailbox m) {
        return new BounceMailbox.Connection(m.getHost(), m.getPort(), m.getSecurity(), m.getUsername(), m.getFolder());
    }

    private static BounceMailbox.Connection connection(MailboxInput in) {
        String host = in.host() == null ? "" : in.host().trim();
        if (host.isEmpty()) {
            throw rule("HOST_REQUIRED", "host", "Enter the IMAP server, for example imap.hostinger.com");
        }
        if (host.length() > 255 || !HOST.matcher(host).matches()) {
            throw rule("INVALID_HOST", "host", "Enter only the server's name, for example imap.example.com");
        }
        if (in.port() == null || in.port() < 1 || in.port() > 65535) {
            throw rule("INVALID_PORT", "port", "Enter a port from 1 to 65535 (usually 993)");
        }
        SmtpSecurity security;
        try {
            security = SmtpSecurity.valueOf(
                    in.security() == null ? "" : in.security().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_SECURITY", "security", "Choose SSL/TLS, STARTTLS or None");
        }
        String username = in.username() == null ? "" : in.username().trim();
        if (username.isEmpty() || username.length() > 320) {
            throw rule("USERNAME_REQUIRED", "username", "Enter the mailbox's sign-in name (usually its address)");
        }
        String folder = in.folder() == null || in.folder().isBlank()
                ? "INBOX"
                : in.folder().trim();
        if (folder.length() > 200) {
            throw rule("FOLDER_TOO_LONG", "folder", "At most 200 characters");
        }
        return new BounceMailbox.Connection(host.toLowerCase(Locale.ROOT), in.port(), security, username, folder);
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
                m.getPasswordEnc() != null,
                m.getCheckedAt(),
                m.getCheckOk(),
                m.getCheckMessage(),
                m.getReportsFound(),
                m.getVersion() == null ? 0 : m.getVersion());
    }

    static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
