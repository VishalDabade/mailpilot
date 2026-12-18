package com.mailpilot.delivery.sender.domain;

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
 * A sending domain (D-01). MailPilot asks for DNS records proving it is yours (an ownership TXT record) and
 * publishing its DKIM key; SPF and DMARC are checked and advised. Check results are written by the checker
 * with its own update (never changing the version) and are read-only here.
 */
@Entity
@Table(name = "sending_domain")
public class SendingDomain extends AuditedEntity {

    /** The DKIM key pair: the public key as base64 (for the DNS record) and the encrypted private key. */
    public record DkimKey(String selector, String publicKey, String privateKeyEncrypted) {}

    @Column(nullable = false, length = 253, updatable = false)
    private String name;

    @NotAudited
    @Column(name = "verify_token", nullable = false, length = 64, updatable = false)
    private String verifyToken;

    @NotAudited
    @Column(name = "dkim_selector", nullable = false, length = 63, updatable = false)
    private String dkimSelector;

    @NotAudited
    @Column(name = "dkim_public_key", nullable = false, columnDefinition = "text", updatable = false)
    private String dkimPublicKey;

    @Sensitive
    @NotAudited
    @Column(name = "dkim_private_key_enc", nullable = false, columnDefinition = "text", updatable = false)
    private String dkimPrivateKeyEnc;

    @NotAudited
    @Column(name = "added_by_name", nullable = false, length = 200, updatable = false)
    private String addedByName;

    @NotAudited
    @Column(name = "added_by_email", length = 320, updatable = false)
    private String addedByEmail;

    // ---- the last check (read-only: written by EmailDomainRepository.recordCheck)

    @NotAudited
    @Enumerated(EnumType.STRING)
    @Column(insertable = false, updatable = false, length = 20)
    private DomainStatus status;

    @NotAudited
    @Column(name = "ownership_ok", insertable = false, updatable = false)
    private Boolean ownershipOk;

    @NotAudited
    @Column(name = "dkim_ok", insertable = false, updatable = false)
    private Boolean dkimOk;

    @NotAudited
    @Column(name = "spf_ok", insertable = false, updatable = false)
    private Boolean spfOk;

    @NotAudited
    @Column(name = "dmarc_ok", insertable = false, updatable = false)
    private Boolean dmarcOk;

    @NotAudited
    @Column(name = "spf_found", insertable = false, updatable = false, length = 1000)
    private String spfFound;

    @NotAudited
    @Column(name = "dmarc_found", insertable = false, updatable = false, length = 1000)
    private String dmarcFound;

    @NotAudited
    /** The email provider its emails go through; null: the default provider. */
    @Column(name = "provider_id")
    private java.util.UUID providerId;

    /** Its own tracking host (T-02), a CNAME to MailPilot's tracking address; null: none. */
    @Column(name = "tracking_host", length = 253)
    private String trackingHost;

    /** The CNAME was found by the last check (kept by the check); null: not checked. */
    @Column(name = "tracking_ok", insertable = false, updatable = false)
    private Boolean trackingOk;

    /** Provider DKIM selector names the last check found, comma-separated (kept by the check). */
    @Column(name = "provider_dkim_found", insertable = false, updatable = false, length = 500)
    private String providerDkimFound;

    /** A provider DKIM selector typed by a person (kept by its own update). */
    @Column(name = "dkim_custom_selector", insertable = false, updatable = false, length = 63)
    private String dkimCustomSelector;

    @Column(name = "check_problem", insertable = false, updatable = false, length = 500)
    private String checkProblem;

    @NotAudited
    @Column(name = "last_checked_at", insertable = false, updatable = false)
    private Instant lastCheckedAt;

    @NotAudited
    @Column(name = "verified_at", insertable = false, updatable = false)
    private Instant verifiedAt;

    protected SendingDomain() {}

    public static SendingDomain create(String name, String verifyToken, String addedByName, String addedByEmail) {
        SendingDomain d = new SendingDomain();
        d.name = name;
        d.verifyToken = verifyToken;
        d.addedByName = addedByName;
        d.addedByEmail = addedByEmail;
        return d;
    }

    /** Set once, before saving (the private key is encrypted with this domain's id as context). */
    public void useDkim(DkimKey key) {
        dkimSelector = key.selector();
        dkimPublicKey = key.publicKey();
        dkimPrivateKeyEnc = key.privateKeyEncrypted();
    }

    public String getName() {
        return name;
    }

    public String getVerifyToken() {
        return verifyToken;
    }

    public String getDkimSelector() {
        return dkimSelector;
    }

    public String getDkimPublicKey() {
        return dkimPublicKey;
    }

    public String getDkimPrivateKeyEnc() {
        return dkimPrivateKeyEnc;
    }

    public String getAddedByName() {
        return addedByName;
    }

    public String getAddedByEmail() {
        return addedByEmail;
    }

    /** PENDING until the first check has written one. */
    public DomainStatus getStatus() {
        return status == null ? DomainStatus.PENDING : status;
    }

    public Boolean getOwnershipOk() {
        return ownershipOk;
    }

    public Boolean getDkimOk() {
        return dkimOk;
    }

    public Boolean getSpfOk() {
        return spfOk;
    }

    public Boolean getDmarcOk() {
        return dmarcOk;
    }

    public java.util.UUID getProviderId() {
        return providerId;
    }

    public String getTrackingHost() {
        return trackingHost;
    }

    public Boolean getTrackingOk() {
        return trackingOk;
    }

    /** Null: tracking links use MailPilot's own address. */
    public void trackWith(String host) {
        trackingHost = host;
    }

    /** Null: the default provider. */
    public void sendThrough(java.util.UUID providerId) {
        this.providerId = providerId;
    }

    public String getProviderDkimFound() {
        return providerDkimFound;
    }

    public String getDkimCustomSelector() {
        return dkimCustomSelector;
    }

    public String getSpfFound() {
        return spfFound;
    }

    public String getDmarcFound() {
        return dmarcFound;
    }

    public String getCheckProblem() {
        return checkProblem;
    }

    public Instant getLastCheckedAt() {
        return lastCheckedAt;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }
}
