package com.mailpilot.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantContextTest {

    @Test
    void failsClosedWhenNothingIsBound() {
        assertThat(TenantContext.tenantId()).isEmpty();
        assertThatThrownBy(TenantContext::requireTenantId).isInstanceOf(TenantNotBoundException.class);
        assertThat(new TenantIdentifierResolver().resolveCurrentTenantIdentifier())
                .isEqualTo(TenantIdentifierResolver.NO_TENANT);
    }

    @Test
    void nestedScopesRestoreThePreviousBinding() {
        UUID outer = UUID.randomUUID();
        UUID inner = UUID.randomUUID();
        try (TenantContext.Scope ignored = TenantContext.bind(outer, null, null)) {
            try (TenantContext.Scope ignored2 = TenantContext.bind(inner, null, null)) {
                assertThat(TenantContext.requireTenantId()).isEqualTo(inner);
            }
            assertThat(TenantContext.requireTenantId()).isEqualTo(outer);
        }
        assertThat(TenantContext.tenantId()).isEmpty();
    }
}
