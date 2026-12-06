import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { config } from '@/shared/config';

export const CALLBACK_PATH = '/auth/callback';
export const SILENT_RENEW_PATH = '/auth/silent-renew';

/** The platform console (D-11): own client, own callback, under /platform. */
export const PLATFORM_ROOT = '/platform';
export const PLATFORM_CALLBACK_PATH = PLATFORM_ROOT + CALLBACK_PATH;
export const PLATFORM_SILENT_RENEW_PATH = PLATFORM_ROOT + SILENT_RENEW_PATH;

export type AuthArea = 'tenant' | 'platform';

/** Which app the page belongs to; fixed for the life of the page. */
export function areaOf(pathname: string = window.location.pathname): AuthArea {
  return pathname === PLATFORM_ROOT || pathname.startsWith(PLATFORM_ROOT + '/') ? 'platform' : 'tenant';
}

export const areaRoot = (area: AuthArea) => (area === 'platform' ? PLATFORM_ROOT : '/');
export const callbackPath = (area: AuthArea) => (area === 'platform' ? PLATFORM_CALLBACK_PATH : CALLBACK_PATH);
export const isSilentRenewPath = (pathname: string) =>
  pathname === SILENT_RENEW_PATH || pathname === PLATFORM_SILENT_RENEW_PATH;

/**
 * OIDC client for identity-service (plan 9.1): authorization code + PKCE, tokens kept in memory
 * only (never localStorage), silent renewal in a hidden iframe. Only the short-lived PKCE/state
 * record uses sessionStorage, so it survives the redirect to the login page.
 */
export function createUserManager(origin: string = window.location.origin, area: AuthArea = 'tenant'): UserManager {
  const root = area === 'platform' ? PLATFORM_ROOT : '';
  return new UserManager({
    authority: config.identityUrl,
    client_id: area === 'platform' ? config.adminClientId : config.clientId,
    redirect_uri: origin + root + CALLBACK_PATH,
    silent_redirect_uri: origin + root + SILENT_RENEW_PATH,
    post_logout_redirect_uri: origin + (area === 'platform' ? PLATFORM_ROOT : '/') + '?signedOut',
    response_type: 'code',
    scope: config.scopes,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    stateStore: new WebStorageStateStore({ store: window.sessionStorage, prefix: `oidc.${area}.` }),
    automaticSilentRenew: true,
    silentRequestTimeoutInSeconds: 8,
    monitorSession: false,
    loadUserInfo: false,
  });
}

let instance: UserManager | undefined;

/** The page's client: the tenant app's or, under /platform, the console's. */
export function userManager(): UserManager {
  instance ??= createUserManager(window.location.origin, areaOf());
  return instance;
}
