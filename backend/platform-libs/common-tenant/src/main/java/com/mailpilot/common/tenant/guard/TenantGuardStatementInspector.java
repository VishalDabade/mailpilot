package com.mailpilot.common.tenant.guard;

import org.hibernate.resource.jdbc.spi.StatementInspector;

/** Checks every statement Hibernate prepares, including native queries ({@code @Query(nativeQuery = true)}). */
public class TenantGuardStatementInspector implements StatementInspector {

    private static final long serialVersionUID = 1L;

    private final transient TenantTableRegistry registry;

    public TenantGuardStatementInspector(TenantTableRegistry registry) {
        this.registry = registry;
    }

    @Override
    public String inspect(String sql) {
        SqlTenantGuard.check(sql, registry.tables(), true);
        CheckedSql.mark(sql);
        return sql;
    }
}
