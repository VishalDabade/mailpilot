package com.mailpilot.delivery.provider.infrastructure;

import com.mailpilot.delivery.provider.application.MailGateway;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.UnsupportedEncodingException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.net.ssl.SSLException;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** SMTP with Jakarta Mail: one connection per check or test email; failures become plain sentences. */
@Component
class SmtpMailGateway implements MailGateway {

    private static final Logger LOG = LoggerFactory.getLogger(SmtpMailGateway.class);

    private final Duration connectTimeout;
    private final Duration readTimeout;

    SmtpMailGateway(
            @Value("${mailpilot.delivery.smtp.connect-timeout:10s}") Duration connectTimeout,
            @Value("${mailpilot.delivery.smtp.read-timeout:20s}") Duration readTimeout) {
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
    }

    @Override
    public void check(SmtpSettings s) {
        Session session = session(s);
        try (Transport t = session.getTransport()) {
            connect(t, s);
        } catch (MessagingException e) {
            throw failure(e, s);
        }
    }

    @Override
    public List<Result> sendEach(SmtpSettings s, List<Outgoing> emails) {
        Session session = session(s);
        List<Result> results = new ArrayList<>();
        try (Transport t = session.getTransport()) {
            try {
                connect(t, s);
            } catch (MessagingException e) {
                throw new MailFailure(explain(e, s), e, e instanceof AuthenticationFailedException);
            }
            for (int i = 0; i < emails.size(); i++) {
                if (!t.isConnected()) {
                    // the connection broke: the rest wait for the next try
                    while (results.size() < emails.size()) {
                        results.add(new Result(Outcome.TEMPORARY, "The connection to the server was lost"));
                    }
                    break;
                }
                results.add(sendOne(t, session, emails.get(i), s));
            }
        } catch (MessagingException e) {
            // closing failed: what was sent is sent
            LOG.debug("Closing the SMTP connection failed: {}", e.toString());
        }
        while (results.size() < emails.size()) {
            results.add(new Result(Outcome.TEMPORARY, "Not sent"));
        }
        return results;
    }

    private static Result sendOne(Transport t, Session session, Outgoing email, SmtpSettings s) {
        try {
            MimeMessage m = message(session, email);
            t.sendMessage(m, envelope(m, email));
            String reply = t instanceof SMTPTransport st ? st.getLastServerResponse() : "250 OK";
            return new Result(Outcome.SENT, reply == null ? "250 OK" : reply.trim());
        } catch (MessagingException e) {
            int code = replyCode(e);
            String why = code > 0 ? reply(rootCause(e)) : explain(e, s);
            if (code >= 500) {
                return new Result(addressRefused(e) ? Outcome.BOUNCED : Outcome.PERMANENT, why);
            }
            return new Result(Outcome.TEMPORARY, why);
        }
    }

    /** The SMTP reply code of the failure, or 0 when it never got one (the connection, an address). */
    static int replyCode(MessagingException e) {
        for (Exception x = e; x != null; x = x instanceof MessagingException me ? me.getNextException() : null) {
            if (x instanceof SMTPAddressFailedException af) {
                return af.getReturnCode();
            }
            if (x instanceof SMTPSendFailedException sf) {
                return sf.getReturnCode();
            }
        }
        return 0;
    }

