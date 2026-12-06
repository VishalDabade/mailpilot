package com.mailpilot.notification.config;

import com.mailpilot.notification.email.domain.MailGateway;
import com.mailpilot.notification.email.domain.OutgoingEmail;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/** Mail transport chosen by {@code mailpilot.notification.mail.mode}. */
@Configuration(proxyBeanMethods = false)
public class MailGateways {

    private static final Logger log = LoggerFactory.getLogger(MailGateways.class);

    @Bean
    @ConditionalOnProperty(name = "mailpilot.notification.mail.mode", havingValue = "smtp", matchIfMissing = true)
    MailGateway smtpMailGateway(JavaMailSender mail, NotificationProperties properties) {
        return email -> {
            MimeMessage message = mail.createMimeMessage();
            fill(message, properties.mail().from(), email);
            mail.send(message);
        };
    }

    /** Local development: writes each email as an .eml file instead of sending it. */
    @Bean
    @ConditionalOnProperty(name = "mailpilot.notification.mail.mode", havingValue = "file")
    MailGateway fileMailGateway(NotificationProperties properties) throws Exception {
        Path dir = Path.of(properties.mail().fileDirectory()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        log.warn("Local mail mode: emails are written to {} and not sent", dir);
        return email -> {
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            fill(message, properties.mail().from(), email);
            Path file = dir.resolve(System.currentTimeMillis() + "-" + java.util.UUID.randomUUID() + ".eml");
            try (OutputStream out = Files.newOutputStream(file)) {
                message.writeTo(out);
            }
            log.info("Email \"{}\" written to {}", email.subject(), file.getFileName());
        };
    }

    @Bean
    @ConditionalOnProperty(name = "mailpilot.notification.mail.mode", havingValue = "recording")
    RecordingMailGateway recordingMailGateway() {
        return new RecordingMailGateway();
    }

    static void fill(MimeMessage message, String from, OutgoingEmail email) throws Exception {
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(new InternetAddress(from));
        helper.setTo(email.to());
        helper.setSubject(email.subject());
        helper.setText(email.text(), email.html());
    }

    /** Tests: keeps emails in memory; can be told to fail. */
    public static class RecordingMailGateway implements MailGateway {
        private final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();
        private volatile boolean down;

        @Override
        public void send(OutgoingEmail email) {
            if (down) {
                throw new IllegalStateException("mail transport unavailable");
            }
            sent.add(email);
        }

        public List<OutgoingEmail> sent() {
            return List.copyOf(sent);
        }

        public void down(boolean value) {
            down = value;
        }

        public void clear() {
            sent.clear();
        }
    }
}
