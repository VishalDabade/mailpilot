package com.mailpilot.common.security;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Authentication holding the validated JWT and the principal built from it. */
public class MailPilotAuthentication extends AbstractAuthenticationToken {

    private static final long serialVersionUID = 1L;

    private final transient Jwt jwt;
    private final MailPilotPrincipal principal;

    public MailPilotAuthentication(Jwt jwt, MailPilotPrincipal principal) {
        super(principal.permissions().stream().map(SimpleGrantedAuthority::new).toList());
        this.jwt = jwt;
        this.principal = principal;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return jwt.getTokenValue();
    }

    @Override
    public MailPilotPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return principal.userId().toString();
    }

    public Jwt jwt() {
        return jwt;
    }
}
