import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { fail, mockApi, ok, renderPage, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { readUserQuery, validateInvite } from './accessForms';
import type { Role, UserDetail, UserSummary } from './api';
import { UserDetailPage } from './UserDetailPage';
import { UsersPage } from './UsersPage';

const ME = ADMIN_CLAIMS.sub;
const ALL_ACCESS = [
  'access.user.view',
  'access.user.update',
  'access.user.invite',
  'access.user.deactivate',
  'access.role.view',
  'audit.sign_in.view',
];
const VIEWER_ROLE = '0193f2c4-0000-7000-8000-0000000000e1';
const ADMIN_ROLE = '0193f2c4-0000-7000-8000-0000000000e2';
const OTHER_USER = '0193f2c4-0000-7000-8000-0000000000b1';

const roles: Role[] = [
  {
    id: ADMIN_ROLE,
    code: 'ADMIN',
    name: 'Admin',
    description: 'Everything except system administration',
    systemRole: true,
    permissions: { 'access.user.view': 'ALL' },
    userCount: 1,
    version: 0,
  },
  {
    id: VIEWER_ROLE,
    code: 'VIEWER',
    name: 'Viewer',
    description: 'Can look at everything outside administration, change nothing',
    systemRole: true,
    permissions: {},
    userCount: 4,
    version: 0,
  },
];

const summary = (over: Partial<UserSummary> = {}): UserSummary => ({
  id: OTHER_USER,
  email: 'asha@acme.com',
  name: 'Asha Rao',
  status: 'ACTIVE',
  locked: false,
  roles: [{ id: VIEWER_ROLE, code: 'VIEWER', name: 'Viewer' }],
  lastLoginAt: '2026-12-10T09:00:00Z',
  createdAt: '2026-12-01T09:00:00Z',
  ...over,
});

const detail = (over: Partial<UserDetail> = {}): UserDetail => ({
  ...summary(),
  lockedUntil: null,
  mustChangePassword: false,
  permissions: ['campaign.campaign.view'],
  permissionScopes: [],
  passwordChangedAt: '2026-12-02T09:00:00Z',
  updatedAt: '2026-12-10T09:00:00Z',
  version: 3,
  ...over,
});

const page = (total: number) => ({ page: 0, size: 20, totalElements: total, totalPages: 1 });

beforeEach(() => {
  desktopScreen();
  signIn({ ...ADMIN_CLAIMS, perms: ALL_ACCESS });
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('pure rules', () => {
  it('reads list state from the URL with safe fallbacks', () => {
    expect(
      readUserQuery(
        new URLSearchParams(
          `page=3&size=50&sort=email&dir=desc&status=INVITED&role=${VIEWER_ROLE}`,
        ),
      ),
    ).toEqual({
      page: 2,
      size: 50,
      q: undefined,
      status: 'INVITED',
      roleId: VIEWER_ROLE,
      sort: 'email',
      direction: 'desc',
    });
    const bad = readUserQuery(new URLSearchParams('page=-1&size=7&sort=password&status=X&role=1'));
    expect(bad).toMatchObject({ page: 0, size: 20, sort: 'name', direction: 'asc' });
    expect(bad.status).toBeUndefined();
    expect(bad.roleId).toBeUndefined();
  });

  it('mirrors the backend rules for invitations', () => {
    expect(validateInvite({ name: ' ', email: 'nope', roleIds: [] })).toEqual({
      name: expect.any(String),
      email: expect.any(String),
      roleIds: expect.any(String),
    });
    expect(validateInvite({ name: 'A', email: 'a@x.com', roleIds: ['1'] })).toEqual({});
  });
});

describe('UsersPage', () => {
  it('lists users and sends status and role filters to the server together', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/users': () => ok([summary()], page(1)),
      'GET /api/v1/identity/roles': () => ok(roles),
    });
    renderPage(<UsersPage />, `/team/users?status=ACTIVE&role=${VIEWER_ROLE}`, '/team/users');

    expect(await screen.findByRole('link', { name: 'Asha Rao' })).toBeInTheDocument();
    expect(screen.getByText('1–1 of 1 users')).toBeInTheDocument();
    const list = requests.find((r) => r.url.pathname === '/api/v1/identity/users');
    expect(list?.url.searchParams.getAll('filter')).toEqual([
      'status:eq:ACTIVE',
      `roleId:eq:${VIEWER_ROLE}`,
    ]);
    expect(list?.url.searchParams.get('sort')).toBe('name,asc');
  });

  it('does not ask for roles without permission to see them, and offers no invite', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['access.user.view'] });
    const requests = mockApi({ 'GET /api/v1/identity/users': () => ok([summary()], page(1)) });
    renderPage(<UsersPage />, '/team/users');

    expect(await screen.findByRole('link', { name: 'Asha Rao' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Invite user/ })).not.toBeInTheDocument();
    expect(requests.some((r) => r.url.pathname.endsWith('/roles'))).toBe(false);
  });

  it('shows an empty state with a way to clear filters', async () => {
    mockApi({
      'GET /api/v1/identity/users': () => ok([], page(0)),
      'GET /api/v1/identity/roles': () => ok(roles),
    });
    renderPage(<UsersPage />, '/team/users?q=zzz', '/team/users');
    expect(await screen.findByText('No users match these filters.')).toBeInTheDocument();
  });

  it('checks the invite form before sending, and maps EMAIL_TAKEN to the email field', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/users': () => ok([], page(0)),
      'GET /api/v1/identity/roles': () => ok(roles),
      'POST /api/v1/identity/invitations': () =>
        fail(409, 'EMAIL_TAKEN', 'This email address already has a MailPilot account'),
    });
    renderPage(<UsersPage />, '/team/users');
    const invite = await screen.findByRole('button', { name: /Invite user/ });
    await waitFor(() => expect(invite).toBeEnabled());
    fireEvent.click(invite);

    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Send invitation' }));
    expect(await within(dialog).findByText('Choose at least one role.')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST')).toBe(false);

    fireEvent.change(within(dialog).getByLabelText('Full name'), { target: { value: 'Asha' } });
    fireEvent.change(within(dialog).getByLabelText('Work email'), {
      target: { value: 'asha@acme.com' },
    });
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Roles' }));
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>('.ant-select-item-option[title="Viewer"]');
        if (!el) throw new Error('option not shown');
        return el;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Send invitation' }));

    expect(
      await within(dialog).findByText('This email address already has a MailPilot account.'),
    ).toBeInTheDocument();
    const sent = requests.find((r) => r.method === 'POST');
    expect(sent?.body).toEqual({ name: 'Asha', email: 'asha@acme.com', roleIds: [VIEWER_ROLE] });
  });

  it('shows the invitation link after inviting, ready to copy', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const link = 'http://localhost:9081/invite?token=abc123';
    mockApi({
      'GET /api/v1/identity/users': () => ok([], page(0)),
      'GET /api/v1/identity/roles': () => ok(roles),
      'POST /api/v1/identity/invitations': () =>
        ok({
          user: detail({ status: 'INVITED' }),
          invitationLink: link,
          linkExpiresAt: '2026-12-19T08:00:00Z',
        }),
    });
    renderPage(<UsersPage />, '/team/users');
    const invite = await screen.findByRole('button', { name: /Invite user/ });
    await waitFor(() => expect(invite).toBeEnabled());
    fireEvent.click(invite);
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('Full name'), { target: { value: 'Asha' } });
    fireEvent.change(within(dialog).getByLabelText('Work email'), {
      target: { value: 'asha@acme.com' },
    });
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Roles' }));
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>('.ant-select-item-option[title="Viewer"]');
        if (!el) throw new Error('option not shown');
        return el;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Send invitation' }));

    const shown = await screen.findByRole('textbox', { name: 'Invitation link' });
    expect(shown).toHaveValue(link);
    fireEvent.click(screen.getByRole('button', { name: /Copy link/ }));
    await waitFor(() => expect(writeText).toHaveBeenCalledWith(link));
  });
});

