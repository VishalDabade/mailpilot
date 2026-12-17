package com.mailpilot.common.audit.testapp;

import com.mailpilot.common.audit.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A hard-deletable entity, like a tag or a lookup value. */
@Entity
@Table(name = "catalog_item")
public class CatalogItem extends AuditedEntity {

    @Column(nullable = false)
    private String code;

    protected CatalogItem() {}

    public CatalogItem(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
