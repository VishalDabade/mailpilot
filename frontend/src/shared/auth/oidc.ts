/** Authorization code + PKCE against identity-service (public client, ADR 0009). */
import { config, postLogoutRedirectUri, redirectUri } from '@/shared/config';
import { codeChallenge, randomString } from './pkce';
import { peekSession, setSession, userFromTokens, type Session } from './session';

const PENDING_KEY = 'mailpilot.oauth.pending';

interface PendingLogin {
  state: string;
  verifier: string;
  returnTo: string;
}

export class LoginError extends Error {
  /** @param rejected the sign-in service answered no (as opposed to being unreachable) */
  constructor(
    message: string,
    readonly rejected = false,
  ) {
    super(message);
  }
}

/** Only paths inside this app: blocks open redirects such as "//evil.example" or "https://...". */
export function safeReturnTo(path: string | null | undefined): string {
  if (!path || !path.startsWith('/') || path.startsWith('//') || path.startsWith('/\\')) return '/';
  if (path.startsWith('/auth/')) return '/';
  return path;
}

/** Sends the browser to the identity-service sign-in page. */
export async function startLogin(returnTo: string): Promise<void> {
  const pending: PendingLogin = {
    state: randomString(),
    verifier: randomString(48),
    returnTo: safeReturnTo(returnTo),
  };
  // Needed across the redirect; holds no token and is removed on the way back.
  sessionStorage.setItem(PENDING_KEY, JSON.stringify(pending));
  const params = new URLSearchParams({
    response_type: 'code',
    client_id: config.clientId,
    redirect_uri: redirectUri(),
    scope: config.scopes,
    state: pending.state,
    code_challenge: await codeChallenge(pending.verifier),
    code_challenge_method: 'S256',
  });
  window.location.assign(`${config.identityUrl}/oauth2/authorize?${params.toString()}`);
}

interface TokenResponse {
  access_token: string;
  id_token?: string;
  expires_in: number;
}

const inFlight = new Map<string, Promise<string>>();

/**
 * Handles /auth/callback: checks the state, exchanges the code and stores the session. Returns the
 * path to go back to. Deduplicated per code, because React StrictMode runs effects twice in
 * development and a code can be used only once.
 */
export function completeLogin(search: string): Promise<string> {
  const params = new URLSearchParams(search);
  const key = params.get('code') ?? params.get('error') ?? '';
  let promise = inFlight.get(key);
  if (!promise) {
    promise = exchange(params);
    inFlight.set(key, promise);
  }
  return promise;
}

async function exchange(params: URLSearchParams): Promise<string> {
  const raw = sessionStorage.getItem(PENDING_KEY);
  sessionStorage.removeItem(PENDING_KEY);
  const error = params.get('error');
  if (error) {
    throw new LoginError(
      error === 'access_denied' ? 'Sign-in was cancelled.' : `Sign-in failed (${error}).`,
    );
  }
  const code = params.get('code');
  const pending = raw ? (JSON.parse(raw) as PendingLogin) : null;
  if (!code || !pending || pending.state !== params.get('state')) {
    throw new LoginError('This sign-in link is no longer valid. Please sign in again.');
  }

  setSession(await exchangeCode(code, pending.verifier, redirectUri()));
  return pending.returnTo;
}

/** Exchanges an authorization code for the tokens (PKCE). */
export async function exchangeCode(
  code: string,
  verifier: string,
  redirect: string,
): Promise<Session> {
  let res: Response;
  try {
    res = await fetch(`${config.identityUrl}/oauth2/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code,
        redirect_uri: redirect,
        client_id: config.clientId,
        code_verifier: verifier,
      }),
      signal: AbortSignal.timeout(config.apiTimeoutMs),
    });
  } catch {
    throw new LoginError(
      'Could not reach the sign-in service. Check your connection and try again.',
    );
  }
  if (!res.ok) {
    throw new LoginError(
      'Sign-in could not be completed. Please sign in again.',
      res.status < 500 && res.status !== 429,
    );
  }

  const tokens = (await res.json()) as TokenResponse;
  return {
    accessToken: tokens.access_token,
    idToken: tokens.id_token,
    expiresAt: Date.now() + tokens.expires_in * 1000,
    user: userFromTokens(tokens.access_token, tokens.id_token),
  };
}

/** Ends the app session and the identity-service session (OIDC RP-initiated logout). */
export function logout(): void {
  const idToken = peekSession()?.idToken;
  setSession(null);
  const params = new URLSearchParams({
    client_id: config.clientId,
    post_logout_redirect_uri: postLogoutRedirectUri(),
  });
  if (idToken) params.set('id_token_hint', idToken);
  window.location.assign(`${config.identityUrl}/connect/logout?${params.toString()}`);
}
