package com.mailpilot.common.test.db;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Points the test context's datasource at the suite's own PostgreSQL database ({@code mailpilot.test.database}). */
public class PostgresTestDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    public static final String DATABASE_PROPERTY = "mailpilot.test.database";

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String database =
                context.getEnvironment().getProperty(DATABASE_PROPERTY, PostgresTestDatabase.DEFAULT_DATABASE);
        TestPropertyValues.of(PostgresTestDatabase.propertiesFor(database)).applyTo(context);
    }
}
