package com.mailpilot.delivery.provider.application;

import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import java.util.List;
import java.util.Map;

/** Talks to SMTP servers. The infrastructure turns every failure into a {@link MailFailure} people can act on. */
public interface MailGateway {

    record SmtpSettings(String host, int port, SmtpSecurity security, String username, String password) {}

    /**
     * A sending domain's DKIM key: MailPilot signs emails from the domain with it ({@code d=domain;
     * s=selector}), so DKIM passes for the From's domain whatever the provider.
     */
    record DkimKey(String domain, String selector, java.security.PrivateKey key) {}

    /**
     * One email; {@code text} is the plain-text part for mail programs that show no HTML. {@code headers}:
     * extra ones, such as List-Unsubscribe; a Message-ID given here is kept.
     * {@code dkim}: the key MailPilot signs it with, or null. {@code cc}: shown to everyone; {@code bcc}: sent
     * to, never shown (only in the SMTP envelope).
     */
    record Outgoing(
            String fromEmail,
            String fromName,
            String replyTo,
            List<String> to,
            String subject,
            String html,
            String text,
            Map<String, String> headers,
            DkimKey dkim,
            List<String> cc,
            List<String> bcc) {

        public Outgoing {
            headers = headers == null ? Map.of() : Map.copyOf(headers);
            cc = cc == null ? List.of() : List.copyOf(cc);
            bcc = bcc == null ? List.of() : List.copyOf(bcc);
        }

        /** Without copies. */
        // Checkstyle ParameterNumber: one parameter per field of this value; a builder would only add ceremony.
        @SuppressWarnings("checkstyle:ParameterNumber")
        public Outgoing(
                String fromEmail,
                String fromName,
                String replyTo,
                List<String> to,
                String subject,
                String html,
                String text,
                Map<String, String> headers,
                DkimKey dkim) {
            this(fromEmail, fromName, replyTo, to, subject, html, text, headers, dkim, null, null);
        }

        /** Not signed by MailPilot. */
        // Checkstyle ParameterNumber: one parameter per field of this value; a builder would only add ceremony.
        @SuppressWarnings("checkstyle:ParameterNumber")
        public Outgoing(
                String fromEmail,
                String fromName,
                String replyTo,
                List<String> to,
                String subject,
                String html,
                String text,
                Map<String, String> headers) {
            this(fromEmail, fromName, replyTo, to, subject, html, text, headers, null);
        }

        /** The same email, signed with this key (null: not signed). */
        public Outgoing signedWith(DkimKey key) {
            return new Outgoing(fromEmail, fromName, replyTo, to, subject, html, text, headers, key, cc, bcc);
        }

        /** The same email, with these copies. */
        public Outgoing withCopies(List<String> cc, List<String> bcc) {
            return new Outgoing(fromEmail, fromName, replyTo, to, subject, html, text, headers, dkim, cc, bcc);
        }
    }

    /** What happened to one email of {@link #sendEach}. */
    enum Outcome {
        /** The server accepted it. */
        SENT,
        /** Refused for now (4xx, or the connection broke): try again later. */
        TEMPORARY,
        /** The server refused the address for good (5xx at the recipient). */
        BOUNCED,
        /** Refused for good for another reason (5xx). */
        PERMANENT
    }

    record Result(Outcome outcome, String reply) {}

    /** Connects and signs in, then hangs up. */
    void check(SmtpSettings settings);

    void send(SmtpSettings settings, Outgoing email);

    /**
     * Sends several emails over one connection, one result per email in the same order. A failure to connect
     * or sign in throws {@link MailFailure} ({@link MailFailure#signIn} tells a refused password apart).
     */
    List<Result> sendEach(SmtpSettings settings, List<Outgoing> emails);

    /** Why connecting or sending failed, in words for the person who set the provider up. */
    class MailFailure extends RuntimeException {

        private final boolean signIn;

        public MailFailure(String message, Throwable cause) {
            this(message, cause, false);
        }

        public MailFailure(String message, Throwable cause, boolean signIn) {
            super(message, cause);
            this.signIn = signIn;
        }

        /** The server refused the user name or password: retrying will not help until it is fixed. */
        public boolean signIn() {
            return signIn;
        }
    }
}
