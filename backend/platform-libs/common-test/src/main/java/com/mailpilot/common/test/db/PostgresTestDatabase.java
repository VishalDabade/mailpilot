package com.mailpilot.common.test.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Real PostgreSQL for integration tests. Source, in order:
 * <ol>
 *   <li>{@code MAILPILOT_TEST_DB_URL} (+ {@code MAILPILOT_TEST_DB_USER}, {@code MAILPILOT_TEST_DB_PASSWORD}): an
 *       existing server, e.g. the local {@code .tools} PostgreSQL. The user needs CREATEDB rights;</li>
 *   <li>one shared Testcontainers PostgreSQL 17 when Docker is available (CI);</li>
 *   <li>otherwise tests annotated {@link MailPilotIntegrationTest} are skipped.</li>
 * </ol>
 * Each test suite gets its own database ({@code mailpilot.test.database}), created on demand, so suites never
 * share tables and never touch the real development database {@code mailpilot}.
 */
public final class PostgresTestDatabase {

    public static final String DEFAULT_DATABASE = "mailpilot_test";
    static final String IMAGE = "postgres:17";

    private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");
    private static final Pattern JDBC_URL = Pattern.compile("^(jdbc:postgresql://[^/?]+/)([^?]*)(\\?.*)?$");

    private static PostgreSQLContainer<?> container;

    private PostgresTestDatabase() {}

    public static boolean isAvailable() {
        return System.getenv("MAILPILOT_TEST_DB_URL") != null || isDockerAvailable();
    }

    /** Spring datasource properties for {@code database}, creating it if needed. */
    public static synchronized Map<String, String> propertiesFor(String database) {
        if (!NAME.matcher(database).matches()) {
            throw new IllegalArgumentException("Invalid test database name: " + database);
        }
        String baseUrl;
        String user;
        String password;
        String envUrl = System.getenv("MAILPILOT_TEST_DB_URL");
        if (envUrl != null) {
            baseUrl = envUrl;
            user = envOr("MAILPILOT_TEST_DB_USER", "postgres");
            password = envOr("MAILPILOT_TEST_DB_PASSWORD", "");
        } else {
            PostgreSQLContainer<?> c = container();
            baseUrl = c.getJdbcUrl();
            user = c.getUsername();
            password = c.getPassword();
        }
        createIfMissing(baseUrl, user, password, database);
        return Map.of(
                "spring.datasource.url", withDatabase(baseUrl, database),
                "spring.datasource.username", user,
                "spring.datasource.password", password);
    }

    /** {@code jdbc:postgresql://h:5432/a?x=1} + {@code b} → {@code jdbc:postgresql://h:5432/b?x=1}. */
    static String withDatabase(String jdbcUrl, String database) {
        Matcher m = JDBC_URL.matcher(jdbcUrl);
        if (!m.matches()) {
            throw new IllegalArgumentException("Expected jdbc:postgresql://host:port/db[?params], got " + jdbcUrl);
        }
        return m.group(1) + database + (m.group(3) == null ? "" : m.group(3));
    }

    /** PostgreSQL has no CREATE DATABASE IF NOT EXISTS: check pg_database first. The name is validated above. */
    private static void createIfMissing(String url, String user, String password, String database) {
        try (Connection conn = DriverManager.getConnection(url, user, password);
                PreparedStatement exists = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            exists.setString(1, database);
            try (ResultSet rs = exists.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE DATABASE \"" + database + "\" ENCODING 'UTF8' TEMPLATE template0");
            }
        } catch (SQLException e) {
            if ("42P04".equals(e.getSQLState())) {
                return; // created by a parallel test JVM in the meantime
            }
            throw new IllegalStateException("Cannot create test database " + database + " via " + url, e);
        }
    }

    private static PostgreSQLContainer<?> container() {
        if (container == null) {
            container = new PostgreSQLContainer<>(IMAGE).withDatabaseName(DEFAULT_DATABASE);
            container.start();
        }
        return container;
    }

    private static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException dockerUnreachable) {
            // no usable Docker: the tests use MAILPILOT_TEST_DB_URL or are skipped, as the caller decides
            return false;
        }
    }

    private static String envOr(String name, String dflt) {
        String v = System.getenv(name);
        return v == null ? dflt : v;
    }
}
