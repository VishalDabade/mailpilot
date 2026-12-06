import { createContext, useContext } from 'react';

export interface SignedInUser {
  id: string;
  name: string;
  email?: string;
  tenantId?: string;
  roles: string[];
  permissions: string[];
  permissionScopes: string[];
  workspaceIds: string[];
}

export type AuthStatus = 'loading' | 'signedIn' | 'signedOut';

export interface AuthState {
  status: AuthStatus;
  user?: SignedInUser;
  /** Workspace sent as X-Workspace-Id; one of the user's `ws` claim. */
  workspaceId?: string;
  selectWorkspace: (workspaceId: string) => void;
  signIn: (returnTo?: string) => Promise<void>;
  signOut: () => Promise<void>;
  /** UI hint only: the backend checks every permission again (plan 9.3). */
  hasPermission: (permission: string) => boolean;
}

export const AuthContext = createContext<AuthState | undefined>(undefined);

export function useAuth(): AuthState {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth must be used inside <AuthProvider>');
  return auth;
}

/** Same rule as MailPilotPrincipal.hasPermission on the server. */
export function permits(user: SignedInUser | undefined, permission: string): boolean {
  if (!user) return false;
  if (user.permissions.includes(permission)) return true;
  return user.permissionScopes.some((s) => s.startsWith(permission + '@'));
}
