package com.mailpilot.delivery.bounce.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import com.mailpilot.common.audit.SoftDeletable;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.SQLRestriction;

/**
 * A mailbox that receives bounce reports and spam complaints (T-01), read over IMAP or Microsoft Graph, read-only. The password
 * is kept encrypted and never leaves the service. Where reading got to and the last read are written with
 * their own updates, so reading never changes the version an edit form holds.
 */
@Entity
@SoftDeletable
@SQLRestriction("deleted_at is null")
@Table(name = "bounce_mailbox")
public class BounceMailbox extends AuditedEntity {

    /**
     * Where and how to connect.
     *
     * @param tenant with MICROSOFT or GRAPH: the Directory (tenant) id or domain
     * @param clientId with MICROSOFT or GRAPH: the Application (client) id
     */
    public record Connection(
            String host,
            int port,
            SmtpSecurity security,
            String username,
            String folder,
            MailboxAuth auth,
            String tenant,
            String clientId) {}

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 255)
    private String host;

    @Column(nullable = false)
    private int port;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SmtpSecurity security;

    @Column(nullable = false, length = 320)
    private String username;

    @Sensitive
    @Column(name = "password_enc", columnDefinition = "text")
    private String passwordEnc;

    @Column(nullable = false, length = 200)
    private String folder = "INBOX";

    @Column(nullable = false)
    private boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_method", nullable = false, length = 10)
    private MailboxAuth auth = MailboxAuth.PASSWORD;

    @Column(name = "ms_tenant", length = 100)
    private String tenant;

    @Column(name = "ms_client_id", length = 100)
    private String clientId;

    @NotAudited
    @Column(name = "uid_validity", insertable = false, updatable = false)
    private Long uidValidity;

    @NotAudited
    @Column(name = "last_uid", insertable = false, updatable = false)
    private Long lastUid;

    /** With GRAPH: the link the next read starts from. */
    @NotAudited
    @Column(name = "graph_cursor", insertable = false, updatable = false, columnDefinition = "text")
    private String graphCursor;

    @NotAudited
    @Column(name = "checked_at", insertable = false, updatable = false)
    private Instant checkedAt;

    @NotAudited
    @Column(name = "check_ok", insertable = false, updatable = false)
    private Boolean checkOk;

    @NotAudited
    @Column(name = "check_message", insertable = false, updatable = false, length = 500)
    private String checkMessage;

    @NotAudited
    @Column(name = "reports_found", insertable = false, updatable = false)
    private int reportsFound;

    @NotAudited
    @Column(name = "replies_found", insertable = false, updatable = false)
    private int repliesFound;

    protected BounceMailbox() {}

    public static BounceMailbox create(String name, Connection c) {
        BounceMailbox m = new BounceMailbox();
        m.change(name, c);
        return m;
    }

    public void change(String newName, Connection c) {
        name = newName;
        host = c.host();
        port = c.port();
        security = c.security();
        username = c.username();
        folder = c.folder();
        auth = c.auth();
        tenant = c.tenant();
        clientId = c.clientId();
    }

    public void storePassword(String encrypted) {
        passwordEnc = encrypted;
    }

    public void enable(boolean on) {
        enabled = on;
    }

    public String getName() {
        return name;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public SmtpSecurity getSecurity() {
        return security;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordEnc() {
        return passwordEnc;
    }

    public String getFolder() {
        return folder;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public MailboxAuth getAuth() {
        return auth;
    }

    public String getTenant() {
        return tenant;
    }

    public String getClientId() {
        return clientId;
    }

    public Long getUidValidity() {
        return uidValidity;
    }

    public Long getLastUid() {
        return lastUid;
    }

    public String getGraphCursor() {
        return graphCursor;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }

    public Boolean getCheckOk() {
        return checkOk;
    }

    public String getCheckMessage() {
        return checkMessage;
    }

    public int getReportsFound() {
        return reportsFound;
    }

    public int getRepliesFound() {
        return repliesFound;
    }
}
