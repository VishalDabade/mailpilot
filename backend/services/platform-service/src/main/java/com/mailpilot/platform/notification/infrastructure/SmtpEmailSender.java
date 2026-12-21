package com.mailpilot.platform.notification.infrastructure;

import com.mailpilot.platform.notification.application.EmailSender;
import com.mailpilot.platform.notification.application.NotificationProperties;
import com.mailpilot.platform.notification.application.NotificationViews.OutgoingEmail;
import com.mailpilot.platform.settings.application.CompanyEmailService;
import com.mailpilot.platform.settings.application.CompanySettingsService;
import com.mailpilot.platform.settings.application.SettingsViews.Logo;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Notification emails over SMTP: short, plain, with the company's name and logo (F-04) and a button
 * back into the app. Text and HTML parts, so every mail program shows it.
 */
@Component
@EnableConfigurationProperties(SmtpEmailSender.Settings.class)
class SmtpEmailSender implements EmailSender, CompanyEmailService.Tester {

    /** {@code mailpilot.platform.mail.*}: the same SMTP settings as identity-service. */
    @ConfigurationProperties("mailpilot.platform.mail")
    record Settings(String host, int port, String security, String username, String password) {}

    private final JavaMailSender sender;
    private final NotificationProperties props;
    private final CompanySettingsService company;
    private final CompanyEmailService companyEmail;

    /** The company's own mail server, made again when its settings change (by version). */
    private volatile JavaMailSenderImpl companySender;

    private volatile long companyVersion = -1;

    @Autowired
    SmtpEmailSender(
            Settings settings,
            NotificationProperties props,
            CompanySettingsService company,
            CompanyEmailService companyEmail) {
        this(mailSender(settings), props, company, companyEmail);
    }

    SmtpEmailSender(
            JavaMailSender sender,
            NotificationProperties props,
            CompanySettingsService company,
            CompanyEmailService companyEmail) {
        this.sender = sender;
        this.props = props;
        this.company = company;
        this.companyEmail = companyEmail;
    }

    /** The company's SMTP server as a sender (TLS as chosen; "SSL" is TLS from the start). */
    static JavaMailSenderImpl mailSender(CompanyEmailService.Smtp s) {
        String security = "SSL".equals(s.security()) ? "TLS" : s.security();
        return mailSender(new Settings(s.host(), s.port(), security, s.username(), s.password()));
    }

    private JavaMailSender companySender(CompanyEmailService.Smtp s) {
        if (companySender == null || companyVersion != s.version()) {
            companySender = mailSender(s);
            companyVersion = s.version();
        }
        return companySender;
    }

