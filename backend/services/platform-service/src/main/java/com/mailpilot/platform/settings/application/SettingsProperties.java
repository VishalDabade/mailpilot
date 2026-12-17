package com.mailpilot.platform.settings.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code mailpilot.platform}: the company as it is before anyone fills in the settings. */
@ConfigurationProperties("mailpilot.platform")
public record SettingsProperties(CompanyDefaults companyDefaults) {

    public record CompanyDefaults(
            String name, String timeZone, String language, String dateFormat, String timeFormat) {}
}
