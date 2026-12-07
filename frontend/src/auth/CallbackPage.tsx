import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { userManager } from './oidc';
import { safeReturnTo } from './returnTo';
import { SignInPage } from './SignInPage';

/** Finishes the authorization code + PKCE flow and returns to the page that asked for sign-in. */
export function CallbackPage() {
  const navigate = useNavigate();
  const [error, setError] = useState<string>();
  const done = useRef(false);

  useEffect(() => {
    if (done.current) return; // StrictMode runs effects twice; a code can be redeemed only once.
    done.current = true;
    userManager()
      .signinRedirectCallback()
      .then((user) => navigate(safeReturnTo((user.state as { returnTo?: string } | undefined)?.returnTo), { replace: true }))
      .catch(() => setError('Sign-in could not be completed. Please sign in again.'));
  }, [navigate]);

  if (error) return <SignInPage error={error} />;
  return <FullPageMessage title="Signing you in…" busy />;
}
