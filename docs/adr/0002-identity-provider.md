# 0002 — Own OAuth2/OIDC server (Spring Authorization Server)

Status: Accepted (working default)

## Context
Tokens must carry MailPilot-specific claims (`tenant_id`, `user_type`, `perms`, `perm_scopes`,
`ws`) and the login pages must enforce our lockout, MFA and CAPTCHA rules. The reference project
uses Spring Authorization Server with the same pattern.

## Decision
identity-service runs Spring Authorization Server. The browser is a public client using
authorization code + PKCE; access tokens are RS256 JWTs (short-lived, kept in memory); refresh by
silent renewal. Services validate tokens locally with the JWKS. Enterprise SSO (Phase 11) federates
into this server rather than replacing it.

## Consequences
- Full control over claims and login UX; we own security patching of the login surface.
- Until Phase 1 ships, `tools/dev-token` signs development tokens with a local key and services
  check the issuer locally (no OIDC discovery at start-up).
