package com.mailpilot.common.audit.testapp;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import com.mailpilot.common.audit.Sensitive;
import com.mailpilot.common.audit.SoftDeletable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.SQLRestriction;

@Entity
@Table(name = "contact")
@SoftDeletable
@SQLRestriction("deleted_at is null")
public class Contact extends AuditedEntity {

    @Column(nullable = false)
    private String name;

    private String email;

    @Sensitive
    private String phone;

    @Sensitive
    @Column(precision = 14, scale = 2)
    private BigDecimal lifetimeValue;

    @NotAudited
    private Instant lastOpenedAt;

    protected Contact() {}

    public Contact(String name, String email, String phone, BigDecimal lifetimeValue) {
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.lifetimeValue = lifetimeValue;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public void setLastOpenedAt(Instant lastOpenedAt) {
        this.lastOpenedAt = lastOpenedAt;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
