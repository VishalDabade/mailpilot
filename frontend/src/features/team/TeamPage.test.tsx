import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { AuthContext, permits, type AuthState, type SignedInUser } from '@/auth/AuthContext';
import { TeamPage } from './TeamPage';

const people = [
  { id: 'me', name: 'Olivia Owner', email: 'olivia@acme.test', status: 'ACTIVE', lastLoginAt: null, invitedAt: null, version: 0, mfaEnabled: true,
    roles: [{ id: 'a1', roleId: 'r-owner', roleCode: 'TENANT_OWNER', roleName: 'Owner', workspaceId: null, expiresAt: null }] },
  { id: 'p2', name: 'Ivan Invitee', email: 'ivan@acme.test', status: 'INVITED', lastLoginAt: null, invitedAt: '2026-12-05T10:00:00Z', version: 0,
    roles: [{ id: 'a2', roleId: 'r-viewer', roleCode: 'VIEWER', roleName: 'Viewer', workspaceId: null, expiresAt: null }] },
  { id: 'p3', name: 'Dana Disabled', email: 'dana@acme.test', status: 'DISABLED', lastLoginAt: null, invitedAt: null, version: 0, roles: [], mfaEnabled: true },
];

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
}

function renderAs(perms: string[]) {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = String(input);
    if (url.includes('/users')) return json({ data: people, meta: { page: 0, size: 25, totalElements: 3, totalPages: 1 } });
    if (url.includes('/roles')) return json({ data: [] });
    return json({ data: [] });
  });
  const user: SignedInUser = { id: 'me', name: 'Olivia', roles: ['TENANT_OWNER'], permissions: perms, permissionScopes: [], workspaceIds: [] };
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
        <TeamPage />
      </AuthContext.Provider>
    </AntApp>,
  );
}

describe('TeamPage', () => {
  it('shows the actions that fit each person to a manager', async () => {
    renderAs(['user.view', 'user.manage', 'role.view', 'role.manage', 'team.view']);
    const me = (await screen.findByText('olivia@acme.test')).closest('tr')!;
    const invited = screen.getByText('ivan@acme.test').closest('tr')!;
    const disabled = screen.getByText('dana@acme.test').closest('tr')!;

    expect(screen.getByText('Invite people')).toBeInTheDocument();
    expect(within(me).getByText('You')).toBeInTheDocument();
    expect(within(me).queryByText('Deactivate')).not.toBeInTheDocument();
    expect(within(invited).getByText('Resend')).toBeInTheDocument();
    expect(within(invited).getByText('Not joined yet')).toBeInTheDocument();
    expect(within(disabled).getByText('Activate')).toBeInTheDocument();
    // Two-step sign-in is switched off until the project end: no column, no reset action.
    expect(screen.queryByText('Reset two-step')).not.toBeInTheDocument();
    expect(screen.queryByText('Two-step')).not.toBeInTheDocument();
    expect(Array.from(document.querySelectorAll('[role="tab"]')).map((t) => t.textContent)).toEqual(['People', 'Roles', 'Teams']);
  }, 20000);

  it('is read-only for people who can only view', async () => {
    renderAs(['user.view']);
    expect(await screen.findByText('ivan@acme.test')).toBeInTheDocument();
    expect(screen.queryByText('Invite people')).not.toBeInTheDocument();
    expect(screen.queryByText('Resend')).not.toBeInTheDocument();
    expect(Array.from(document.querySelectorAll('[role="tab"]')).map((t) => t.textContent)).toEqual(['People']);
  }, 20000);
});
