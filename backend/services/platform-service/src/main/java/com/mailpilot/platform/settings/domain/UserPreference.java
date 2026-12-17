package com.mailpilot.platform.settings.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A person's own display choices; a null value means "the company default". */
@Entity
@Table(name = "user_preference")
public class UserPreference {

    @Id
    @Column(name = "user_id", columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "time_zone", length = 64)
    private String timeZone;

    @Column(length = 10)
    private String language;

    @Column(name = "date_format", length = 12)
    private String dateFormat;

    @Column(name = "time_format", length = 3)
    private String timeFormat;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected UserPreference() {}

    public UserPreference(UUID userId) {
        this.userId = userId;
    }

    public void choose(CompanySettings.Display own, Instant now) {
        timeZone = own.timeZone();
        language = own.language();
        dateFormat = own.dateFormat();
        timeFormat = own.timeFormat();
        updatedAt = now;
    }

    /** The person's choices; null parts follow the company. */
    public CompanySettings.Display getOwn() {
        return new CompanySettings.Display(timeZone, language, dateFormat, timeFormat);
    }

    /** What applies: each choice, or the company default where there is none. */
    public CompanySettings.Display over(CompanySettings.Display company) {
        return new CompanySettings.Display(
                timeZone != null ? timeZone : company.timeZone(),
                language != null ? language : company.language(),
                dateFormat != null ? dateFormat : company.dateFormat(),
                timeFormat != null ? timeFormat : company.timeFormat());
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
