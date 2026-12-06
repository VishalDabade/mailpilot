package com.mailpilot.common.tenant.guard;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Wraps the service's DataSource so that hand-written SQL ({@code JdbcClient}, {@code JdbcTemplate},
 * plain JDBC) is checked by {@link SqlTenantGuard} before it runs. Statements Hibernate prepares were
 * already checked by {@link TenantGuardStatementInspector} and are passed through.
 */
public class TenantGuardDataSource extends DelegatingDataSource {

    private static final Set<String> STATEMENT_SQL_METHODS =
            Set.of("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "addBatch");

    private final TenantTableRegistry registry;

    public TenantGuardDataSource(DataSource target, TenantTableRegistry registry) {
        super(target);
        this.registry = registry;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return guard(obtainTargetDataSource().getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return guard(obtainTargetDataSource().getConnection(username, password));
    }

    private void checkJdbc(String sql) {
        if (!CheckedSql.consume(sql)) {
            SqlTenantGuard.check(sql, registry.tables(), false);
        }
    }

    private Connection guard(Connection target) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, new Handler(target, true));
    }

    private final class Handler implements InvocationHandler {

        private final Object target;
        private final boolean connection;

        Handler(Object target, boolean connection) {
            this.target = target;
            this.connection = connection;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if (name.equals("equals") && args != null && args.length == 1) {
                return proxy == args[0];
            }
            if (name.equals("hashCode") && (args == null || args.length == 0)) {
                return System.identityHashCode(proxy);
            }
            boolean sqlArg = args != null && args.length > 0 && args[0] instanceof String;
            if (sqlArg
                    && (connection
                            ? name.equals("prepareStatement") || name.equals("prepareCall")
                            : STATEMENT_SQL_METHODS.contains(name))) {
                checkJdbc((String) args[0]);
            }
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (connection && name.equals("createStatement") && result instanceof Statement statement) {
                return Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        new Handler(statement, false));
            }
            return result;
        }
    }
}
