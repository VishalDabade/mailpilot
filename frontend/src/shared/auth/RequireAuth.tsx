import { useEffect, useState, type ReactNode } from 'react';
import { useLocation } from 'react-router-dom';
import { SignInPage } from '@/pages/SignInPage';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { useAuth } from './useAuth';
import { wasSignedIn } from './session';

/**
 * Shows the app only to a signed-in user. It signs the user in without asking for a password when
 * identity-service already has their session:
 * - after a page reload (tokens are in memory only);
 * - right after they set their password from an invitation (identity-service sends them to
 *   `/?welcome=1`, already signed in there).
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { user, login } = useAuth();
  const location = useLocation();
  const [silent] = useState(
    () => !user && (wasSignedIn() || new URLSearchParams(location.search).has('welcome')),
  );
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!user && silent) {
      login(`${location.pathname}${location.search}${location.hash}`).catch(() => setFailed(true));
    }
    // Run once on entry; later navigation happens while signed in.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  if (user) return <>{children}</>;
  if (silent && !failed) return <FullPageMessage title="Signing you in…" busy />;
  return <SignInPage />;
}
