import { setSession, userFromTokens, type Session } from '@/shared/auth/session';

function base64UrlJson(value: unknown): string {
  const bytes = new TextEncoder().encode(JSON.stringify(value));
  let binary = '';
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Unsigned test JWT; the frontend only reads claims, the backend verifies signatures. */
export function fakeJwt(claims: Record<string, unknown>): string {
  return `${base64UrlJson({ alg: 'none' })}.${base64UrlJson(claims)}.sig`;
}

/** The seeded Super Admin. */
export const ADMIN_CLAIMS = {
  sub: '0193f2c4-0000-7000-8000-000000000001',
  name: 'Super Admin',
  email: 'admin@mailpilot.local',
  roles: ['SUPER_ADMIN'],
  perms: ['access.user.view', 'access.role.view', 'system.monitoring.view'],
};

/** A campaign manager who sees only their own campaigns. */
export const MANAGER_CLAIMS = {
  sub: '0193f2c4-0000-7000-8000-000000000002',
  name: 'Meera Iyer',
  email: 'meera@mailpilot.local',
  roles: ['CAMPAIGN_MANAGER'],
  perms: ['campaign.campaign.view', 'audience.contact.view'],
  perm_scopes: ['campaign.campaign.view@OWN'],
};

export function signIn(
  claims: Record<string, unknown> = ADMIN_CLAIMS,
  email = 'admin@mailpilot.local',
): Session {
  const accessToken = fakeJwt(claims);
  const idToken = fakeJwt({ sub: claims.sub, email, name: claims.name });
  const session: Session = {
    accessToken,
    idToken,
    expiresAt: Date.now() + 15 * 60_000,
    user: userFromTokens(accessToken, idToken),
  };
  setSession(session);
  return session;
}
