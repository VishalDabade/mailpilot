import type { User } from 'oidc-client-ts';
import type { SignedInUser } from './AuthContext';

function decodePayload(jwt: string): Record<string, unknown> {
  const part = jwt.split('.')[1] ?? '';
  const base64 = part.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(part.length / 4) * 4, '=');
  const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
  return JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
}

const list = (v: unknown): string[] => (Array.isArray(v) ? v.map(String) : []);

/**
 * Reads the display claims of the access token (plan 9.2). Used for the UI only; the gateway and
 * services validate the token's signature and claims on every call.
 */
export function toSignedInUser(user: User): SignedInUser {
  const claims = decodePayload(user.access_token);
  return {
    id: String(claims.sub ?? ''),
    name: String(claims.name ?? user.profile.name ?? ''),
    email: typeof user.profile.email === 'string' ? user.profile.email : undefined,
    tenantId: typeof claims.tenant_id === 'string' ? claims.tenant_id : undefined,
    roles: list(claims.roles),
    permissions: list(claims.perms),
    permissionScopes: list(claims.perm_scopes),
    workspaceIds: list(claims.ws),
  };
}
