package com.mailpilot.delivery.sender.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** The sending rules of the organization: one row, made on first use. Changes are audited. */
@Entity
@Table(name = "delivery_setting")
public class DeliverySetting extends AuditedEntity {

    /** The id of the one row. */
    public static final UUID THE_ONE = new UUID(0L, 1L);

    /** Only senders on verified domains can be added and can send. */
    @Column(name = "require_verified_domain", nullable = false)
    private boolean requireVerifiedDomain;

    /** Open tracking for the whole company (T-02); campaigns can switch it off for themselves. */
    @Column(name = "track_opens", nullable = false)
    private boolean trackOpens = true;

    /** Click tracking for the whole company (T-02). */
    @Column(name = "track_clicks", nullable = false)
    private boolean trackClicks = true;

    protected DeliverySetting() {}

    public static DeliverySetting defaults() {
        DeliverySetting s = new DeliverySetting();
        s.useKnownId(THE_ONE);
        return s;
    }

    public boolean isRequireVerifiedDomain() {
        return requireVerifiedDomain;
    }

    public void requireVerifiedDomain(boolean on) {
        requireVerifiedDomain = on;
    }

    public boolean isTrackOpens() {
        return trackOpens;
    }

    public boolean isTrackClicks() {
        return trackClicks;
    }

    public void tracking(boolean opens, boolean clicks) {
        trackOpens = opens;
        trackClicks = clicks;
    }
}
