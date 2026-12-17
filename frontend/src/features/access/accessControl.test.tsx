import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession, type MailPilotUser } from '@/shared/auth/session';
import { fail, mockApi, ok, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { Permission, Role, UserAccess, UserDetail } from './api';
import { PermissionsPage } from './PermissionsPage';
import { groupCatalog, mayGive } from './accessRules';
import { RoleDetailPage } from './RoleDetailPage';
import { RolesPage } from './RolesPage';
import { SecurityLogPage } from './SecurityLogPage';
import { UserDetailPage } from './UserDetailPage';

const EVERYTHING = [
  'access.user.view',
  'access.user.update',
  'access.role.view',
  'access.role.create',
  'access.role.update',
  'access.role.delete',
  'access.role.assign',
  'access.user_permission.view',
  'access.user_permission.assign',
  'access.permission.view',
  'access.permission.update',
  'audit.sign_in.view',
  'audit.access.view',
];
/** An Admin: everything except system.* */
const ADMIN = { ...ADMIN_CLAIMS, roles: ['ADMIN'], perms: EVERYTHING };

const perm = (code: string, name: string, over: Partial<Permission> = {}): Permission => {
  const [module = '', submodule = '', action = ''] = code.split('.');
  return {
    code,
    module,
    submodule,
    action,
    name,
    description: `${name}.`,
    ownScope: false,
    status: 'ACTIVE',
    locked: module === 'access',
    updatedAt: null,
    ...over,
  };
};

const CATALOG: Permission[] = [
  perm('access.user.view', 'View users'),
  perm('access.user.invite', 'Invite users'),
  perm('access.role.view', 'View roles'),
  perm('audit.sign_in.view', 'View sign-in history'),
  perm('system.monitoring.view', 'View system health'),
];

const CUSTOM_ID = '0193f2c4-0000-7000-8000-0000000000c1';
const VIEWER_ID = '0193f2c4-0000-7000-8000-0000000000e1';
const USER_ID = '0193f2c4-0000-7000-8000-0000000000b1';

const role = (over: Partial<Role> = {}): Role => ({
  id: CUSTOM_ID,
  code: 'AUDITORS',
  name: 'Auditors',
  description: 'Look at history',
  systemRole: false,
  permissions: { 'access.user.view': 'ALL' },
  userCount: 2,
  version: 4,
  ...over,
});

const VIEWER = role({
  id: VIEWER_ID,
  code: 'VIEWER',
  name: 'Viewer',
  systemRole: true,
  permissions: {},
  userCount: 5,
  version: 0,
});

const routes = [
  { path: '/team/roles', element: <RolesPage /> },
  { path: '/team/roles/:id', element: <RoleDetailPage /> },
];

beforeEach(() => {
  desktopScreen();
  signIn(ADMIN);
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('rules shown in the UI', () => {
  const user = (over: Partial<MailPilotUser>): MailPilotUser => ({
    id: 'u',
    name: 'U',
    roles: [],
    permissions: [],
    permissionScopes: [],
    ...over,
  });

  it('lets people give only what they have, as the backend does', () => {
    const admin = user({
      permissions: ['access.user.view', 'audience.contact.view'],
      permissionScopes: ['audience.contact.view@OWN'],
    });
    expect(mayGive(admin, 'access.user.view', 'ALL')).toBe(true);
    expect(mayGive(admin, 'system.monitoring.view', 'ALL')).toBe(false);
    expect(mayGive(admin, 'audience.contact.view', 'OWN')).toBe(true);
    expect(mayGive(admin, 'audience.contact.view', 'ALL')).toBe(false);
    expect(mayGive(user({ roles: ['SUPER_ADMIN'] }), 'system.monitoring.view', 'ALL')).toBe(true);
    expect(mayGive(null, 'access.user.view', 'ALL')).toBe(false);
  });

  it('groups the catalog by module with its own action columns', () => {
    const groups = groupCatalog(CATALOG);
    expect(groups.map((g) => g.module)).toEqual(['access', 'audit', 'system']);
    expect(groups[0]?.actions).toEqual(['view', 'invite']);
    expect(groups[0]?.areas.map((a) => a.submodule)).toEqual(['user', 'role']);
  });
});

describe('roles', () => {
  it('lists default and custom roles and offers a new one', async () => {
    mockApi({ 'GET /api/v1/identity/roles': () => ok([VIEWER, role()]) });
    renderRoutes(routes, '/team/roles');

    expect(await screen.findByRole('link', { name: 'Auditors' })).toBeInTheDocument();
    expect(screen.getByText('Default')).toBeInTheDocument();
    expect(screen.getByText('Custom')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /New role/ })).toBeInTheDocument();
  });

  it('shows a default role read-only, with a way to copy it', async () => {
    mockApi({
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
      [`GET /api/v1/identity/roles/${VIEWER_ID}`]: () => ok(VIEWER),
    });
    renderRoutes(routes, `/team/roles/${VIEWER_ID}`);

    expect(await screen.findByText(/Default roles follow MailPilot/)).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'View users' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: /Save/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Delete/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Copy/ })).toBeInTheDocument();
  });

  it('saves a custom role with its version; permissions one does not hold stay locked', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
      [`GET /api/v1/identity/roles/${CUSTOM_ID}`]: () => ok(role()),
      [`PUT /api/v1/identity/roles/${CUSTOM_ID}`]: () =>
        ok(role({ permissions: { 'access.user.view': 'ALL', 'audit.sign_in.view': 'ALL' } })),
    });
    renderRoutes(routes, `/team/roles/${CUSTOM_ID}`);

    const save = await screen.findByRole('button', { name: /Save/ });
    expect(save).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: 'View system health' })).toBeDisabled();

    fireEvent.click(screen.getByRole('checkbox', { name: 'View sign-in history' }));
    expect(save).toBeEnabled();
    fireEvent.click(save);

    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true));
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      name: 'Auditors',
      description: 'Look at history',
      permissions: { 'access.user.view': 'ALL', 'audit.sign_in.view': 'ALL' },
      version: 4,
    });
  });

  it('starts a copy and goes to the new role once created', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
      [`GET /api/v1/identity/roles/${CUSTOM_ID}`]: () => ok(role()),
      'POST /api/v1/identity/roles': () =>
        ok(role({ id: 'new-id', name: 'Copy of Auditors', userCount: 0 })),
      'GET /api/v1/identity/roles/new-id': () =>
        ok(role({ id: 'new-id', name: 'Copy of Auditors', userCount: 0 })),
    });
    renderRoutes(routes, `/team/roles/new?copy=${CUSTOM_ID}`);

    expect(await screen.findByDisplayValue('Copy of Auditors')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Create role/ }));

    expect(await screen.findByRole('heading', { name: 'Copy of Auditors' })).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toMatchObject({
      name: 'Copy of Auditors',
      permissions: { 'access.user.view': 'ALL' },
    });
  });

  it('explains why a role somebody holds cannot be deleted', async () => {
    mockApi({
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
      [`GET /api/v1/identity/roles/${CUSTOM_ID}`]: () => ok(role()),
      [`DELETE /api/v1/identity/roles/${CUSTOM_ID}`]: () =>
        fail(
          409,
          'ROLE_IN_USE',
          '2 user(s) hold this role (Asha, Ravi); give them another role first',
        ),
    });
    renderRoutes(routes, `/team/roles/${CUSTOM_ID}`);

    fireEvent.click(await screen.findByRole('button', { name: /Delete/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete role' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Asha, Ravi');
  });
});

