import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { AuthContext, permits, type AuthState, type SignedInUser } from '@/auth/AuthContext';
import { WorkspacesPage } from './WorkspacesPage';

const workspaces = [
  { id: 'w1', name: 'Main workspace', slug: 'main', defaultWorkspace: true, timeZone: 'Asia/Kolkata', locale: 'en', version: 0 },
  { id: 'w2', name: 'Mumbai Store', slug: 'mumbai-store', defaultWorkspace: false, timeZone: 'Asia/Kolkata', locale: 'en', version: 0 },
];

function renderAs(perms: string[]) {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(JSON.stringify({ data: workspaces }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
  );
  const user: SignedInUser = { id: 'u', name: 'U', roles: [], permissions: perms, permissionScopes: [], workspaceIds: ['w1', 'w2'] };
  const auth: AuthState = {
    status: 'signedIn',
    user,
    signIn: vi.fn(),
    signOut: vi.fn(),
    selectWorkspace: vi.fn(),
    hasPermission: (p) => permits(user, p),
  };
  render(
    <AntApp>
      <AuthContext.Provider value={auth}>
        <WorkspacesPage />
      </AuthContext.Provider>
    </AntApp>,
  );
}

describe('WorkspacesPage', () => {
  it('lets managers edit and delete, but never delete the default workspace', async () => {
    renderAs(['workspace.view', 'workspace.manage']);
    const main = (await screen.findByText('Main workspace')).closest('tr')!;
    const store = screen.getByText('Mumbai Store').closest('tr')!;
    expect(within(main).getByText('Default')).toBeInTheDocument();
    expect(within(main).queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
    expect(within(store).getByRole('button', { name: 'Delete' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'New workspace' })).toBeInTheDocument();
  });

  it('is read-only without workspace.manage', async () => {
    renderAs(['workspace.view']);
    expect(await screen.findByText('Mumbai Store')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'New workspace' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument();
  });
});
