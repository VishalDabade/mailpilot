import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { User, UserManager } from 'oidc-client-ts';
import { setAccessTokenProvider, setWorkspaceProvider } from '@/shared/api/client';
import { AuthContext, permits, type AuthState, type AuthStatus, type SignedInUser } from './AuthContext';
import { toSignedInUser } from './claims';
import { areaOf, areaRoot, callbackPath, userManager } from './oidc';
import { clearSignedIn, markSignedIn, wasSignedIn } from './session';

const WORKSPACE_KEY = 'mp.workspace';

/**
 * Sign-in state for the app. After a page reload it tries a silent sign-in (tokens live only in
 * memory; the identity-service session may still be valid). First visits go to the sign-in card.
 */
export function AuthProvider({ children, manager = userManager() }: { children: ReactNode; manager?: UserManager }) {
  const [status, setStatus] = useState<AuthStatus>('loading');
  const [user, setUser] = useState<SignedInUser>();
  const oidcUser = useRef<User | null>(null);

  const apply = useCallback((u: User | null) => {
    oidcUser.current = u && !u.expired ? u : null;
    const signedIn = oidcUser.current ? toSignedInUser(oidcUser.current) : undefined;
    if (signedIn) markSignedIn();
    else clearSignedIn();
    setUser(signedIn);
    setStatus(signedIn ? 'signedIn' : 'signedOut');
  }, []);

  useEffect(() => {
    setAccessTokenProvider(async () => oidcUser.current?.access_token ?? null);
    const onLoaded = (u: User) => apply(u);
    const onGone = () => apply(null);
    manager.events.addUserLoaded(onLoaded);
    manager.events.addUserUnloaded(onGone);
    manager.events.addSilentRenewError(onGone);

    const welcome = new URLSearchParams(window.location.search).has('welcome');
    const area = areaOf();
    const onCallback = window.location.pathname === callbackPath(area);
    if (!onCallback && welcome) {
      // Just accepted an invitation: identity-service already signed the person in, so the redirect
      // comes straight back with tokens and no second login form.
      manager
        .getUser()
        .then((u) => (u ? apply(u) : manager.signinRedirect({ state: { returnTo: areaRoot(area) } })))
        .catch(() => apply(null));
    } else if (!onCallback) {
      manager
        .getUser()
        // Silent sign-in only for people who were signed in in this tab (e.g. a page reload).
        .then((u) => u ?? (wasSignedIn() ? manager.signinSilent() : null))
        .then((u) => apply(u ?? null))
        .catch(() => apply(null));
    }
    return () => {
      manager.events.removeUserLoaded(onLoaded);
      manager.events.removeUserUnloaded(onGone);
      manager.events.removeSilentRenewError(onGone);
    };
  }, [manager, apply]);

  const [chosenWorkspace, setChosenWorkspace] = useState<string | null>(() => sessionStorage.getItem(WORKSPACE_KEY));
  const workspaceId =
    chosenWorkspace && user?.workspaceIds.includes(chosenWorkspace) ? chosenWorkspace : user?.workspaceIds[0];
  const selectWorkspace = useCallback((id: string) => {
    sessionStorage.setItem(WORKSPACE_KEY, id);
    setChosenWorkspace(id);
  }, []);
  useEffect(() => {
    setWorkspaceProvider(() => workspaceId ?? null);
  }, [workspaceId]);

  const value = useMemo<AuthState>(
    () => ({
      status,
      user,
      workspaceId,
      selectWorkspace,
      signIn: (returnTo = window.location.pathname + window.location.search) =>
        manager.signinRedirect({ state: { returnTo } }),
      signOut: async () => {
        const idToken = oidcUser.current?.id_token;
        clearSignedIn();
        await manager.removeUser();
        await manager.signoutRedirect({ id_token_hint: idToken });
      },
      hasPermission: (permission: string) => permits(user, permission),
    }),
    [status, user, workspaceId, selectWorkspace, manager],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
