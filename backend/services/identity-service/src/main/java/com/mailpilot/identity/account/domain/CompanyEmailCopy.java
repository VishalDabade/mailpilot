package com.mailpilot.identity.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** The company's email settings as platform-service last sent them; one row, newest version wins. */
@Entity
@Table(name = "company_email_copy")
public class CompanyEmailCopy {

    public static final UUID THE_ONE = new UUID(0L, 1L);

    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Values(
            boolean enabled,
            String fromEmail,
            String fromName,
            String replyTo,
            String host,
            Integer port,
            String security,
            String username,
            String passwordEnc) {}

    @Id
    private UUID id = THE_ONE;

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

    @Column(name = "password_enc", columnDefinition = "text")
    private String passwordEnc;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion = -1;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public CompanyEmailCopy() {}

    /** Takes a newer version; an older one (arriving late) is ignored. Returns whether it changed. */
    public boolean take(Values v, long version, Instant now) {
        if (version <= sourceVersion) {
            return false;
        }
        enabled = v.enabled();
        fromEmail = v.fromEmail();
        fromName = v.fromName();
        replyTo = v.replyTo();
        host = v.host();
        port = v.port();
        security = v.security();
        username = v.username();
        passwordEnc = v.passwordEnc();
        sourceVersion = version;
        updatedAt = now;
        return true;
    }

    public Values values() {
        return new Values(enabled, fromEmail, fromName, replyTo, host, port, security, username, passwordEnc);
    }
}
