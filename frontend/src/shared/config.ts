/** Build-time settings (Vite env). Defaults are for local development. */
export const config = {
  /** identity-service (OAuth 2.1 / OIDC issuer, ADR 0009). */
  identityUrl: (import.meta.env.VITE_IDENTITY_URL as string | undefined) ?? 'http://localhost:9081',
  clientId: (import.meta.env.VITE_OAUTH_CLIENT_ID as string | undefined) ?? 'mailpilot-web',
  /** API calls go through the gateway; in dev Vite proxies /api to it. */
  apiBaseUrl: (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? '',
  apiTimeoutMs: 15_000,
  scopes: 'openid profile email',
} as const;

export function redirectUri(): string {
  return `${window.location.origin}/auth/callback`;
}

/** The hidden frame that renews the token (public/silent-callback.html). */
export function silentRedirectUri(): string {
  return `${window.location.origin}/silent-callback.html`;
}

export function postLogoutRedirectUri(): string {
  return `${window.location.origin}/`;
}
