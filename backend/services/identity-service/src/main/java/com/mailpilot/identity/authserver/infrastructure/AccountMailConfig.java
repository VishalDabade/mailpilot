package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.AccountMail;
import com.mailpilot.identity.account.application.CompanyEmail;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Account emails go out by SMTP when {@code mailpilot.identity.mail.host} is set (locally: Mailpit).
 * {@code mailpilot.identity.mail.log-links=true} (local development only) also writes the links to the
 * log; a link is a credential, so never in shared environments. With neither, a warning says nothing
 * was sent; an invitation can be resent later.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LinkMail.Settings.class)
public class AccountMailConfig {

    private static final Logger log = LoggerFactory.getLogger(AccountMailConfig.class);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMMM yyyy HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    @Bean
    AccountMail accountMail(
            @Value("${mailpilot.identity.mail.log-links:false}") boolean logLinks,
            LinkMail.Settings settings,
            CompanyEmail company) {
        LinkMail mail = new LinkMail(settings);
        if (logLinks) {
            log.warn("mailpilot.identity.mail.log-links=true: account links are logged. Local development only.");
        }
        return new AccountMail() {
            @Override
            public void invitation(String email, String name, URI link, Instant expiresAt) {
                send(
                        email,
                        name,
                        "Set up your MailPilot account",
                        "You have been invited to MailPilot. Choose your password with this link. It works once, until "
                                + WHEN.format(expiresAt) + ".",
                        link,
                        expiresAt,
                        "invitation");
            }

            @Override
            public void passwordReset(String email, String name, URI link, Instant expiresAt) {
                send(
                        email,
                        name,
                        "Reset your MailPilot password",
                        "Somebody asked for a new password for your MailPilot account. If it was you, use this link."
                                + " It works once, until " + WHEN.format(expiresAt) + ". Otherwise do nothing.",
                        link,
                        expiresAt,
                        "password reset");
            }

            @Override
            public void passwordChanged(String email, String name, Instant when) {
                send(
                        email,
                        name,
                        "Your MailPilot password was changed",
                        "The password of your MailPilot account was changed on " + WHEN.format(when)
                                + ". If this was not you, reset your password now and tell your administrator.",
                        null,
                        when.plusSeconds(3600),
                        "password-changed notice");
            }

            private void send(
                    String email, String name, String subject, String text, URI link, Instant expiresAt, String what) {
                if (logLinks && link != null) {
                    log.info("DEV ONLY - {} for {} (valid until {}): {}", what, email, expiresAt, link);
                }
                // the company's own mail server (Company Settings) when switched on, else MailPilot's
                CompanyEmail.Smtp own = company.active().orElse(null);
                if (mail.canSend(own)) {
                    mail.send(email, name, subject, text, link, expiresAt, own);
                } else if (!logLinks) {
                    log.warn("No email delivery configured: the {} was not sent", what);
                }
            }
        };
    }
}
