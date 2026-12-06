/**
 * All environment values in one place (reference shared/config.ts). Never hard-code URLs elsewhere.
 * identityUrl is identity-service (OIDC issuer); clientId is the tenant app's public PKCE client.
 */
export const config = {
  apiBaseUrl: import.meta.env.VITE_API_BASE_URL ?? '',
  identityUrl: import.meta.env.VITE_IDENTITY_URL ?? 'http://localhost:9083',
  clientId: import.meta.env.VITE_OAUTH_CLIENT_ID ?? 'mailpilot-web',
  /** The platform console's public PKCE client (D-11). */
  adminClientId: import.meta.env.VITE_OAUTH_ADMIN_CLIENT_ID ?? 'mailpilot-admin',
  apiTimeoutMs: 15000,
  scopes: 'openid profile',
  /** Feature switches. Two-step sign-in is built but stays off until the project end (identity: mfa-enabled). */
  features: {
    mfa: import.meta.env.VITE_FEATURE_MFA === 'true',
  },
} as const;
