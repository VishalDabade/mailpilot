import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { areaOf, PLATFORM_ROOT, userManager } from './oidc';
import { safeReturnTo } from './returnTo';
import { SignInPage } from './SignInPage';

/** Finishes the authorization code + PKCE flow and returns to the page that asked for sign-in. */
export function CallbackPage() {
  const navigate = useNavigate();
  const [error, setError] = useState<string>();
  const [wrongApp, setWrongApp] = useState(false);
  const done = useRef(false);

  useEffect(() => {
    if (done.current) return; // StrictMode runs effects twice; a code can be redeemed only once.
    done.current = true;
    userManager()
      .signinRedirectCallback()
      .then((user) => navigate(safeReturnTo((user.state as { returnTo?: string } | undefined)?.returnTo), { replace: true }))
      .catch((e: unknown) => {
        // identity-service refuses staff accounts in the company app and company accounts in the console.
        const description = (e as { error_description?: string } | undefined)?.error_description ?? '';
        if (description.includes('cannot sign in to this application')) {
          // One sign-in for everyone: send the person on to the app that fits their account. The
          // identity-service session is already open, so "?welcome" signs them in there without a
          // second password prompt. The message below shows only if the browser does not move on.
          window.location.replace((areaOf() === 'platform' ? '/' : PLATFORM_ROOT) + '?welcome');
          setWrongApp(true);
          setError(
            areaOf() === 'platform'
              ? 'This is a company account. Company people use the MailPilot app.'
              : 'This is a MailPilot staff account. Staff use the platform console.',
          );
          return;
        }
        setError('Sign-in could not be completed. Please sign in again.');
      });
  }, [navigate]);

  if (error) {
    const other = areaOf() === 'platform' ? '/' : PLATFORM_ROOT;
    return (
      <SignInPage
        error={error}
        action={
          wrongApp ? (
            <a href={other}>{areaOf() === 'platform' ? 'Open the MailPilot app' : 'Open the platform console'}</a>
          ) : undefined
        }
      />
    );
  }
  return <FullPageMessage title="Signing you in…" busy />;
}
