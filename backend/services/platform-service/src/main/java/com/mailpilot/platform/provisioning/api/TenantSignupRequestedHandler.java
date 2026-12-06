package com.mailpilot.platform.provisioning.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.platform.PlatformEvents;
import com.mailpilot.platform.provisioning.application.TenantProvisioningService;
import com.mailpilot.platform.provisioning.application.TenantProvisioningService.SignupRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Inbound: identity-service registered a new company owner; create the company. */
@Component
public class TenantSignupRequestedHandler implements DomainEventHandler {

    private final TenantProvisioningService provisioning;

    public TenantSignupRequestedHandler(TenantProvisioningService provisioning) {
        this.provisioning = provisioning;
    }

    @Override
    public String name() {
        return "platform.provision-tenant";
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(PlatformEvents.TENANT_SIGNUP_REQUESTED);
    }

    @Override
    public void handle(EventEnvelope event) {
        JsonNode p = event.payload();
        if (event.tenantId() == null || !event.tenantId().toString().equals(text(p, "tenantId"))) {
            throw new IllegalArgumentException("TenantSignupRequested must be published in the new tenant's context");
        }
        provisioning.provision(new SignupRequest(
                event.tenantId(),
                text(p, "companyName"),
                uuid(text(p, "ownerUserId")),
                uuid(text(p, "defaultWorkspaceId")),
                text(p, "timeZone"),
                text(p, "locale")));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }
}
