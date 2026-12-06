/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string;
  readonly VITE_IDENTITY_URL?: string;
  readonly VITE_OAUTH_CLIENT_ID?: string;
  readonly VITE_OAUTH_ADMIN_CLIENT_ID?: string;
  readonly VITE_OAUTH_ADMIN_CLIENT_ID?: string;
  /** 'true' shows the two-step sign-in screens (off until the project end). */
  readonly VITE_FEATURE_MFA?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
