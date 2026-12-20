package com.mailpilot.common.web.autoconfigure;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;

/**
 * Stops a service from starting outside local development while it still runs on a value that is only
 * meant for a developer's machine: the signing and encryption secrets written in {@code application.yml}
 * (anyone with the source knows them), the first administrator's default password, or account links
 * written to the log.
 *
 * <p>The environment is named by {@code mailpilot.environment} (variable {@code MAILPILOT_ENVIRONMENT});
 * {@code local}, the default, skips the check. Any other name (test, production, …) turns it on. Only
 * setting names are reported, never their values.
 */
public class DevelopmentDefaultsGuard implements EnvironmentPostProcessor, Ordered {

    static final String ENVIRONMENT = "mailpilot.environment";
    static final String LOCAL = "local";

    /** Every development secret in the services' configuration starts with this. */
    private static final String DEV_SECRET_PREFIX = "local-dev-";

    /** The development master key and first-administrator password written in application.yml. */
    private static final Set<String> DEV_VALUES =
            Set.of("yRuBsVAA3arzT+IcnvLzCpK2M8VdIoV5VtqCCR5KI5M=", "Change-me-now-2026");

    private static final String LOG_LINKS = "mailpilot.identity.mail.log-links";
    private static final String BOOTSTRAP_ENABLED = "mailpilot.identity.bootstrap.enabled";
    private static final String BOOTSTRAP_PASSWORD = "mailpilot.identity.bootstrap.admin.password";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String name = environment.getProperty(ENVIRONMENT, LOCAL).trim();
        if (LOCAL.equalsIgnoreCase(name)) {
            return;
        }
        List<String> found = developmentSettings(environment);
        if (!found.isEmpty()) {
            throw new IllegalStateException("MailPilot environment '" + name
                    + "' still uses local development values for: " + String.join(", ", found)
                    + ". Set them through environment variables (see .env.example) before starting.");
        }
    }

    /** The names of the settings that still hold a development value, in order. */
    static List<String> developmentSettings(ConfigurableEnvironment environment) {
        Set<String> found = new TreeSet<>();
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                for (String property : enumerable.getPropertyNames()) {
                    if (isDevelopmentValue(environment, property)) {
                        found.add(property);
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    private static boolean isDevelopmentValue(ConfigurableEnvironment environment, String property) {
        String value;
        try {
            value = environment.getProperty(property);
        } catch (IllegalArgumentException unresolvable) {
            // a placeholder without a value fails later with its own clear message
            return false;
        }
        if (value == null) {
            return false;
        }
        if (LOG_LINKS.equals(property)) {
            return Boolean.parseBoolean(value.trim());
        }
        if (BOOTSTRAP_PASSWORD.equals(property)
                && !environment.getProperty(BOOTSTRAP_ENABLED, Boolean.class, Boolean.FALSE)) {
            return false;
        }
        return value.startsWith(DEV_SECRET_PREFIX) || DEV_VALUES.contains(value);
    }

    /** After application.yml and the other configuration files are loaded. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
