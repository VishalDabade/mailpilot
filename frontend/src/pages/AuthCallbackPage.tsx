import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { completeLogin, LoginError } from '@/shared/auth/oidc';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { SignInPage } from './SignInPage';

/** identity-service redirects here with ?code=…&state=… after sign-in. */
export function AuthCallbackPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    completeLogin(location.search)
      .then((returnTo) => {
        if (active) navigate(returnTo, { replace: true });
      })
      .catch((err: unknown) => {
        if (active) {
          setError(err instanceof LoginError ? err.message : 'Sign-in failed. Please try again.');
        }
      });
    return () => {
      active = false;
    };
  }, [location.search, navigate]);

  if (error) return <SignInPage error={error} />;
  return <FullPageMessage title="Signing you in…" busy />;
}
