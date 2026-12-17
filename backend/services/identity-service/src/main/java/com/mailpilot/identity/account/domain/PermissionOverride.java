package com.mailpilot.identity.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A single user's exception to their roles, for one permission. GRANT gives the permission in exactly
 * this scope, whatever the roles say (so it can also narrow ALL to OWN); DENY takes it away.
 */
@Embeddable
public class PermissionOverride {

    public enum Effect {
        GRANT,
        DENY
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "effect", nullable = false, length = 5)
    private Effect effect;

    @Column(name = "scope", nullable = false, length = 10)
    private String scope;

    @Column(name = "granted_by", nullable = false, columnDefinition = "uuid")
    private UUID grantedBy;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    protected PermissionOverride() {}

    public PermissionOverride(Effect effect, String scope, UUID grantedBy, Instant grantedAt) {
        this.effect = Objects.requireNonNull(effect);
        this.scope = effect == Effect.DENY ? Role.ALL : Objects.requireNonNull(scope);
        this.grantedBy = grantedBy;
        this.grantedAt = grantedAt;
    }

    /** Same effect and scope: who and when do not make it a different exception. */
    public boolean sameAs(PermissionOverride other) {
        return other != null && effect == other.effect && scope.equals(other.scope);
    }

    public Effect getEffect() {
        return effect;
    }

    public String getScope() {
        return scope;
    }

    public UUID getGrantedBy() {
        return grantedBy;
    }

    public Instant getGrantedAt() {
        return grantedAt;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PermissionOverride other
                && effect == other.effect
                && scope.equals(other.scope)
                && Objects.equals(grantedBy, other.grantedBy)
                && Objects.equals(grantedAt, other.grantedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(effect, scope, grantedBy, grantedAt);
    }
}
