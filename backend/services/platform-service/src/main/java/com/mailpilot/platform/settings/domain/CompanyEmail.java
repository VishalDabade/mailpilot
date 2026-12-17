package com.mailpilot.platform.settings.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * The company's own email settings (Company Settings): the From address and SMTP server for its emails to
 * its people (invitations, password resets, notifications). One row. Off: MailPilot's mail server is used.
 */
@Entity
@Table(name = "company_email")
public class CompanyEmail extends AuditedEntity {

    public static final UUID THE_ONE = new UUID(0L, 1L);

    /** What can be set. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Values(
            boolean enabled,
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            Integer port,
            String security,
            String username) {}

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "from_email", length = 320)
    private String fromEmail;

    @Column(name = "from_name", length = 100)
    private String fromName;

    @Column(name = "reply_to", length = 320)
    private String replyTo;

    @Column(length = 255)
    private String host;

    @Column
    private Integer port;

    @Column(length = 10)
    private String security;

    @Column(length = 320)
    private String username;

    @Sensitive
    @NotAudited
    @Column(name = "password_enc", columnDefinition = "text")
    private String passwordEnc;

    @NotAudited
    @Column(name = "last_test_at", insertable = false, updatable = false)
    private Instant lastTestAt;

    @NotAudited
    @Column(name = "last_test_ok", insertable = false, updatable = false)
    private Boolean lastTestOk;

    @NotAudited
    @Column(name = "last_test_message", insertable = false, updatable = false, length = 500)
    private String lastTestMessage;

    protected CompanyEmail() {}

    public static CompanyEmail empty() {
        CompanyEmail e = new CompanyEmail();
        e.useKnownId(THE_ONE);
        return e;
    }

    public void change(Values v) {
        enabled = v.enabled();
        fromEmail = v.fromEmail();
        fromName = v.fromName();
        replyTo = v.replyTo();
        host = v.host();
        port = v.port();
        security = v.security();
        username = v.username();
    }

    public void storePassword(String encrypted) {
        passwordEnc = encrypted;
    }

    public Values values() {
        return new Values(enabled, fromEmail, fromName, replyTo, host, port, security, username);
    }

    public String getPasswordEnc() {
        return passwordEnc;
    }

    public Instant getLastTestAt() {
        return lastTestAt;
    }

    public Boolean getLastTestOk() {
        return lastTestOk;
    }

    public String getLastTestMessage() {
        return lastTestMessage;
    }
}
