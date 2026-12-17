package com.mailpilot.platform.settings.domain;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** The organization's profile and display defaults. There is exactly one. */
@Entity
@Table(name = "company_settings")
public class CompanySettings extends AuditedEntity {

    /** The id of the one row. */
    public static final UUID ID = UUID.fromString("00000000-0000-7000-8000-00000000c0de");

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 300)
    private String website;

    @Column(length = 40)
    private String industry;

    @Column(name = "address_line1", length = 200)
    private String addressLine1;

    @Column(name = "address_line2", length = 200)
    private String addressLine2;

    @Column(length = 100)
    private String city;

    @Column(length = 100)
    private String region;

    @Column(name = "postal_code", length = 20)
    private String postalCode;

    @Column(length = 2)
    private String country;

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    @Column(nullable = false, length = 10)
    private String language;

    @Column(name = "date_format", nullable = false, length = 12)
    private String dateFormat;

    @Column(name = "time_format", nullable = false, length = 3)
    private String timeFormat;

    @Column(name = "logo_key", length = 300)
    private String logoKey;

    @Column(name = "logo_content_type", length = 20)
    private String logoContentType;

    protected CompanySettings() {}

    /** The settings before anyone filled them in. */
    public static CompanySettings initial(String name, Display display) {
        CompanySettings s = new CompanySettings();
        s.useKnownId(ID);
        s.name = name;
        s.applyDisplay(display);
        return s;
    }

    /** Postal address; every part optional. */
    public record Address(String line1, String line2, String city, String region, String postalCode, String country) {}

    /** How dates, times and numbers look. */
    public record Display(String timeZone, String language, String dateFormat, String timeFormat) {}

    public void update(String newName, String newWebsite, String newIndustry, Address address, Display display) {
        name = newName;
        website = newWebsite;
        industry = newIndustry;
        addressLine1 = address.line1();
        addressLine2 = address.line2();
        city = address.city();
        region = address.region();
        postalCode = address.postalCode();
        country = address.country();
        applyDisplay(display);
    }

    private void applyDisplay(Display display) {
        timeZone = display.timeZone();
        language = display.language();
        dateFormat = display.dateFormat();
        timeFormat = display.timeFormat();
    }

    /** @return the key of the logo it replaces, to be deleted after commit; null if there was none */
    public String replaceLogo(String key, String contentType) {
        String old = logoKey;
        logoKey = key;
        logoContentType = contentType;
        return old;
    }

    public Address getAddress() {
        return new Address(addressLine1, addressLine2, city, region, postalCode, country);
    }

    public Display getDisplay() {
        return new Display(timeZone, language, dateFormat, timeFormat);
    }

    public String getName() {
        return name;
    }

    public String getWebsite() {
        return website;
    }

    public String getIndustry() {
        return industry;
    }

    public String getLogoKey() {
        return logoKey;
    }

    public String getLogoContentType() {
        return logoContentType;
    }
}
