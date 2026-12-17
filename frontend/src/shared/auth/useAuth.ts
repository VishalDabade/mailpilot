import { createContext, useContext } from 'react';
import type { MailPilotUser } from './session';

export interface AuthContextValue {
  user: MailPilotUser | null;
  /** True after a 401 or when the token's lifetime ends; the user must sign in again. */
  expired: boolean;
  login: (returnTo?: string) => Promise<void>;
  logout: () => void;
  /** UI gating only (ADR 0009 `perms`); the backend checks every request itself. */
  hasPermission: (...anyOf: string[]) => boolean;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>');
  return ctx;
}
