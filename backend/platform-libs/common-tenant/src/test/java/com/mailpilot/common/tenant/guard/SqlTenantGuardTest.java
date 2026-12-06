package com.mailpilot.common.tenant.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SqlTenantGuardTest {

    private static final Set<String> TENANT = Set.of("contact", "greeting");

    private static void allowed(String sql) {
        assertThatCode(() -> SqlTenantGuard.check(sql, TENANT, false)).as(sql).doesNotThrowAnyException();
    }

    private static void rejected(String sql) {
        assertThatThrownBy(() -> SqlTenantGuard.check(sql, TENANT, false))
                .as(sql)
                .isInstanceOf(TenantGuardViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "select * from contact where tenant_id = ? and email = ?",
                "SELECT c.id FROM `contact` c WHERE c.`tenant_id` = ?",
                "select count(*) from mp_audience.contact c join list l on l.id = c.list_id where c.tenant_id = ?",
                "update contact set status = ? where tenant_id = ? and id = ?",
                "delete from contact where id in (?, ?) and tenant_id = ?",
                "insert into contact (id, tenant_id, email) values (?, ?, ?)",
                "insert into contact (id, tenant_id, email) values (?, ?, ?) on duplicate key update email = values(email)",
                "select * from outbox_event where published_at is null for update skip locked",
                "select 1",
                "create table contact (id binary(16), tenant_id binary(16))",
            })
    void allowsFilteredOrUnguardedSql(String sql) {
        allowed(sql);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "select * from contact",
                "select tenant_id, email from contact",
                "SELECT * FROM Contact WHERE email = 'x'",
                "select * from list l, contact c where l.id = c.list_id",
                "update contact set status = ? where id = ?",
                "update low_priority contact set status = 1",
                "delete from greeting where id=? and version=?",
                "insert into contact (id, email) values (?, ?)",
                "select * from contact where email = 'tenant_id'",
                "select * from contact -- where tenant_id = ?",
                "select * from contact /* where tenant_id = ? */",
                "select * from (select 1) x join contact c on c.id = x.id where c.email = ?",
            })
    void rejectsSqlWithoutTenantPredicate(String sql) {
        rejected(sql);
    }

    @Test
    void hibernateEntityDmlByIdIsAllowedOnlyForHibernate() {
        String update = "update greeting set message=?,updated_at=?,updated_by=?,version=? where id=? and version=?";
        String delete = "delete from greeting where id=? and version=?";
        assertThatCode(() -> SqlTenantGuard.check(update, TENANT, true)).doesNotThrowAnyException();
        assertThatCode(() -> SqlTenantGuard.check(delete, TENANT, true)).doesNotThrowAnyException();
        assertThatThrownBy(() -> SqlTenantGuard.check(update, TENANT, false))
                .isInstanceOf(TenantGuardViolationException.class);
        assertThatThrownBy(() -> SqlTenantGuard.check("update greeting set message=? where message=?", TENANT, true))
                .isInstanceOf(TenantGuardViolationException.class);
    }

    @Test
    void platformScopeTurnsTheGuardOffOnlyInsideTheScope() {
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("usage rollup")) {
            allowed("select tenant_id, count(*) from contact group by tenant_id");
        }
        rejected("select tenant_id, count(*) from contact group by tenant_id");
        assertThatThrownBy(() -> SqlTenantGuard.platformScope(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reportsTheTouchedTenantTables() {
        assertThat(SqlTenantGuard.analyse("select * from a join contact c on c.x = a.x")
                        .tables())
                .containsExactly("a", "contact");
        assertThatThrownBy(() -> SqlTenantGuard.check("select * from greeting", TENANT, false))
                .isInstanceOfSatisfying(TenantGuardViolationException.class, e -> assertThat(e.tables())
                        .containsExactly("greeting"));
    }

    @Test
    void registryNormalisesNames() {
        TenantTableRegistry registry = new TenantTableRegistry();
        registry.addAll(java.util.List.of("`Contact`", "mp_audience.list_member"));
        assertThat(registry.tables()).containsExactlyInAnyOrder("contact", "list_member");
    }
}
