package com.mailpilot.common.security;

import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Spring Security authentication holding an {@link MailPilotPrincipal}. */
public class MailPilotAuthentication extends AbstractAuthenticationToken {

    private final MailPilotPrincipal principal;
    private final transient Jwt token;

    public MailPilotAuthentication(
            MailPilotPrincipal principal, Jwt token, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.principal = principal;
        this.token = token;
        setAuthenticated(true);
    }

    @Override
    public MailPilotPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public Jwt getCredentials() {
        return token;
    }

    @Override
    public String getName() {
        return principal.userId().toString();
    }
}
