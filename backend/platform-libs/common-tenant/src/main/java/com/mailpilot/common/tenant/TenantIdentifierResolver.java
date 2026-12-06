package com.mailpilot.common.tenant;

import java.util.UUID;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

/**
 * Feeds {@link TenantContext} into Hibernate's {@code @TenantId} support: Hibernate adds
 * {@code tenant_id = ?} to every query on tenant entities and sets it on insert.
 *
 * <p>Without a bound tenant the resolver returns {@link #NO_TENANT}, which matches no rows, so reads
 * return nothing; {@link TenantAuditedEntity} additionally refuses to insert (fail closed).
 */
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {

    /** Sentinel that never matches a real tenant id. */
    public static final UUID NO_TENANT = new UUID(0L, 0L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.tenantId().orElse(NO_TENANT);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }
}
