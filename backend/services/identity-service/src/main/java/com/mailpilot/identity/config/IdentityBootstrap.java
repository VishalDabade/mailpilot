package com.mailpilot.identity.config;

import com.mailpilot.identity.account.application.AccountSeeder;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * At startup: registers the web app as a client, creates the first MailPilot staff account when
 * configured and, in the local profile only, a demo company owner.
 */
@Component
public class IdentityBootstrap implements ApplicationRunner {

    public static final UUID DEMO_TENANT = UUID.fromString("0193a000-0000-7000-8000-0000000000aa");
    public static final String DEMO_OWNER_EMAIL = "owner@demo.local";
    static final String DEMO_OWNER_PASSWORD = "Owner#Local2026";

    private final ClientRegistrar clients;
    private final AccountSeeder accounts;
    private final IdentityProperties properties;

    public IdentityBootstrap(ClientRegistrar clients, AccountSeeder accounts, IdentityProperties properties) {
        this.clients = clients;
        this.accounts = accounts;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        clients.registerWebClient();
        IdentityProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin.configured()) {
            accounts.ensureStaff(admin.email(), "Platform admin", admin.password());
        }
        if (properties.devSeed().enabled()) {
            accounts.ensureCompanyUser(DEMO_TENANT, DEMO_OWNER_EMAIL, "Demo owner", DEMO_OWNER_PASSWORD);
        }
    }
}
