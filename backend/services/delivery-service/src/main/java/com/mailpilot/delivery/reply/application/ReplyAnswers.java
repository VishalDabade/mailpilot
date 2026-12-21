package com.mailpilot.delivery.reply.application;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.delivery.provider.application.FromDomains;
import com.mailpilot.delivery.provider.application.MailGateway;
import com.mailpilot.delivery.provider.application.MailGateway.MailFailure;
import com.mailpilot.delivery.provider.application.MailGateway.Outgoing;
import com.mailpilot.delivery.provider.application.MailText;
import com.mailpilot.delivery.provider.application.ProviderService;
import com.mailpilot.delivery.provider.application.ProviderService.SendingProvider;
import com.mailpilot.delivery.reply.application.ReplyViews.AnswerInput;
import com.mailpilot.delivery.reply.application.ReplyViews.Design;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyDetail;
import com.mailpilot.delivery.reply.application.ReplyViews.TemplateInput;
import com.mailpilot.delivery.sending.application.ContactFields;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Answers to replies, written in MailPilot's reply editor (T-01): To (the person who replied unless changed), Cc
 * and Bcc, subject and formatted text, sent from the address the reply went to (the mailbox's, else the
 * campaign's From) through the email provider of that address's domain (else the default), signed like
 * campaigns. In-Reply-To and References name the reply, so mail programs keep the conversation together; the
 * reply is quoted below the answer under a From / Sent / To / Subject heading. The HTML is cleaned
 * ({@link AnswerHtml}). An email template can go below the text, filled in for the contact like a campaign and
 * keeping its design ({@link DesignHtml}). Every try is kept with the reply.
 *
 * <p>Needs {@code campaign.reply.send}; with OWN scope, only replies to one's own campaigns.
 */
@Service
public class ReplyAnswers {

    public static final String SEND = "campaign.reply.send";
    static final int MAX_TEXT = 20_000;
    static final int MAX_HTML = 200_000;
    static final int MAX_SUBJECT = 300;
    static final int MAX_RECIPIENTS = 20;
    private static final int MAX_QUOTE = 10_000;
    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@<>()\",;:\\\\\\[\\]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern(
                    "EEEE, d MMMM yyyy HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);
    private static final String LINE = "________________________________";

    private final ReplyService replies;
    private final ProviderService providers;
    private final FromDomains domains;
    private final MailGateway mail;
    private final ContactFields contacts;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public ReplyAnswers(
            ReplyService replies,
            ProviderService providers,
            FromDomains domains,
            MailGateway mail,
            ContactFields contacts,
            NamedParameterJdbcTemplate jdbc,
            Clock clock) {
        this.replies = replies;
        this.providers = providers;
        this.domains = domains;
        this.mail = mail;
        this.contacts = contacts;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** What the answer needs from the reply. */
    private record Source(
            UUID ownerId,
            UUID messageId,
            String headerId,
            String mailboxAddress,
            String campaignFrom,
            String campaignFromName) {}

    /** Who it goes to: each address once, To before Cc before Bcc. */
    record Recipients(List<String> to, List<String> cc, List<String> bcc) {}

    /** The answer as sent: formatted and plain, each with the quoted reply. */
    record Body(String html, String text, String ownHtml, String ownText) {}

    /** A template's HTML for the answer: filled in for the contact who replied, cleaned, its design kept. */
    public Design template(UUID replyId, TemplateInput in) {
        replies.get(replyId);
        Source src = source(replyId);
        String html = in == null || in.html() == null ? "" : in.html();
        if (html.isBlank()) {
            throw rule("TEMPLATE_EMPTY", "html", "This template is empty");
        }
        if (html.length() > DesignHtml.MAX) {
            throw rule("TEMPLATE_TOO_LONG", "html", "This template is too large");
        }
        return DesignHtml.fromDocument(contacts.fill(src.messageId(), html));
    }

    /** Not in a transaction: it waits on the mail server. A failure is kept, then reported. */
    public ReplyDetail answer(UUID replyId, AnswerInput in) {
        MailPilotPrincipal me =
                MailPilotSecurity.currentUser().orElseThrow(() -> new IllegalStateException("No signed-in user"));
        ReplyDetail reply = replies.get(replyId);
        Source src = source(replyId);
        AnswerInput a = in == null ? new AnswerInput(null, null, null, null, null, null, null) : in;
        Recipients who = recipients(a, reply.reply().fromEmail());
        String subject = subject(a.subject(), reply.reply().subject());
        String from = src.mailboxAddress() != null && src.mailboxAddress().contains("@")
                ? src.mailboxAddress().trim().toLowerCase(Locale.ROOT)
                : src.campaignFrom();
        Body body = body(a, reply, from);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Message-ID", "<" + UuidV7.generate() + "@" + from.substring(from.lastIndexOf('@') + 1) + ">");
        if (src.headerId() != null && src.headerId().startsWith("<")) {
            headers.put("In-Reply-To", src.headerId());
            headers.put("References", src.headerId());
        }
        UUID providerId = null;
        String error = null;
        try {
            SendingProvider provider = providers.forSending(domains.providerFor(from));
            providerId = provider.id();
            mail.send(
                    provider.settings(),
                    new Outgoing(
                                    from,
                                    src.campaignFromName(),
                                    null,
                                    who.to(),
                                    subject,
                                    body.html(),
                                    body.text(),
                                    headers)
                            .withCopies(who.cc(), who.bcc())
                            .signedWith(domains.dkimFor(from).orElse(null)));
        } catch (MailFailure | BusinessRuleException e) {
            error = e.getMessage();
        }
        keep(
                replyId,
                from,
                src.campaignFromName(),
                who,
                subject,
                body,
                headers.get("Message-ID"),
                providerId,
                error,
                me);
        if (error != null) {
            throw new BusinessRuleException("SEND_FAILED", "Your answer was not sent: " + error);
        }
        replies.markRead(replyId, true);
        return replies.get(replyId);
    }

    /** With OWN scope, only for replies to one's own campaigns. */
    private Source source(UUID replyId) {
        Source src = jdbc.queryForObject(
                """
                select r.owner_id, r.message_id, r.header_id, b.username, j.from_email, j.from_name
                from reply r join send_job j on j.id = r.job_id join bounce_mailbox b on b.id = r.mailbox_id
                where r.id = :id
                """,
                new MapSqlParameterSource("id", replyId),
                (rs, i) -> new Source(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6)));
        Optional<UUID> limit = MailPilotSecurity.ownerLimit(SEND);
        if (limit.isPresent() && !limit.get().equals(src.ownerId())) {
            throw NotFoundException.of("Reply");
        }
        return src;
    }

    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    private void keep(
            UUID replyId,
            String from,
            String fromName,
            Recipients who,
            String subject,
            Body body,
            String headerId,
            UUID providerId,
            String error,
            MailPilotPrincipal me) {
        jdbc.update(
                """
                insert into reply_answer (id, reply_id, from_email, from_name, to_email, cc_emails, bcc_emails,
                                          subject, text_body, html_body, header_id, provider_id, status, error,
                                          sent_by, sent_by_name, sent_at)
                values (:id, :reply, :from, :fromName, :to, :cc, :bcc, :subject, :text, :html, :headerId, :provider,
                        :status, :error, :by, :byName, :at)
                """,
                new MapSqlParameterSource()
                        .addValue("id", UuidV7.generate())
                        .addValue("reply", replyId)
                        .addValue("from", from)
                        .addValue("fromName", fromName == null || fromName.length() <= 100 ? fromName : null)
                        .addValue("to", String.join(", ", who.to()))
                        .addValue("cc", who.cc().isEmpty() ? null : String.join(", ", who.cc()))
                        .addValue("bcc", who.bcc().isEmpty() ? null : String.join(", ", who.bcc()))
                        .addValue("subject", subject)
                        .addValue("text", body.ownText())
                        .addValue("html", body.ownHtml())
                        .addValue("headerId", headerId)
                        .addValue("provider", providerId)
                        .addValue("status", error == null ? "SENT" : "FAILED")
                        .addValue("error", error == null || error.length() <= 500 ? error : error.substring(0, 500))
                        .addValue("by", me.userId())
                        .addValue("byName", me.name() == null ? me.email() : me.name())
                        .addValue("at", Timestamp.from(Instant.now(clock))));
    }

    // ---- the parts

    /** To defaults to the person who replied; at most {@link #MAX_RECIPIENTS} addresses in all. */
    static Recipients recipients(AnswerInput in, String replier) {
        Set<String> seen = new HashSet<>();
        List<String> to = addresses(in.to(), "to", seen);
        if (in.to() == null) {
            to = addresses(List.of(replier), "to", seen);
        }
        List<String> cc = addresses(in.cc(), "cc", seen);
        List<String> bcc = addresses(in.bcc(), "bcc", seen);
        if (to.isEmpty()) {
            throw rule("TO_REQUIRED", "to", "Add at least one address to send the answer to");
        }
        if (to.size() + cc.size() + bcc.size() > MAX_RECIPIENTS) {
            throw rule("TOO_MANY_RECIPIENTS", "to", "Send an answer to at most " + MAX_RECIPIENTS + " addresses");
        }
        return new Recipients(to, cc, bcc);
    }

    private static List<String> addresses(List<String> raw, String field, Set<String> seen) {
        List<String> out = new ArrayList<>();
        for (String r : raw == null ? List.<String>of() : raw) {
            String a = r == null ? "" : r.trim();
            if (a.isEmpty()) {
                continue;
            }
            if (a.length() > 320 || !EMAIL.matcher(a).matches()) {
                throw rule("INVALID_EMAIL", field, "Not a valid address: " + a);
            }
            int at = a.lastIndexOf('@');
            a = a.substring(0, at) + a.substring(at).toLowerCase(Locale.ROOT);
            if (seen.add(a.toLowerCase(Locale.ROOT))) {
                out.add(a);
            }
        }
        return out;
    }

    /** The subject given, else "Re: " and the reply's (without piling up "Re:"s). */
    static String subject(String given, String replySubject) {
        String s = given == null ? "" : given.replaceAll("\\p{Cntrl}", " ").trim();
        if (s.isEmpty()) {
            String base = replySubject == null
                    ? ""
                    : replySubject.replaceAll("\\p{Cntrl}", " ").trim();
            s = base.regionMatches(true, 0, "re:", 0, 3) ? base : ("Re: " + base).trim();
        }
        if (s.length() > MAX_SUBJECT) {
            throw rule("SUBJECT_TOO_LONG", "subject", "At most " + MAX_SUBJECT + " characters");
        }
        return s;
    }

    /** The editor's HTML (cleaned), else the plain text; then the reply quoted below. */
    static Body body(AnswerInput in, ReplyDetail reply, String mailbox) {
        if (in.design() != null
                && in.design().html() != null
                && in.design().html().length() > DesignHtml.MAX * 2) {
            throw rule("TEXT_TOO_LONG", "design", "The template is too large");
        }
        Design design = DesignHtml.clean(in.design());
        String ownHtml;
        String ownText;
        if (design != null && !written(in.html())) {
            ownHtml = "";
            ownText = "";
        } else if (in.html() != null && !in.html().isBlank()) {
            if (in.html().length() > MAX_HTML) {
                throw rule("TEXT_TOO_LONG", "html", "The answer is too long");
            }
            ownHtml = AnswerHtml.clean(in.html());
            ownText = MailText.of(ownHtml).strip();
        } else {
            ownText = in.text() == null ? "" : in.text().replace("\r\n", "\n").strip();
            ownHtml = "<div>" + escape(ownText).replace("\n", "<br>") + "</div>";
        }
        if (ownText.isEmpty() && design == null) {
            throw rule("TEXT_REQUIRED", "text", "Write your answer");
        }
        if (ownText.length() > MAX_TEXT) {
            throw rule("TEXT_TOO_LONG", "text", "At most " + MAX_TEXT + " characters");
        }
        String html = "<div style=\"font-family:Calibri,Arial,sans-serif;font-size:14px\">" + ownHtml + "</div>";
        if (design != null) {
            // Gmail and others read a style sheet only in the head
            html = "<!doctype html><html><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>"
                    + design.css() + "</style></head><body>" + html + "<br>" + design.html()
                    + quoteHtml(reply, mailbox) + "</body></html>";
            ownHtml = ownHtml + "<style>" + design.css() + "</style>" + design.html();
            ownText = (ownText + "\n\n" + MailText.of(design.html())).strip();
        } else {
            html += quoteHtml(reply, mailbox);
        }
        String quote = quote(reply, mailbox);
        return new Body(html, quote.isEmpty() ? ownText : ownText + "\n\n" + quote, ownHtml, ownText);
    }

    /** Whether the editor's HTML has any text: an empty editor still holds a line break or two. */
    private static boolean written(String html) {
        return html != null
                && !html.replaceAll("<[^>]*>", "").replace("&nbsp;", " ").isBlank();
    }

    /** The reply under a line and a From / Sent / To / Subject heading, as mail programs quote. */
    static String quote(ReplyDetail reply, String mailbox) {
        String body = original(reply);
        StringBuilder b = new StringBuilder(LINE).append('\n');
        for (String[] row : heading(reply, mailbox)) {
            b.append(row[0]).append(": ").append(row[1]).append('\n');
        }
        return b.append('\n').append(body).toString().strip();
    }

    static String quoteHtml(ReplyDetail reply, String mailbox) {
        StringBuilder b = new StringBuilder("<hr style=\"border:none;border-top:1px solid #e1e1e1;margin:16px 0 8px\">")
                .append("<div style=\"font-family:Calibri,Arial,sans-serif;font-size:13px;color:#000\">");
        for (String[] row : heading(reply, mailbox)) {
            b.append("<b>")
                    .append(row[0])
                    .append(":</b> ")
                    .append(escape(row[1]))
                    .append("<br>");
        }
        b.append("</div><br><div style=\"font-family:Calibri,Arial,sans-serif;font-size:13px\">");
        // tables and web pictures of the earlier emails stay, as in a mail program
        String html = reply.html() == null
                ? ""
                : DesignHtml.fromDocument(reply.html()).html();
        if (!MailText.of(html).isBlank() && html.length() <= MAX_QUOTE * 4) {
            b.append(html);
        } else {
            b.append(escape(original(reply)).replace("\n", "<br>"));
        }
        return b.append("</div>").toString();
    }

    private static List<String[]> heading(ReplyDetail reply, String mailbox) {
        String who =
                reply.reply().fromName() == null || reply.reply().fromName().isBlank()
                        ? reply.reply().fromEmail()
                        : reply.reply().fromName() + " <" + reply.reply().fromEmail() + ">";
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"From", who});
        if (reply.reply().receivedAt() != null) {
            rows.add(new String[] {"Sent", WHEN.format(reply.reply().receivedAt())});
        }
        rows.add(new String[] {"To", reply.to().isEmpty() ? mailbox : String.join("; ", reply.to())});
        if (!reply.cc().isEmpty()) {
            rows.add(new String[] {"Cc", String.join("; ", reply.cc())});
        }
        rows.add(new String[] {
            "Subject", reply.reply().subject() == null ? "" : reply.reply().subject()
        });
        return rows;
    }

    private static String original(ReplyDetail reply) {
        String body =
                reply.text() == null ? "" : reply.text().replace("\r\n", "\n").strip();
        if (body.isEmpty() && reply.html() != null) {
            body = MailText.of(reply.html()).strip();
        }
        return body.length() > MAX_QUOTE ? body.substring(0, MAX_QUOTE) + "\n[…]" : body;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return ProviderService.rule(code, field, message);
    }
}
