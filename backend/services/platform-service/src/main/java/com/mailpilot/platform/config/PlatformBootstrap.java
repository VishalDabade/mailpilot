package com.mailpilot.platform.config;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.platform.provisioning.application.TenantProvisioningService;
import com.mailpilot.platform.provisioning.application.TenantProvisioningService.SignupRequest;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Local profile: provisions the demo company with the same ids as identity-service's seed. */
@Component
@Order(100) // before EntitlementsBackfill
@EnableConfigurationProperties(PlatformProperties.class)
public class PlatformBootstrap implements ApplicationRunner {

    public static final UUID DEMO_TENANT = UUID.fromString("0193a000-0000-7000-8000-0000000000aa");
    public static final UUID DEMO_WORKSPACE = UUID.fromString("0193a000-0000-7000-8000-0000000000bb");

    private final TenantProvisioningService provisioning;
    private final PlatformProperties properties;

    public PlatformBootstrap(TenantProvisioningService provisioning, PlatformProperties properties) {
        this.provisioning = provisioning;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.devSeed().enabled()) {
            return;
        }
        try (TenantContext.Scope ignored = TenantContext.bind(DEMO_TENANT, null, null)) {
            provisioning.provision(
                    new SignupRequest(DEMO_TENANT, "Demo company", null, DEMO_WORKSPACE, "Asia/Kolkata", "en"));
        }
    }
}
