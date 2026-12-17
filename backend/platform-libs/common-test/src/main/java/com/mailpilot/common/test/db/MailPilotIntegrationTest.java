package com.mailpilot.common.test.db;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AliasFor;
import org.springframework.test.context.ContextConfiguration;

/**
 * Full Spring Boot test against a real PostgreSQL (see {@link PostgresTestDatabase}). Skipped when no PostgreSQL
 * is available. Give each suite its own database:
 *
 * <pre>
 * &#64;MailPilotIntegrationTest(properties = "mailpilot.test.database=mailpilot_audience_test")
 * class ContactApiTest { ... }
 * </pre>
 *
 * Services use their Flyway migrations as usual; libraries may add
 * {@code spring.jpa.hibernate.ddl-auto=create-drop}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@ExtendWith(PostgresAvailableCondition.class)
@SpringBootTest
@ContextConfiguration(initializers = PostgresTestDatabaseInitializer.class)
public @interface MailPilotIntegrationTest {

    @AliasFor(annotation = SpringBootTest.class, attribute = "properties")
    String[] properties() default {};

    @AliasFor(annotation = SpringBootTest.class, attribute = "webEnvironment")
    SpringBootTest.WebEnvironment webEnvironment() default SpringBootTest.WebEnvironment.MOCK;
}
