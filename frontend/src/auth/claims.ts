import type { User } from 'oidc-client-ts';
import type { SignedInUser } from './AuthContext';

function decodePayload(jwt: string): Record<string, unknown> {
  const part = jwt.split('.')[1] ?? '';
  const base64 = part.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(part.length / 4) * 4, '=');
  const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
  return JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
}

const text = (v: unknown): string | undefined => (typeof v === 'string' ? v : undefined);

/** Reads the display claims of the access token. For the UI only; servers validate the token. */
export function toSignedInUser(user: User): SignedInUser {
  const claims = decodePayload(user.access_token);
  return {
    id: String(claims.sub ?? ''),
    name: text(claims.name) ?? text(user.profile.name) ?? '',
    email: text(claims.email) ?? text(user.profile.email),
    tenantId: text(claims.tenant_id),
    userType: text(claims.user_type) ?? 'TENANT',
  };
}
