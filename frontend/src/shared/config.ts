/**
 * All environment values in one place. Never hard-code URLs elsewhere.
 * identityUrl is identity-service (OIDC issuer); clientId is the app's public PKCE client.
 */
export const config = {
  identityUrl: import.meta.env.VITE_IDENTITY_URL ?? 'http://localhost:9083',
  clientId: import.meta.env.VITE_OAUTH_CLIENT_ID ?? 'mailpilot-web',
  scopes: 'openid profile',
} as const;
