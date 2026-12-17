package com.mailpilot.delivery.provider.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * An email provider (D-02): the SMTP server campaigns are sent through. Amazon SES is used through its SMTP
 * interface. The password is kept encrypted and never leaves the service. The last connection test is
 * written with its own update, so testing never changes the version an edit form holds.
 */
@Entity
@Table(name = "email_provider")
public class EmailProvider extends AuditedEntity {

    /** Where and how to connect. */
    public record Connection(String host, int port, SmtpSecurity security, String region, String username) {}

    /** Sending limits the sending engine keeps to; null: no limit. */
    public record Limits(Integer perSecond, Integer perHour, Integer perDay) {}

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12, updatable = false)
    private ProviderKind kind;

    @Column(nullable = false, length = 255)
    private String host;

    @Column(nullable = false)
    private int port;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SmtpSecurity security;

    @Column(length = 30)
    private String region;

    @Column(length = 320)
    private String username;

    @Sensitive
    @Column(name = "password_enc", columnDefinition = "text")
    private String passwordEnc;

    @Column(name = "per_second")
    private Integer perSecond;

    @Column(name = "per_hour")
    private Integer perHour;

    @Column(name = "per_day")
    private Integer perDay;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @NotAudited
    @Column(name = "last_test_at", updatable = false, insertable = false)
    private Instant lastTestAt;

    @NotAudited
    @Column(name = "last_test_ok", updatable = false, insertable = false)
    private Boolean lastTestOk;

    @NotAudited
    @Column(name = "last_test_message", updatable = false, insertable = false, length = 500)
    private String lastTestMessage;

    protected EmailProvider() {}

    public static EmailProvider create(String name, ProviderKind kind, Connection c, Limits limits) {
        EmailProvider p = new EmailProvider();
        p.kind = kind;
        p.change(name, c, limits);
        return p;
    }

    public void change(String newName, Connection c, Limits limits) {
        name = newName;
        host = c.host();
        port = c.port();
        security = c.security();
        region = c.region();
        username = c.username();
        perSecond = limits.perSecond();
        perHour = limits.perHour();
        perDay = limits.perDay();
    }

    /** The encrypted password (the service encrypts with the provider's id as context), or null for none. */
    public void storePassword(String encrypted) {
        passwordEnc = encrypted;
    }

    public void enable(boolean on) {
        enabled = on;
    }

    public void makeDefault(boolean on) {
        isDefault = on;
    }

    public Connection connection() {
        return new Connection(host, port, security, region, username);
    }

    public Limits limits() {
        return new Limits(perSecond, perHour, perDay);
    }

    public String getName() {
        return name;
    }

    public ProviderKind getKind() {
        return kind;
    }

    public String getPasswordEnc() {
        return passwordEnc;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isDefault() {
        return isDefault;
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
