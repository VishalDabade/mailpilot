package com.mailpilot.common.tenant.guard;

import java.util.Set;

/**
 * Hand-written SQL touched a tenant-owned table without a {@code tenant_id} predicate. Always a
 * programming error: the statement is not run (plan 11.3).
 */
public class TenantGuardViolationException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final transient Set<String> tables;

    public TenantGuardViolationException(Set<String> tables, String sql) {
        super("SQL on tenant-owned table(s) " + tables + " has no tenant_id predicate; it was not run. "
                + "Add 'tenant_id = ?' or use SqlTenantGuard.platformScope(reason) for audited platform jobs. SQL: "
                + sql);
        this.tables = Set.copyOf(tables);
    }

    public Set<String> tables() {
        return tables;
    }
}
