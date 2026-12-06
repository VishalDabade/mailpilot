import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { AuthContext, permits, type AuthState, type SignedInUser } from '@/auth/AuthContext';
import { PlatformAuditPage } from '@/features/platform/PlatformAuditPage';
import { AuditLogPage } from './AuditLogPage';
import { describeAction } from './actions';

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
}

const entries = [
  {
    id: 'e1',
    occurredAt: '2026-12-05T10:00:00Z',
    action: 'identity.user.roles_changed',
    category: 'PERMISSIONS',
    entityType: 'UserAccount',
    entityId: 'u9',
    actorId: 'u1',
    actorType: 'TENANT',
    actorName: 'Olivia Owner',
    ip: '10.0.0.7',
    userAgent: 'Firefox',
    changes: { roles: { from: 'VIEWER', to: 'ANALYST' } },
    tenantId: 't1',
    workspaceId: null,
    traceId: 'trace-1',
  },
  {
    id: 'e2',
    occurredAt: '2026-12-04T10:00:00Z',
    action: 'platform.tenant.suspended',
    category: 'COMPANY',
    entityType: 'Tenant',
    entityId: 't1',
    actorId: null,
    actorType: 'PLATFORM',
    actorName: 'MailPilot staff',
    ip: null,
    userAgent: null,
    changes: { status: 'SUSPENDED' },
    tenantId: 't1',
    workspaceId: null,
    traceId: null,
  },
];

function renderAs(perms: string[], node: React.ReactNode) {
  const fetchMock = vi
    .spyOn(globalThis, 'fetch')
    .mockImplementation(async () => json({ data: entries, meta: { totalElements: 2 } }));
  const user: SignedInUser = { id: 'me', name: 'Me', roles: [], permissions: perms, permissionScopes: [], workspaceIds: [] };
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
        <MemoryRouter>{node}</MemoryRouter>
      </AuthContext.Provider>
    </AntApp>,
  );
  return fetchMock;
}

const urls = (m: ReturnType<typeof renderAs>) => m.mock.calls.map((c) => String(c[0]));

describe('audit log', () => {
  it('names actions in plain language', () => {
    expect(describeAction('identity.user.roles_changed')).toBe("Changed a person's roles");
    expect(describeAction('billing.invoice.voided')).toBe('invoice voided');
  });

  it('is hidden without audit.view', () => {
    const fetchMock = renderAs(['user.view'], <AuditLogPage />);
    expect(screen.getByText("You don't have access to the audit log.")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("shows the company's activity, with MailPilot staff unnamed", async () => {
    renderAs(['audit.view'], <AuditLogPage />);
    expect(await screen.findByText("Changed a person's roles", {}, { timeout: 10000 })).toBeInTheDocument();
    expect(screen.getByText('Suspended the company')).toBeInTheDocument();
    expect(screen.getByText('MailPilot staff')).toBeInTheDocument();
    expect(screen.getByText('Roles and permissions')).toBeInTheDocument();
  }, 20000);

  it("narrows to one person's activity", async () => {
    const fetchMock = renderAs(['audit.view'], <AuditLogPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Olivia Owner' }, { timeout: 10000 }));
    expect(await screen.findByText('By Olivia Owner')).toBeInTheDocument();
    await waitFor(() => expect(urls(fetchMock).some((u) => u.includes('actorId=u1'))).toBe(true));
    expect(urls(fetchMock).every((u) => u.includes('/api/v1/audit/events'))).toBe(true);
  }, 20000);

  it('lets staff switch to platform-wide actions in the console', async () => {
    const fetchMock = renderAs(['platform.audit.view'], <PlatformAuditPage />);
    await screen.findByText("Changed a person's roles", {}, { timeout: 10000 });
    fireEvent.click(screen.getByText('Platform only (plans, staff, settings)'));
    await waitFor(() => expect(urls(fetchMock).some((u) => u.includes('platformOnly=true'))).toBe(true));
    expect(urls(fetchMock).every((u) => u.includes('/api/v1/audit/admin/events'))).toBe(true);
  }, 20000);
});
