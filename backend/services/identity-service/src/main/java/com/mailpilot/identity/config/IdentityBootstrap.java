package com.mailpilot.identity.config;

import com.mailpilot.identity.access.application.SystemRoleSeeder;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Start-up data: system roles, first-party OAuth clients, the bootstrap platform operator and, in the
 * local profile only, a demo tenant owner with one workspace.
 */
@Component
public class IdentityBootstrap implements ApplicationRunner {

    /** Same tenant as the README's dev-token examples. */
    public static final UUID DEMO_TENANT = UUID.fromString("0193a000-0000-7000-8000-0000000000aa");

    public static final UUID DEMO_WORKSPACE = UUID.fromString("0193a000-0000-7000-8000-0000000000bb");
    public static final String DEMO_OWNER_EMAIL = "owner@demo.local";

    private static final Logger log = LoggerFactory.getLogger(IdentityBootstrap.class);

    private final SystemRoleSeeder roles;
    private final ClientRegistrar clients;
    private final AccountProvisioning provisioning;
    private final IdentityProperties properties;

    public IdentityBootstrap(
            SystemRoleSeeder roles,
            ClientRegistrar clients,
            AccountProvisioning provisioning,
            IdentityProperties properties) {
        this.roles = roles;
        this.clients = clients;
        this.provisioning = provisioning;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        roles.synchronise();
        clients.registerFirstPartyClients();
        IdentityProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin.configured()) {
            provisioning
                    .createPlatformUser(
                            admin.email(), "Platform admin", admin.password(), SystemRoles.PLATFORM_SUPER_ADMIN)
                    .ifPresent(a -> log.info("Bootstrap platform operator created: {}", a.getId()));
        }
        if (properties.devSeed().enabled()) {
            provisioning.upsertWorkspace(DEMO_TENANT, DEMO_WORKSPACE, "ACTIVE");
            provisioning
                    .createTenantUser(
                            DEMO_TENANT,
                            DEMO_OWNER_EMAIL,
                            "Demo owner",
                            "Owner#Local2026",
                            SystemRoles.TENANT_OWNER,
                            null)
                    .ifPresent(a -> log.info("Local demo tenant owner created: {} ({})", DEMO_OWNER_EMAIL, a.getId()));
        }
    }
}
