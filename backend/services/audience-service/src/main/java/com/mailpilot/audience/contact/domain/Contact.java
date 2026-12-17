package com.mailpilot.audience.contact.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

/** One recipient, unique by email (case ignored). Deleted contacts are kept for a while, then removed. */
@Entity
@Table(name = "contact")
@SoftDeletable
@SQLRestriction("deleted_at is null")
public class Contact extends AuditedEntity {

    /** The standard attributes a person edits. */
    public record Details(
            String email,
            String firstName,
            String lastName,
            String phone,
            String company,
            String jobTitle,
            String country,
            String state,
            String city,
            LocalDate dateOfBirth) {}

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "first_name", length = 100)
    private String firstName;

    @Column(name = "last_name", length = 100)
    private String lastName;

    @Column(length = 40)
    private String phone;

    @Column(length = 200)
    private String company;

    @Column(name = "job_title", length = 100)
    private String jobTitle;

    @Column(length = 2)
    private String country;

    @Column(length = 100)
    private String state;

    @Column(length = 100)
    private String city;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ContactStatus status;

    @NotAudited
    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ContactSource source;

    @Column(name = "consent_at")
    private Instant consentAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> custom = new LinkedHashMap<>();

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @NotAudited
    @Column(name = "search_text", insertable = false, updatable = false)
    private String searchText;

    protected Contact() {}

    public static Contact create(
            Details details, ContactStatus status, ContactSource source, Instant consentAt, String ownerName) {
        Contact c = new Contact();
        c.apply(details);
        c.status = status;
        c.source = source;
        c.consentAt = consentAt;
        c.ownerName = ownerName;
        c.statusChangedAt = consentAt == null ? Instant.now() : consentAt;
        return c;
    }

    /** @return the names of the attributes that changed */
    public List<String> update(Details details) {
        List<String> changed = new ArrayList<>();
        note(changed, "email", email, details.email());
        note(changed, "firstName", firstName, details.firstName());
        note(changed, "lastName", lastName, details.lastName());
        note(changed, "phone", phone, details.phone());
        note(changed, "company", company, details.company());
        note(changed, "jobTitle", jobTitle, details.jobTitle());
        note(changed, "country", country, details.country());
        note(changed, "state", state, details.state());
        note(changed, "city", city, details.city());
        note(changed, "dateOfBirth", dateOfBirth, details.dateOfBirth());
        apply(details);
        return changed;
    }

    /** @return the keys of the custom values that changed */
    public List<String> replaceCustom(Map<String, Object> values) {
        List<String> changed = new ArrayList<>();
        java.util.Set<String> keys = new java.util.LinkedHashSet<>(custom.keySet());
        keys.addAll(values.keySet());
        for (String key : keys) {
            if (!Objects.equals(custom.get(key), values.get(key))) {
                changed.add(key);
            }
        }
        if (!changed.isEmpty()) {
            custom = new LinkedHashMap<>(values);
        }
        return changed;
    }

    /** Called for every status change; who and why is kept in {@link StatusChange}. */
    public void changeStatus(ContactStatus to, Instant now, Instant consent) {
        status = to;
        statusChangedAt = now;
        if (consent != null) {
            consentAt = consent;
        }
    }

    private void apply(Details d) {
        email = d.email();
        firstName = d.firstName();
        lastName = d.lastName();
        phone = d.phone();
        company = d.company();
        jobTitle = d.jobTitle();
        country = d.country();
        state = d.state();
        city = d.city();
        dateOfBirth = d.dateOfBirth();
    }

    private static void note(List<String> changed, String name, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changed.add(name);
        }
    }

    public Details details() {
        return new Details(email, firstName, lastName, phone, company, jobTitle, country, state, city, dateOfBirth);
    }

    public String getEmail() {
        return email;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getPhone() {
        return phone;
    }

    public String getCompany() {
        return company;
    }

    public String getJobTitle() {
        return jobTitle;
    }

    public String getState() {
        return state;
    }

    public String getCountry() {
        return country;
    }

    public String getCity() {
        return city;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public ContactStatus getStatus() {
        return status;
    }

    public Instant getStatusChangedAt() {
        return statusChangedAt;
    }

    public ContactSource getSource() {
        return source;
    }

    public Instant getConsentAt() {
        return consentAt;
    }

    public Map<String, Object> getCustom() {
        return Map.copyOf(custom);
    }

    public String getOwnerName() {
        return ownerName;
    }
}