describe('UserDetailPage', () => {
  const routes = [
    { path: '/team/users/:id', element: <UserDetailPage /> },
    { path: '/team/users', element: <p>User list</p> },
  ];

  it('shows the account, roles, permissions and sign-in history', async () => {
    mockApi({
      [`GET /api/v1/identity/users/${OTHER_USER}`]: () => ok(detail()),
      [`GET /api/v1/identity/users/${OTHER_USER}/sign-ins`]: () =>
        ok(
          [
            {
              id: 's1',
              userId: OTHER_USER,
              occurredAt: '2026-12-10T09:00:00Z',
              outcome: 'SUCCESS',
              ip: '10.0.0.1',
              userAgent: 'Mozilla/5.0 (Windows NT 10.0) Chrome/130.0',
            },
          ],
          page(1),
        ),
    });
    renderRoutes(routes, `/team/users/${OTHER_USER}`);

    expect(await screen.findByRole('heading', { name: 'Asha Rao' })).toBeInTheDocument();
    expect(screen.getByText('campaign.campaign.view')).toBeInTheDocument();
    expect(await screen.findByText('Chrome on Windows')).toBeInTheDocument();
    expect(screen.getByText('Signed in')).toBeInTheDocument();
  });

  it('offers resend and cancel for an invited user; cancelling goes back to the list', async () => {
    const requests = mockApi({
      [`GET /api/v1/identity/users/${OTHER_USER}`]: () => ok(detail({ status: 'INVITED' })),
      [`GET /api/v1/identity/users/${OTHER_USER}/sign-ins`]: () => ok([], page(0)),
      [`DELETE /api/v1/identity/invitations/${OTHER_USER}`]: () => ({ status: 204 }),
    });
    renderRoutes(routes, `/team/users/${OTHER_USER}`);

    expect(await screen.findByRole('button', { name: /Resend invitation/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Deactivate/ })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Cancel invitation/ }));
    fireEvent.click(
      await screen.findByRole('button', { name: 'Cancel invitation', hidden: false }),
    );

    expect(await screen.findByText('User list')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'DELETE')).toBe(true);
  });

  it('makes a new invitation link to copy, without emailing', async () => {
    const link = 'http://localhost:9081/invite?token=copied';
    const requests = mockApi({
      [`GET /api/v1/identity/users/${OTHER_USER}`]: () => ok(detail({ status: 'INVITED' })),
      [`GET /api/v1/identity/users/${OTHER_USER}/sign-ins`]: () => ok([], page(0)),
      [`POST /api/v1/identity/invitations/${OTHER_USER}/link`]: () =>
        ok({
          user: detail({ status: 'INVITED' }),
          invitationLink: link,
          linkExpiresAt: '2026-12-19T08:00:00Z',
        }),
    });
    renderRoutes(routes, `/team/users/${OTHER_USER}`);

    fireEvent.click(await screen.findByRole('button', { name: /Copy invitation link/ }));
    expect(
      await screen.findByText(/Earlier links, also the emailed one, stop working/),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Make link' }));

    expect(await screen.findByRole('textbox', { name: 'Invitation link' })).toHaveValue(link);
    expect(screen.getByText(/Nothing was emailed/)).toBeInTheDocument();
    expect(requests.filter((r) => r.method === 'POST').map((r) => r.url.pathname)).toEqual([
      `/api/v1/identity/invitations/${OTHER_USER}/link`,
    ]);
  });

  it('does not let admins deactivate themselves', async () => {
    mockApi({
      [`GET /api/v1/identity/users/${ME}`]: () => ok(detail({ id: ME, name: 'Super Admin' })),
      [`GET /api/v1/identity/users/${ME}/sign-ins`]: () => ok([], page(0)),
    });
    renderRoutes(routes, `/team/users/${ME}`);

    expect(await screen.findByRole('button', { name: /Deactivate/ })).toBeDisabled();
    expect(screen.getByText('You')).toBeInTheDocument();
  });

  it('shows the server’s reason when deactivation is refused', async () => {
    mockApi({
      [`GET /api/v1/identity/users/${OTHER_USER}`]: () => ok(detail()),
      [`GET /api/v1/identity/users/${OTHER_USER}/sign-ins`]: () => ok([], page(0)),
      [`POST /api/v1/identity/users/${OTHER_USER}/deactivate`]: () =>
        fail(422, 'LAST_SUPER_ADMIN', 'This is the only active Super Admin'),
    });
    renderRoutes(routes, `/team/users/${OTHER_USER}`);

    fireEvent.click(await screen.findByRole('button', { name: /Deactivate/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Deactivate user' }));

    expect(
      await within(dialog).findByText('This is the only active Super Admin'),
    ).toBeInTheDocument();
  });
});
