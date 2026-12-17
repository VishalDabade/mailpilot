package com.mailpilot.common.test.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PostgresTestDatabaseTest {

    @Test
    void swapsDatabaseKeepingParameters() {
        assertThat(PostgresTestDatabase.withDatabase(
                        "jdbc:postgresql://127.0.0.1:5432/mailpilot_libtest?sslmode=disable&x=1",
                        "mailpilot_audience_test"))
                .isEqualTo("jdbc:postgresql://127.0.0.1:5432/mailpilot_audience_test?sslmode=disable&x=1");
        assertThat(PostgresTestDatabase.withDatabase("jdbc:postgresql://localhost:49153/test", "mailpilot_a"))
                .isEqualTo("jdbc:postgresql://localhost:49153/mailpilot_a");
        assertThat(PostgresTestDatabase.withDatabase("jdbc:postgresql://localhost:5432/", "mailpilot_a"))
                .isEqualTo("jdbc:postgresql://localhost:5432/mailpilot_a");
    }

    @Test
    void rejectsUnsafeDatabaseNames() {
        assertThatThrownBy(() -> PostgresTestDatabase.propertiesFor("x\"; drop database y; --"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PostgresTestDatabase.propertiesFor("MailPilot"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPostgresUrls() {
        assertThatThrownBy(() -> PostgresTestDatabase.withDatabase("jdbc:mysql://h/db", "a"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
