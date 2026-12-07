import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { config } from '@/shared/config';

export const CALLBACK_PATH = '/auth/callback';
export const SILENT_RENEW_PATH = '/auth/silent-renew';

/**
 * OIDC client for identity-service: authorization code + PKCE, tokens kept in memory only (never
 * localStorage), silent renewal in a hidden iframe. Only the short-lived PKCE/state record uses
 * sessionStorage, so it survives the redirect to the login page.
 */
export function createUserManager(origin: string = window.location.origin): UserManager {
  return new UserManager({
    authority: config.identityUrl,
    client_id: config.clientId,
    redirect_uri: origin + CALLBACK_PATH,
    silent_redirect_uri: origin + SILENT_RENEW_PATH,
    post_logout_redirect_uri: origin + '/?signedOut',
    response_type: 'code',
    scope: config.scopes,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    stateStore: new WebStorageStateStore({ store: window.sessionStorage, prefix: 'oidc.' }),
    automaticSilentRenew: true,
    silentRequestTimeoutInSeconds: 8,
    monitorSession: false,
    loadUserInfo: false,
  });
}

let instance: UserManager | undefined;

export function userManager(): UserManager {
  instance ??= createUserManager();
  return instance;
}
