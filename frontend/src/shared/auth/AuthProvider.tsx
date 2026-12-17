import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { onUnauthorized } from '@/shared/api/client';
import { logout as oidcLogout, startLogin } from './oidc';
import { needsRenewal, RENEW_BEFORE_MS, RenewError, renewSession } from './renew';
import { getSession, onSessionChange, peekSession, type MailPilotUser } from './session';
import { AuthContext } from './useAuth';

function currentPath(): string {
  return `${window.location.pathname}${window.location.search}${window.location.hash}`;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<MailPilotUser | null>(() => getSession()?.user ?? null);
  const [expired, setExpired] = useState(false);

  useEffect(
    () =>
      onSessionChange((s) => {
        setUser(s?.user ?? null);
        if (s) setExpired(false);
      }),
    [],
  );

  useEffect(
    () =>
      onUnauthorized(() => {
        if (peekSession()) setExpired(true);
      }),
    [],
  );

  // Keep the token fresh while the person uses the app. Renewal needs activity since the token was
  // issued, so an unattended screen does not keep the sign-in session alive (8 h idle, ACC-002).
  // Coming back later renews on the first click, key or request (client.ts).
  useEffect(() => {
    if (!user) return undefined;
    let activeSince = false;
    let retryAt = 0;
    const renew = () => {
      if (Date.now() < retryAt || !needsRenewal()) return;
      retryAt = Date.now() + 30_000; // after a failure, not on every key press
      renewSession().catch((err: unknown) => {
        if (err instanceof RenewError && err.kind === 'signedOut' && peekSession())
          setExpired(true);
      });
    };
    const onActivity = () => {
      activeSince = true;
      renew();
    };
    const onVisible = () => {
      if (document.visibilityState === 'visible') onActivity();
    };
    const session = peekSession();
    const timer = window.setTimeout(
      () => {
        if (activeSince) renew();
      },
      Math.max(0, (session?.expiresAt ?? 0) - Date.now() - RENEW_BEFORE_MS + 1_000),
    );
    window.addEventListener('pointerdown', onActivity);
    window.addEventListener('keydown', onActivity);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener('pointerdown', onActivity);
      window.removeEventListener('keydown', onActivity);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [user]);

  const login = useCallback((returnTo?: string) => startLogin(returnTo ?? currentPath()), []);
  const logout = useCallback(() => oidcLogout(), []);
  const hasPermission = useCallback(
    (...anyOf: string[]) =>
      anyOf.length === 0 || anyOf.some((p) => user?.permissions.includes(p) ?? false),
    [user],
  );

  const value = useMemo(
    () => ({ user, expired, login, logout, hasPermission }),
    [user, expired, login, logout, hasPermission],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
