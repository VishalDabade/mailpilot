import { createContext, useContext } from 'react';

export interface SignedInUser {
  id: string;
  name: string;
  email?: string;
  /** Company of the account; absent for MailPilot staff. */
  tenantId?: string;
  /** TENANT (company account) or PLATFORM (MailPilot staff). */
  userType: string;
}

export type AuthStatus = 'loading' | 'signedIn' | 'signedOut';

export interface AuthState {
  status: AuthStatus;
  user?: SignedInUser;
  signIn: (returnTo?: string) => Promise<void>;
  signOut: () => Promise<void>;
}

export const AuthContext = createContext<AuthState | undefined>(undefined);

export function useAuth(): AuthState {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth must be used inside <AuthProvider>');
  return auth;
}