    private static boolean addressRefused(MessagingException e) {
        for (Exception x = e; x != null; x = x instanceof MessagingException me ? me.getNextException() : null) {
            if (x instanceof SMTPAddressFailedException) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void send(SmtpSettings s, Outgoing email) {
        Session session = session(s);
        try (Transport t = session.getTransport()) {
            MimeMessage m = message(session, email);
            connect(t, s);
            t.sendMessage(m, envelope(m, email));
        } catch (MessagingException e) {
            throw failure(e, s);
        }
    }

    private void connect(Transport t, SmtpSettings s) throws MessagingException {
        if (s.username() == null || s.username().isBlank()) {
            t.connect();
        } else {
            t.connect(s.host(), s.port(), s.username(), s.password() == null ? "" : s.password());
        }
    }

    private Session session(SmtpSettings s) {
        boolean ssl = s.security() == SmtpSecurity.SSL;
        String protocol = ssl ? "smtps" : "smtp";
        String p = "mail." + protocol + ".";
        Properties props = new Properties();
        props.put("mail.transport.protocol", protocol);
        props.put(p + "host", s.host());
        props.put(p + "port", String.valueOf(s.port()));
        props.put(
                p + "auth", String.valueOf(s.username() != null && !s.username().isBlank()));
        props.put(p + "connectiontimeout", String.valueOf(connectTimeout.toMillis()));
        props.put(p + "timeout", String.valueOf(readTimeout.toMillis()));
        props.put(p + "writetimeout", String.valueOf(readTimeout.toMillis()));
        if (s.security() == SmtpSecurity.STARTTLS) {
            props.put(p + "starttls.enable", "true");
            props.put(p + "starttls.required", "true");
        }
        if (s.security() != SmtpSecurity.NONE) {
            props.put(p + "ssl.checkserveridentity", "true");
            props.put(p + "ssl.protocols", "TLSv1.2 TLSv1.3");
        }
        return Session.getInstance(props);
    }

    /** Keeps a Message-ID given in the headers instead of making a new one. */
    private static final class KeptIdMessage extends MimeMessage {

        private final String messageId;

        KeptIdMessage(Session session, String messageId) {
            super(session);
            this.messageId = messageId;
        }

        @Override
        protected void updateMessageID() throws MessagingException {
            if (messageId == null) {
                super.updateMessageID();
            } else {
                setHeader("Message-ID", messageId);
            }
        }
    }

    private static InternetAddress[] addresses(List<String> list) throws MessagingException {
        InternetAddress[] out = new InternetAddress[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = new InternetAddress(list.get(i), true);
        }
        return out;
    }

    /** Everyone it goes to: To and Cc from the headers, Bcc only here (never written into the email). */
    private static jakarta.mail.Address[] envelope(MimeMessage m, Outgoing e) throws MessagingException {
        List<jakarta.mail.Address> all = new ArrayList<>(List.of(m.getAllRecipients()));
        all.addAll(List.of(addresses(e.bcc())));
        return all.toArray(jakarta.mail.Address[]::new);
    }

    private static MimeMessage message(Session session, Outgoing e) throws MessagingException {
        MimeMessage m = new KeptIdMessage(session, e.headers().get("Message-ID"));
        try {
            m.setFrom(new InternetAddress(e.fromEmail(), e.fromName(), StandardCharsets.UTF_8.name()));
        } catch (UnsupportedEncodingException ex) {
            m.setFrom(new InternetAddress(e.fromEmail()));
        }
        if (e.replyTo() != null) {
            m.setReplyTo(new InternetAddress[] {new InternetAddress(e.replyTo())});
        }
        InternetAddress[] to = new InternetAddress[e.to().size()];
        for (int i = 0; i < to.length; i++) {
            to[i] = new InternetAddress(e.to().get(i), true);
        }
        m.setRecipients(Message.RecipientType.TO, to);
        if (!e.cc().isEmpty()) {
            m.setRecipients(Message.RecipientType.CC, addresses(e.cc()));
        }
        m.setSubject(e.subject(), StandardCharsets.UTF_8.name());
        m.setSentDate(new Date());
        MimeBodyPart text = new MimeBodyPart();
        text.setText(e.text(), StandardCharsets.UTF_8.name());
        MimeBodyPart html = new MimeBodyPart();
        html.setContent(e.html(), "text/html; charset=UTF-8");
        MimeMultipart body = new MimeMultipart("alternative", text, html);
        m.setContent(body);
        for (Map.Entry<String, String> h : e.headers().entrySet()) {
            if (!h.getKey().equalsIgnoreCase("Message-ID")) {
                m.setHeader(h.getKey(), h.getValue());
            }
        }
        m.saveChanges();
        if (e.dkim() == null) {
            return m;
        }
        // signed on the exact bytes that go out; the signed message writes those bytes unchanged
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            m.writeTo(bytes);
        } catch (java.io.IOException ex) {
            throw new MessagingException("The email could not be written", ex);
        }
        return new SignedMessage(session, DkimSigner.sign(bytes.toByteArray(), e.dkim(), java.time.Instant.now()));
    }

    /** A finished, DKIM-signed message: written exactly as signed (any change would break the signature). */
    static final class SignedMessage extends MimeMessage {

        private final byte[] raw;

        SignedMessage(Session session, byte[] raw) throws MessagingException {
            super(session, new java.io.ByteArrayInputStream(raw));
            this.raw = raw.clone();
        }

        @Override
        public void writeTo(java.io.OutputStream os, String[] ignoreList) throws java.io.IOException {
            os.write(raw);
        }

        @Override
        public void writeTo(java.io.OutputStream os) throws java.io.IOException {
            os.write(raw);
        }

        @Override
        protected void updateHeaders() {
            // signed: nothing may change
        }
    }

    private static MailFailure failure(MessagingException e, SmtpSettings s) {
        LOG.info("SMTP {}:{} failed: {}", s.host(), s.port(), e.toString());
        return new MailFailure(explain(e, s), e);
    }

    /** What went wrong, and what to change. */
    static String explain(MessagingException e, SmtpSettings s) {
        if (e instanceof AuthenticationFailedException) {
            return "The server refused the user name or password.";
        }
        if (e instanceof AddressException ae) {
            return "Not a valid address: " + ae.getRef();
        }
        if (e instanceof SendFailedException sf
                && sf.getInvalidAddresses() != null
                && sf.getInvalidAddresses().length > 0) {
            return "The server refused the address " + sf.getInvalidAddresses()[0] + ": " + reply(rootCause(e));
        }
        Throwable cause = rootCause(e);
        String where = s.host() + " on port " + s.port();
        if (cause instanceof UnknownHostException) {
            return "MailPilot could not find the server " + s.host() + ". Check the host name.";
        }
        if (cause instanceof ConnectException || cause instanceof NoRouteToHostException) {
            return "Could not connect to " + where + ". Check the host and port, and that a firewall allows it.";
        }
        if (cause instanceof SocketTimeoutException) {
            return "No answer from " + where + " in time. Check the port (usually 587, 465 or 25) and the"
                    + " security setting, and that a firewall allows it.";
        }
        if (cause instanceof SSLException) {
            return "The secure connection to " + where + " failed. Port 465 usually needs SSL/TLS and port 587"
                    + " STARTTLS.";
        }
        String msg = String.valueOf(e.getMessage());
        if (msg.contains("STARTTLS")) {
            return where + " does not offer STARTTLS. Choose SSL/TLS (usually port 465) or None.";
        }
        if (msg.toLowerCase(java.util.Locale.ROOT).contains("auth") && s.username() == null) {
            return "The server wants a user name and password.";
        }
        return "The server said: " + reply(e);
    }

    private static String reply(Throwable e) {
        String m = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getMessage().trim();
        return m.length() > 300 ? m.substring(0, 300) : m;
    }

    private static Throwable rootCause(Throwable t) {
        Throwable c = t;
        for (int i = 0; i < 10 && c.getCause() != null && c.getCause() != c; i++) {
            c = c.getCause();
        }
        return c;
    }
}
