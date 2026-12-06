package com.mailpilot.hello.greeting.domain;

import com.mailpilot.common.tenant.TenantAuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Tenant-owned sample entity. */
@Entity
@Table(name = "greeting")
public class Greeting extends TenantAuditedEntity {

    @Column(name = "message", nullable = false, length = 200)
    private String message;

    protected Greeting() {}

    public Greeting(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

    public void changeMessage(String message) {
        this.message = message;
    }
}
