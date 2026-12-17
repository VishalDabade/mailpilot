package com.mailpilot.platform.settings.infrastructure;

import com.mailpilot.platform.settings.application.CompanySettingsService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the company settings from configuration at first start. */
@Component
public class SettingsBootstrapRunner implements ApplicationRunner {

    private final CompanySettingsService company;

    public SettingsBootstrapRunner(CompanySettingsService company) {
        this.company = company;
    }

    @Override
    public void run(ApplicationArguments args) {
        company.ensureExists();
    }
}
