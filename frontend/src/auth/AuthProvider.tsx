import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { User, UserManager } from 'oidc-client-ts';
import { AuthContext, type AuthState, type AuthStatus, type SignedInUser } from './AuthContext';
import { toSignedInUser } from './claims';
import { CALLBACK_PATH, userManager } from './oidc';
import { clearSignedIn, markSignedIn, wasSignedIn } from './session';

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
    const onLoaded = (u: User) => apply(u);
    const onGone = () => apply(null);
    manager.events.addUserLoaded(onLoaded);
    manager.events.addUserUnloaded(onGone);
    manager.events.addSilentRenewError(onGone);

    if (window.location.pathname !== CALLBACK_PATH) {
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

  const value = useMemo<AuthState>(
    () => ({
      status,
      user,
      signIn: (returnTo = window.location.pathname + window.location.search) =>
        manager.signinRedirect({ state: { returnTo } }),
      signOut: async () => {
        const idToken = oidcUser.current?.id_token;
        clearSignedIn();
        await manager.removeUser();
        await manager.signoutRedirect({ id_token_hint: idToken });
      },
    }),
    [status, user, manager],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
