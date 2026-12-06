package com.mailpilot.common.security;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Turns a signature-checked JWT into {@link MailPilotAuthentication}. Tokens that break the claim
 * contract (plan 9.2) are rejected as invalid (HTTP 401).
 */
public class MailPilotJwtConverter implements Converter<Jwt, MailPilotAuthentication> {

    @Override
    public MailPilotAuthentication convert(Jwt jwt) {
        UUID userId = uuid(jwt.getSubject(), "sub");
        UserType userType = userType(jwt.getClaimAsString("user_type"));
        UUID tenantId = jwt.hasClaim("tenant_id") ? uuid(jwt.getClaimAsString("tenant_id"), "tenant_id") : null;
        if ((userType == UserType.TENANT || userType == UserType.API) && tenantId == null) {
            throw new InvalidBearerTokenException("Token has no tenant_id");
        }
        Set<UUID> workspaces =
                strings(jwt, "ws").stream().map(v -> uuid(v, "ws")).collect(Collectors.toUnmodifiableSet());
        MailPilotPrincipal principal = new MailPilotPrincipal(
                userId,
                userType,
                tenantId,
                jwt.getClaimAsString("name"),
                Set.copyOf(strings(jwt, "roles")),
                Set.copyOf(strings(jwt, "perms")),
                Set.copyOf(strings(jwt, "perm_scopes")),
                workspaces);
        return new MailPilotAuthentication(jwt, principal);
    }

    private static List<String> strings(Jwt jwt, String claim) {
        Object value = jwt.getClaims().get(claim);
        if (value == null) {
            return List.of();
        }
        if (value instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).toList();
        }
        throw new InvalidBearerTokenException("Claim " + claim + " must be a list");
    }

    private static UserType userType(String value) {
        if (value == null) {
            throw new InvalidBearerTokenException("Token has no user_type");
        }
        try {
            return UserType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidBearerTokenException("Unknown user_type");
        }
    }

    private static UUID uuid(String value, String claim) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException e) {
            throw new InvalidBearerTokenException("Claim " + claim + " is not a UUID");
        }
    }
}
