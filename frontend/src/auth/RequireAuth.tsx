import type { ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { useAuth } from './AuthContext';
import { SignInPage } from './SignInPage';

/** Shows the app to signed-in people and the sign-in card to everyone else. */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { status } = useAuth();
  const [params] = useSearchParams();

  if (status === 'signedIn') return <>{children}</>;
  if (status === 'loading') return <FullPageMessage title="Signing you in…" busy />;
  return <SignInPage signedOut={params.has('signedOut')} />;
}
