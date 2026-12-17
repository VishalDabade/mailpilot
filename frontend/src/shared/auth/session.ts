/**
 * The signed-in user's tokens, kept in memory only (never in browser storage). After a page reload
 * the app starts a silent sign-in instead, which the identity-service session completes without a
 * password prompt.
 */

/** Access-token claims. Used for display and UI gating only; the backend enforces. */
export interface MailPilotUser {
  id: string;
  name: string;
  email?: string;
  roles: string[];
  permissions: string[];
  /** Permissions limited to the user's own records, as `code@OWN` (perm_scopes claim). */
  permissionScopes: string[];
}

export interface Session {
  accessToken: string;
  idToken?: string;
  /** Epoch milliseconds. */
  expiresAt: number;
  user: MailPilotUser;
}

type Listener = (session: Session | null) => void;

let current: Session | null = null;
const listeners = new Set<Listener>();

/** Non-sensitive marker (no token) so a reload knows to try a silent sign-in. */
const SIGNED_IN_MARKER = 'mailpilot.signedIn';

export function getSession(): Session | null {
  if (current && current.expiresAt <= Date.now()) return null;
  return current;
}

/** The session even when its token is over: it may still be renewed (see renew.ts). */
export function peekSession(): Session | null {
  return current;
}

export function setSession(session: Session | null): void {
  current = session;
  try {
    if (session) sessionStorage.setItem(SIGNED_IN_MARKER, '1');
    else sessionStorage.removeItem(SIGNED_IN_MARKER);
  } catch {
    // Storage blocked: the silent sign-in after a reload is simply skipped.
  }
  listeners.forEach((l) => l(session));
}

export function wasSignedIn(): boolean {
  try {
    return sessionStorage.getItem(SIGNED_IN_MARKER) === '1';
  } catch {
    return false;
  }
}

export function onSessionChange(listener: Listener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function decodeJwtPayload(token: string): Record<string, unknown> {
  const part = token.split('.')[1];
  if (!part) throw new Error('Malformed token');
  const binary = atob(part.replace(/-/g, '+').replace(/_/g, '/'));
  const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0));
  return JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
}

function strings(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((v): v is string => typeof v === 'string') : [];
}

function optionalString(value: unknown): string | undefined {
  return typeof value === 'string' ? value : undefined;
}

export function userFromTokens(accessToken: string, idToken?: string): MailPilotUser {
  const at = decodeJwtPayload(accessToken);
  const id = idToken ? decodeJwtPayload(idToken) : {};
  return {
    id: optionalString(at.sub) ?? '',
    name: optionalString(at.name) ?? optionalString(id.name) ?? 'User',
    email: optionalString(at.email) ?? optionalString(id.email),
    roles: strings(at.roles),
    permissions: strings(at.perms),
    permissionScopes: strings(at.perm_scopes),
  };
}