describe('permission catalog', () => {
  it('asks before switching a permission off for everyone', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
      'PUT /api/v1/identity/permissions/audit.sign_in.view/status': () =>
        ok({ ...CATALOG[3], status: 'INACTIVE' }),
    });
    renderRoutes([{ path: '/', element: <PermissionsPage /> }], '/');

    const locked = await screen.findByRole('switch', { name: 'View users switched on' });
    expect(locked).toBeDisabled();

    fireEvent.click(screen.getByRole('switch', { name: 'View sign-in history switched on' }));
    const dialog = await screen.findByRole('dialog');
    expect(requests.some((r) => r.method === 'PUT')).toBe(false);
    fireEvent.click(within(dialog).getByRole('button', { name: 'Switch off' }));

    await waitFor(() =>
      expect(
        screen.getByRole('switch', { name: 'View sign-in history switched on' }),
      ).not.toBeChecked(),
    );
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({ status: 'INACTIVE' });
    expect(screen.getByText('1 switched off')).toBeInTheDocument();
  });
});

describe('a user’s access', () => {
  const detail: UserDetail = {
    id: USER_ID,
    email: 'asha@acme.com',
    name: 'Asha Rao',
    status: 'ACTIVE',
    locked: false,
    roles: [{ id: VIEWER_ID, code: 'VIEWER', name: 'Viewer' }],
    lastLoginAt: null,
    createdAt: '2026-12-01T09:00:00Z',
    lockedUntil: null,
    mustChangePassword: false,
    permissions: ['access.user.view'],
    permissionScopes: [],
    passwordChangedAt: null,
    updatedAt: '2026-12-10T09:00:00Z',
    version: 7,
  };
  const access: UserAccess = {
    userId: USER_ID,
    version: 7,
    roles: detail.roles,
    overrides: [
      {
        permission: 'access.user.view',
        effect: 'GRANT',
        scope: 'ALL',
        grantedBy: ADMIN.sub,
        grantedByName: 'Super Admin',
        grantedAt: '2026-12-10T09:00:00Z',
      },
    ],
    effective: { 'access.user.view': 'ALL' },
  };
  const base = {
    [`GET /api/v1/identity/users/${USER_ID}`]: () => ok(detail),
    [`GET /api/v1/identity/users/${USER_ID}/permissions`]: () => ok(access),
    [`GET /api/v1/identity/users/${USER_ID}/sign-ins`]: () =>
      ok([], { page: 0, size: 10, totalElements: 0, totalPages: 0 }),
    'GET /api/v1/identity/permissions': () => ok(CATALOG),
    'GET /api/v1/identity/roles': () => ok([VIEWER, role()]),
  };
  const userRoutes = [{ path: '/team/users/:id', element: <UserDetailPage /> }];

  it('shows the exceptions and changes the roles with the user’s version', async () => {
    const requests = mockApi({
      ...base,
      [`PUT /api/v1/identity/users/${USER_ID}/roles`]: () => ok(access),
    });
    renderRoutes(userRoutes, `/team/users/${USER_ID}`);

    expect(await screen.findByText('Allowed')).toBeInTheDocument();
    expect(screen.getByText(/Super Admin ·/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Change roles' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Roles' }));
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>('.ant-select-item-option[title="Auditors"]');
        if (!el) throw new Error('option not shown');
        return el;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save roles' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 7,
      roleIds: [VIEWER_ID, CUSTOM_ID],
    });
  });

  it('adds a refusal as an exception', async () => {
    const requests = mockApi({
      ...base,
      [`PUT /api/v1/identity/users/${USER_ID}/permissions`]: () => ok(access),
    });
    renderRoutes(userRoutes, `/team/users/${USER_ID}`);

    const edit = await screen.findByRole('button', { name: 'Edit exceptions' });
    await waitFor(() => expect(edit).toBeEnabled());
    fireEvent.click(edit);
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: /Add exception/ }));
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Permission 2' }));
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>(
          '.ant-select-item-option[title^="Team & roles: Invite users"]',
        );
        if (!el) throw new Error('option not shown');
        return el;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save exceptions' }));

    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true));
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 7,
      overrides: [
        { permission: 'access.user.view', effect: 'GRANT', scope: 'ALL' },
        { permission: 'access.user.invite', effect: 'DENY' },
      ],
    });
  });

  it('does not let admins change their own access', async () => {
    mockApi({
      [`GET /api/v1/identity/users/${ADMIN.sub}`]: () => ok({ ...detail, id: ADMIN.sub }),
      [`GET /api/v1/identity/users/${ADMIN.sub}/permissions`]: () =>
        ok({ ...access, userId: ADMIN.sub }),
      [`GET /api/v1/identity/users/${ADMIN.sub}/sign-ins`]: () =>
        ok([], { page: 0, size: 10, totalElements: 0, totalPages: 0 }),
      'GET /api/v1/identity/permissions': () => ok(CATALOG),
    });
    renderRoutes(userRoutes, `/team/users/${ADMIN.sub}`);

    expect(await screen.findByRole('button', { name: 'Change roles' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Edit exceptions' })).toBeDisabled();
  });
});

describe('security log', () => {
  it('shows refused requests with who and what was needed', async () => {
    const requests = mockApi({
      'GET /api/v1/identity/access-events': () =>
        ok(
          [
            {
              id: 'e1',
              occurredAt: '2026-12-14T09:00:00Z',
              userId: USER_ID,
              userName: 'Asha Rao',
              userEmail: 'asha@acme.com',
              method: 'POST',
              path: '/api/v1/identity/roles',
              permission: 'access.role.create',
              outcome: 'DENIED',
              ip: '10.0.0.1',
            },
          ],
          { page: 0, size: 20, totalElements: 1, totalPages: 1 },
        ),
    });
    renderRoutes([{ path: '/', element: <SecurityLogPage /> }], '/?tab=refused');

    expect(await screen.findByRole('link', { name: 'Asha Rao' })).toBeInTheDocument();
    expect(screen.getByText('POST /api/v1/identity/roles')).toBeInTheDocument();
    expect(screen.getByText('No permission')).toBeInTheDocument();
    expect(requests[0]?.url.pathname).toBe('/api/v1/identity/access-events');
  });

  it('shows only the tabs the person may see', async () => {
    signIn({ ...ADMIN, perms: ['audit.sign_in.view'] });
    mockApi({
      'GET /api/v1/identity/sign-ins': () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
    });
    renderRoutes([{ path: '/', element: <SecurityLogPage /> }], '/');

    expect(await screen.findByRole('tab', { name: 'Sign-ins' })).toBeInTheDocument();
    expect(screen.queryByRole('tab', { name: 'Refused requests' })).not.toBeInTheDocument();
  });
});
