import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { AuthContext, permits, type AuthState, type SignedInUser } from './AuthContext';
import { RequireAuth } from './RequireAuth';
import { safeReturnTo } from './returnTo';
import { toSignedInUser } from './claims';
import type { User } from 'oidc-client-ts';

const user: SignedInUser = {
  id: 'u1',
  name: 'Ana',
  roles: ['CAMPAIGN_MANAGER'],
  permissions: ['contact.view'],
  permissionScopes: ['campaign.send@WS:w1'],
  workspaceIds: ['w1'],
};

function renderWith(state: Partial<AuthState>, url = '/') {
  const value: AuthState = {
    status: 'loading',
    signIn: vi.fn().mockResolvedValue(undefined),
    signOut: vi.fn(),
    hasPermission: () => false,
    selectWorkspace: vi.fn(),
    ...state,
  };
  render(
    <MemoryRouter initialEntries={[url]}>
      <AuthContext.Provider value={value}>
        <RequireAuth>
          <p>secret page</p>
        </RequireAuth>
      </AuthContext.Provider>
    </MemoryRouter>,
  );
  return value;
}

describe('RequireAuth', () => {
  it('shows "Signing you in" while the session is checked', () => {
    const auth = renderWith({ status: 'loading' });
    expect(screen.queryByText('secret page')).not.toBeInTheDocument();
    expect(screen.getByText('Signing you in…')).toBeInTheDocument();
    expect(auth.signIn).not.toHaveBeenCalled();
  });

  it('shows the sign-in card when signed out and starts sign-in only on click', async () => {
    const auth = renderWith({ status: 'signedOut' });
    expect(screen.getByText('Sign in to MailPilot')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Create a company account' })).toHaveAttribute(
      'href',
      expect.stringMatching(/\/signup$/),
    );
    expect(auth.signIn).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(auth.signIn).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Redirecting…')).toBeInTheDocument();
  });

  it('says when sign-in cannot start', async () => {
    renderWith({ status: 'signedOut', signIn: vi.fn().mockRejectedValue(new Error('offline')) });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Could not start sign-in');
  });

  it('confirms sign-out after identity-service sends the person back', () => {
    renderWith({ status: 'signedOut' }, '/?signedOut');
    expect(screen.getByText('You have signed out.')).toBeInTheDocument();
  });

  it('shows the page when signed in', () => {
    renderWith({ status: 'signedIn', user });
    expect(screen.getByText('secret page')).toBeInTheDocument();
  });
});

describe('safeReturnTo', () => {
  it('keeps app paths and blocks open redirects', () => {
    expect(safeReturnTo('/workspaces?x=1')).toBe('/workspaces?x=1');
    expect(safeReturnTo('//evil.example')).toBe('/');
    expect(safeReturnTo('https://evil.example')).toBe('/');
    expect(safeReturnTo('/auth/callback')).toBe('/');
    expect(safeReturnTo(undefined)).toBe('/');
  });
});

describe('permits', () => {
  it('matches tenant-wide and scoped permissions like the server', () => {
    expect(permits(user, 'contact.view')).toBe(true);
    expect(permits(user, 'campaign.send')).toBe(true);
    expect(permits(user, 'campaign.approve')).toBe(false);
    expect(permits(undefined, 'contact.view')).toBe(false);
  });
});

describe('toSignedInUser', () => {
  it('reads the claim contract from the access token', () => {
    const payload = { sub: 'u9', name: 'Bé', tenant_id: 't1', roles: ['VIEWER'], perms: ['org.view'], perm_scopes: [], ws: ['w9'] };
    const b64 = btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(payload))))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
    const signedIn = toSignedInUser({ access_token: `h.${b64}.s`, profile: { email: 'b@x.io' } } as unknown as User);
    expect(signedIn).toEqual({
      id: 'u9',
      name: 'Bé',
      email: 'b@x.io',
      tenantId: 't1',
      roles: ['VIEWER'],
      permissions: ['org.view'],
      permissionScopes: [],
      workspaceIds: ['w9'],
    });
  });
});
