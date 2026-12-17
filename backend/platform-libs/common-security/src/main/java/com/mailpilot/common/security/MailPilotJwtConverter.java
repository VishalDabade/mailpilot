package com.mailpilot.common.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Validated JWT → {@link MailPilotAuthentication}. Rejects (401 INVALID_TOKEN) tokens whose identity
 * claims are malformed, e.g. a subject that is not a UUID.
 */
public class MailPilotJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        MailPilotPrincipal principal = toPrincipal(jwt);
        List<GrantedAuthority> authorities = new ArrayList<>();
        principal.permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        principal.roles().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        return new MailPilotAuthentication(principal, jwt, authorities);
    }

    static MailPilotPrincipal toPrincipal(Jwt jwt) {
        UUID user = uuid(jwt.getSubject(), "sub");
        if (user == null) {
            throw invalid("sub is required");
        }
        return new MailPilotPrincipal(
                user,
                jwt.getClaimAsString("name"),
                jwt.getClaimAsString("email"),
                strings(jwt.getClaim("roles")),
                strings(jwt.getClaim("perms")),
                scopes(strings(jwt.getClaim("perm_scopes"))));
    }

    /** {@code ["campaign.campaign.view@OWN"]} → permission → scopes. */
    private static Map<String, Set<String>> scopes(Set<String> entries) {
        Map<String, Set<String>> result = new HashMap<>();
        for (String entry : entries) {
            int at = entry.lastIndexOf('@');
            if (at <= 0 || at == entry.length() - 1) {
                throw invalid("perm_scopes entries look like permission@SCOPE");
            }
            result.computeIfAbsent(entry.substring(0, at), k -> new HashSet<>())
                    .add(entry.substring(at + 1).toUpperCase(Locale.ROOT));
        }
        return result;
    }

    private static UUID uuid(String raw, String claim) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw invalid(claim + " must be a UUID");
        }
    }

    private static Set<String> strings(Object claim) {
        Set<String> result = new HashSet<>();
        if (claim instanceof Collection<?> values) {
            values.forEach(v -> {
                if (v != null) {
                    result.add(v.toString());
                }
            });
        } else if (claim instanceof String s && !s.isBlank()) {
            result.addAll(List.of(s.trim().split("\\s+")));
        }
        return result;
    }

    private static InvalidBearerTokenException invalid(String reason) {
        return new InvalidBearerTokenException("Invalid token: " + reason);
    }
}
