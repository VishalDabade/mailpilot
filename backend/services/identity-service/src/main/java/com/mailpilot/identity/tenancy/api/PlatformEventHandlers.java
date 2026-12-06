package com.mailpilot.identity.tenancy.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.events.DomainEventHandler;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.identity.tenancy.application.TenantEntitlements;
import com.mailpilot.identity.tenancy.application.TenantLifecycle;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Inbound platform-service events (plan 21.2). */
@Configuration(proxyBeanMethods = false)
public class PlatformEventHandlers {

    public static final String TENANT_PROVISIONED = "TenantProvisioned";
    public static final String WORKSPACE_CHANGED = "WorkspaceChanged";
    public static final String TENANT_STATUS_CHANGED = "TenantStatusChanged";
    public static final String ENTITLEMENTS_CHANGED = "EntitlementsChanged";

    @Bean
    DomainEventHandler tenantProvisionedHandler(TenantLifecycle lifecycle) {
        return handler(
                "identity.tenant-provisioned",
                TENANT_PROVISIONED,
                e -> lifecycle.provisioned(
                        e.tenantId(),
                        text(e.payload(), "code"),
                        text(e.payload(), "status"),
                        uuid(e.payload(), "ownerUserId"),
                        uuid(e.payload(), "defaultWorkspaceId")));
    }

    @Bean
    DomainEventHandler tenantStatusChangedHandler(TenantLifecycle lifecycle) {
        return handler(
                "identity.tenant-status-changed",
                TENANT_STATUS_CHANGED,
                e -> lifecycle.statusChanged(e.tenantId(), text(e.payload(), "code"), text(e.payload(), "status")));
    }

    @Bean
    DomainEventHandler entitlementsChangedHandler(TenantEntitlements entitlements) {
        return handler(
                "identity.entitlements-changed",
                ENTITLEMENTS_CHANGED,
                e -> entitlements.apply(e.tenantId(), e.payload()));
    }

    @Bean
    DomainEventHandler workspaceChangedHandler(TenantLifecycle lifecycle) {
        return handler(
                "identity.workspace-changed",
                WORKSPACE_CHANGED,
                e -> lifecycle.workspaceChanged(
                        e.tenantId(), uuid(e.payload(), "workspaceId"), text(e.payload(), "status")));
    }

    private static DomainEventHandler handler(
            String name, String type, java.util.function.Consumer<EventEnvelope> body) {
        return new DomainEventHandler() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Set<String> eventTypes() {
                return Set.of(type);
            }

            @Override
            public void handle(EventEnvelope event) {
                body.accept(event);
            }
        };
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static UUID uuid(JsonNode node, String field) {
        String v = text(node, field);
        return v == null ? null : UUID.fromString(v);
    }
}