    @Override
    public void sendTest(CompanyEmailService.Smtp s, String to, String toName) {
        JavaMailSenderImpl mail = mailSender(s);
        try {
            MimeMessage message = mail.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(s.fromEmail(), s.fromName(), "UTF-8"));
            if (s.replyTo() != null) {
                helper.setReplyTo(s.replyTo());
            }
            helper.setTo(new InternetAddress(to, toName, "UTF-8"));
            helper.setSubject("Test email from MailPilot");
            helper.setText(
                    "This test email came through your company's email settings in MailPilot."
                            + " Invitations and notifications can be sent this way.",
                    "<p>This test email came through your company's email settings in MailPilot.</p>"
                            + "<p>Invitations and notifications can be sent this way.</p>");
            mail.send(message);
        } catch (org.springframework.mail.MailAuthenticationException e) {
            throw new IllegalStateException("The server refused the user name or password", e);
        } catch (org.springframework.mail.MailException
                | jakarta.mail.MessagingException
                | java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(explain(e, s), e);
        }
    }

    /** What went wrong, in words. */
    static String explain(Exception e, CompanyEmailService.Smtp s) {
        Throwable c = e;
        for (int i = 0; i < 10 && c.getCause() != null; i++) {
            c = c.getCause();
        }
        String where = s.host() + " on port " + s.port();
        if (c instanceof java.net.UnknownHostException) {
            return "MailPilot could not find the server " + s.host() + ". Check the server name.";
        }
        if (c instanceof java.net.ConnectException) {
            return "Could not connect to " + where + ". Check the server and port.";
        }
        if (c instanceof java.net.SocketTimeoutException) {
            return "No answer from " + where + ". Check the port and security.";
        }
        if (c instanceof javax.net.ssl.SSLException) {
            return "The secure connection to " + where + " failed. Port 465 usually needs SSL/TLS, 587 STARTTLS.";
        }
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return "The server said: " + (m.length() > 300 ? m.substring(0, 300) : m);
    }

    static JavaMailSenderImpl mailSender(Settings settings) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(settings.host());
        mail.setPort(settings.port());
        Properties p = mail.getJavaMailProperties();
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.writetimeout", "15000");
        p.put("mail.smtp.ssl.checkserveridentity", "true");
        if ("TLS".equals(settings.security())) {
            p.put("mail.smtp.ssl.enable", "true");
        } else if ("STARTTLS".equals(settings.security())) {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
        }
        if (settings.username() != null && !settings.username().isBlank()) {
            p.put("mail.smtp.auth", "true");
            mail.setUsername(settings.username());
            mail.setPassword(settings.password());
        }
        return mail;
    }

    @Override
    public void send(OutgoingEmail email) throws Exception {
        String companyName = company.current().getName();
        Logo logo = logo();
        // the company's own mail server when it is switched on, else MailPilot's
        CompanyEmailService.Smtp own = companyEmail.active().orElse(null);
        JavaMailSender through = own == null ? sender : companySender(own);
        MimeMessage message = through.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        if (own != null) {
            helper.setFrom(new InternetAddress(
                    own.fromEmail(), own.fromName() == null ? companyName : own.fromName(), "UTF-8"));
            if (own.replyTo() != null) {
                helper.setReplyTo(own.replyTo());
            }
        } else {
            helper.setFrom(new InternetAddress(props.mailFrom(), companyName + " via MailPilot", "UTF-8"));
        }
        helper.setTo(new InternetAddress(email.to(), email.toName(), "UTF-8"));
        helper.setSubject(email.subject());
        helper.setText(text(email, companyName), html(email, companyName, logo != null));
        if (logo != null) {
            helper.addInline("logo", new ByteArrayResource(logo.content()), logo.contentType());
        }
        message.setHeader("Auto-Submitted", "auto-generated");
        through.send(message);
    }

    private Logo logo() {
        if (company.current().getLogoKey() == null) {
            return null;
        }
        try {
            return company.logo();
        } catch (RuntimeException e) {
            return null; // the email still goes, without the logo
        }
    }

    static String text(OutgoingEmail email, String companyName) {
        StringBuilder out = new StringBuilder();
        out.append("Hello ")
                .append(email.toName() == null ? "" : email.toName())
                .append(",\n\n");
        out.append(email.subject()).append("\n\n").append(email.body()).append("\n\n");
        if (email.link() != null) {
            out.append("Open MailPilot: ").append(email.link()).append("\n\n");
        }
        out.append("— ").append(companyName).append("\n\n");
        out.append("You can choose which notifications you get by email in MailPilot, under My profile.");
        return out.toString();
    }

    static String html(OutgoingEmail email, String companyName, boolean withLogo) {
        String name = HtmlUtils.htmlEscape(email.toName() == null ? "" : email.toName());
        String button = email.link() == null
                ? ""
                : "<p style=\"margin:24px 0\"><a href=\"" + HtmlUtils.htmlEscape(email.link())
                        + "\" style=\"background:#15803d;color:#ffffff;padding:10px 18px;border-radius:6px;"
                        + "text-decoration:none;display:inline-block\">Open MailPilot</a></p>";
        String logo = withLogo
                ? "<img src=\"cid:logo\" alt=\"" + HtmlUtils.htmlEscape(companyName)
                        + "\" style=\"max-height:48px;max-width:200px\">"
                : "<strong style=\"font-size:18px\">" + HtmlUtils.htmlEscape(companyName) + "</strong>";
        return "<!DOCTYPE html><html><body style=\"margin:0;background:#f5f5f5;font-family:Arial,sans-serif;"
                + "color:#1f1f1f\"><div style=\"max-width:560px;margin:0 auto;padding:24px\">"
                + "<div style=\"padding:8px 0 16px\">" + logo + "</div>"
                + "<div style=\"background:#ffffff;border-radius:8px;padding:24px\">"
                + "<p>Hello " + name + ",</p>"
                + "<h2 style=\"font-size:18px;margin:16px 0 8px\">" + HtmlUtils.htmlEscape(email.subject()) + "</h2>"
                + "<p style=\"line-height:1.5\">" + HtmlUtils.htmlEscape(email.body()) + "</p>"
                + button + "</div>"
                + "<p style=\"font-size:12px;color:#8c8c8c;padding:16px 0\">You can choose which notifications you"
                + " get by email in MailPilot, under My profile.</p></div></body></html>";
    }
}
