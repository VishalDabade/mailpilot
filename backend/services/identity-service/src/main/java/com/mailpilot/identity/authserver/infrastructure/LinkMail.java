package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.CompanyEmail;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.web.util.HtmlUtils;

/**
 * Account emails (invitation and reset links, password-changed notices). A link is a credential: it is
 * never stored or logged, so these emails do not go through the sending pipeline. Sent in the
 * background with a few attempts.
 */
class LinkMail {

    private static final Logger log = LoggerFactory.getLogger(LinkMail.class);
    private static final Duration[] WAITS = {Duration.ZERO, Duration.ofSeconds(10), Duration.ofSeconds(60)};

    /** {@code mailpilot.identity.mail.*}; no host: no emails. Local: Mailpit on localhost:1025. */
    @ConfigurationProperties("mailpilot.identity.mail")
    record Settings(String host, int port, String security, String username, String password, String from) {

        boolean configured() {
            return host != null && !host.isBlank();
        }
    }

    private final Settings settings;
    /** MailPilot's own mail server; null when none is set. */
    private final JavaMailSenderImpl sender;

    LinkMail(Settings settings) {
        this.settings = settings;
        this.sender = settings.configured()
                ? sender(
                        settings.host(), settings.port(), settings.security(), settings.username(), settings.password())
                : null;
    }

    /** Whether an email can go: MailPilot's mail server or the company's own one is set. */
    boolean canSend(CompanyEmail.Smtp company) {
        return company != null || sender != null;
    }

    private static JavaMailSenderImpl sender(String host, int port, String security, String username, String password) {
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(host);
        s.setPort(port);
        Properties p = s.getJavaMailProperties();
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.writetimeout", "15000");
        p.put("mail.smtp.ssl.checkserveridentity", "true");
        if ("TLS".equals(security) || "SSL".equals(security)) {
            p.put("mail.smtp.ssl.enable", "true");
        } else if ("STARTTLS".equals(security)) {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
        }
        if (username != null && !username.isBlank()) {
            p.put("mail.smtp.auth", "true");
            s.setUsername(username);
            s.setPassword(password);
        }
        return s;
    }

    /** {@code company}: the company's own mail server (Company Settings), or null for MailPilot's. */
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    void send(
            String email,
            String name,
            String subject,
            String text,
            URI link,
            Instant expiresAt,
            CompanyEmail.Smtp company) {
        // link null: a notice without a button
        Thread.ofVirtual().name("link-mail").start(() -> {
            for (Duration wait : WAITS) {
                try {
                    Thread.sleep(wait);
                    if (Instant.now().isAfter(expiresAt)) {
                        return;
                    }
                    sendNow(email, name, subject, text, link, company);
                    log.info("\"{}\" sent", subject);
                    return;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    // without the message of the exception: it may hold the content
                    log.warn(
                            "\"{}\" could not be sent ({})",
                            subject,
                            e.getClass().getSimpleName());
                }
            }
        });
    }

    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    private void sendNow(String email, String name, String subject, String text, URI link, CompanyEmail.Smtp company)
            throws Exception {
        JavaMailSenderImpl through = company == null
                ? sender
                : sender(company.host(), company.port(), company.security(), company.username(), company.password());
        MimeMessage message = through.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        if (company == null) {
            helper.setFrom(settings.from(), "MailPilot");
        } else {
            helper.setFrom(company.fromEmail(), company.fromName() == null ? "MailPilot" : company.fromName());
            if (company.replyTo() != null) {
                helper.setReplyTo(company.replyTo());
            }
        }
        helper.setTo(new InternetAddress(email, name, StandardCharsets.UTF_8.name()));
        helper.setSubject(subject);
        String greeting = "Hello " + name + ",";
        String button = link == null
                ? ""
                : "<p><a href=\"" + HtmlUtils.htmlEscape(link.toString(), "UTF-8")
                        + "\" style=\"display:inline-block;background:#1677ff;color:#ffffff;padding:10px 16px;"
                        + "border-radius:6px;text-decoration:none\">" + HtmlUtils.htmlEscape(subject, "UTF-8")
                        + "</a></p>";
        helper.setText(
                greeting + "\n\n" + text + "\n\n" + (link == null ? "" : link + "\n"),
                "<div style=\"max-width:560px;margin:0 auto;padding:24px;font-family:Arial,sans-serif;font-size:15px;"
                        + "line-height:1.5\"><p>" + HtmlUtils.htmlEscape(greeting, "UTF-8") + "</p><p>"
                        + HtmlUtils.htmlEscape(text, "UTF-8") + "</p>" + button + "</div>");
        through.send(message);
    }
}
