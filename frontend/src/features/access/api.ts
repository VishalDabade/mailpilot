/**
 * identity-service: users, invitations, roles, sessions and sign-ins (F-02), custom roles, user
 * exceptions, the permission catalog and the security log (F-03). Types mirror the API.
 */
import { api } from '@/shared/api/client';

export type UserStatus = 'INVITED' | 'ACTIVE' | 'DISABLED';
export const USER_STATUSES: UserStatus[] = ['INVITED', 'ACTIVE', 'DISABLED'];

export interface RoleRef {
  id: string;
  code: string;
  name: string;
}

export interface UserSummary {
  id: string;
  email: string;
  name: string;
  status: UserStatus;
  locked: boolean;
  roles: RoleRef[];
  lastLoginAt: string | null;
  createdAt: string;
}

/** An invited user and their new invitation link (a credential: share it only with them). */
export interface Invited {
  user: UserDetail;
  invitationLink: string;
  linkExpiresAt: string;
}

export interface UserDetail extends UserSummary {
  lockedUntil: string | null;
  mustChangePassword: boolean;
  permissions: string[];
  /** `permission@OWN` for permissions limited to the user's own records. */
  permissionScopes: string[];
  passwordChangedAt: string | null;
  updatedAt: string;
  /** Optimistic-lock version; send it back when editing. */
  version: number;
}

export type Scope = 'ALL' | 'OWN';

export interface Role {
  id: string;
  code: string;
  name: string;
  description: string | null;
  /** A default role: follows MailPilot's templates and cannot be changed. */
  systemRole: boolean;
  /** Permission → ALL or OWN. */
  permissions: Record<string, Scope>;
  userCount: number;
  version: number;
}

export interface Permission {
  code: string;
  module: string;
  submodule: string;
  action: string;
  name: string;
  description: string;
  /** Can be limited to the user's own records. */
  ownScope: boolean;
  status: 'ACTIVE' | 'INACTIVE';
  /** Team & roles permissions cannot be switched off. */
  locked: boolean;
  updatedAt: string | null;
}

export type Effect = 'GRANT' | 'DENY';

export interface Override {
  permission: string;
  effect: Effect;
  scope: Scope;
  grantedBy: string;
  grantedByName: string | null;
  grantedAt: string;
}

/** A user's roles, exceptions and resulting access. */
export interface UserAccess {
  userId: string;
  version: number;
  roles: RoleRef[];
  overrides: Override[];
  /** Permission → scope after roles, exceptions and switched-off permissions. */
  effective: Record<string, Scope>;
}

export interface AccessEvent {
  id: string;
  occurredAt: string;
  userId: string | null;
  userName: string | null;
  userEmail: string | null;
  method: string;
  path: string;
  permission: string | null;
  outcome: 'DENIED' | 'UNAUTHENTICATED';
  ip: string | null;
}

export type ChangeKind =
  | 'ROLE_CREATED'
  | 'ROLE_DELETED'
  | 'ROLE_RENAMED'
  | 'ADDED'
  | 'REMOVED'
  | 'SCOPE_CHANGED'
  | 'GRANTED'
  | 'DENIED'
  | 'EXCEPTION_REMOVED'
  | 'ROLE_ASSIGNED'
  | 'ROLE_UNASSIGNED'
  | 'ACTIVATED'
  | 'DEACTIVATED';

export interface PermissionChange {
  id: string;
  occurredAt: string;
  actorId: string;
  actorName: string | null;
  targetType: 'ROLE' | 'USER' | 'PERMISSION';
  targetId: string;
  targetName: string;
  permission: string | null;
  change: ChangeKind;
  detail: string | null;
}

export interface RoleInput {
  name: string;
  description: string | null;
  permissions: Record<string, Scope>;
}

export interface SignIn {
  id: string;
  userId: string;
  /** Filled in the organization-wide list only. */
  userName?: string | null;
  userEmail?: string | null;
  occurredAt: string;
  outcome: 'SUCCESS' | 'WRONG_PASSWORD' | 'LOCKED' | 'DISABLED' | 'SIGN_OUT';
  ip: string | null;
  userAgent: string | null;
}

/** A sign-in session; `id` is a reference to it, never the session id itself. */
export interface SignInSession {
  id: string;
  userId: string;
  userName: string | null;
  userEmail: string | null;
  signedInAt: string;
  lastActiveAt: string;
  expiresAt: string;
  ip: string | null;
  userAgent: string | null;
}

export interface Me {
  id: string;
  email: string;
  name: string;
  roles: string[];
  permissions: string[];
  permissionScopes: string[];
  lastLoginAt: string | null;
  passwordChangedAt: string | null;
}

export type UserSort = 'name' | 'email' | 'status' | 'createdAt' | 'lastLoginAt';

export interface UserListQuery {
  page: number;
  size: number;
  q?: string;
  status?: UserStatus;
  roleId?: string;
  sort: UserSort;
  direction: 'asc' | 'desc';
}

const BASE = '/api/v1/identity';
const id = (value: string) => encodeURIComponent(value);

export const accessApi = {
  listUsers: (q: UserListQuery, signal?: AbortSignal) =>
    api.get<UserSummary[]>(`${BASE}/users`, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        q: q.q,
        sort: `${q.sort},${q.direction}`,
        filter: [q.status ? `status:eq:${q.status}` : '', q.roleId ? `roleId:eq:${q.roleId}` : ''],
      },
    }),
  getUser: (userId: string, signal?: AbortSignal) =>
    api.get<UserDetail>(`${BASE}/users/${id(userId)}`, { signal }),
  renameUser: (userId: string, body: { version: number; name: string }) =>
    api.put<UserDetail>(`${BASE}/users/${id(userId)}`, body),
  deactivate: (userId: string) => api.post<UserDetail>(`${BASE}/users/${id(userId)}/deactivate`),
  reactivate: (userId: string) => api.post<UserDetail>(`${BASE}/users/${id(userId)}/reactivate`),
  unlock: (userId: string) => api.post<UserDetail>(`${BASE}/users/${id(userId)}/unlock`),
  signInsOf: (userId: string, page: number, size: number, signal?: AbortSignal) =>
    api.get<SignIn[]>(`${BASE}/users/${id(userId)}/sign-ins`, { signal, query: { page, size } }),

  invite: (body: { email: string; name: string; roleIds: string[] }) =>
    api.post<Invited>(`${BASE}/invitations`, body),
  resendInvitation: (userId: string) =>
    api.post<Invited>(`${BASE}/invitations/${id(userId)}/resend`),
  /** A new link to copy and share yourself; nothing is emailed and earlier links stop working. */
  invitationLink: (userId: string) => api.post<Invited>(`${BASE}/invitations/${id(userId)}/link`),
  cancelInvitation: (userId: string) => api.delete<void>(`${BASE}/invitations/${id(userId)}`),

  listRoles: (signal?: AbortSignal) => api.get<Role[]>(`${BASE}/roles`, { signal }),
  getRole: (roleId: string, signal?: AbortSignal) =>
    api.get<Role>(`${BASE}/roles/${id(roleId)}`, { signal }),
  createRole: (body: RoleInput) => api.post<Role>(`${BASE}/roles`, body),
  updateRole: (roleId: string, body: RoleInput & { version: number }) =>
    api.put<Role>(`${BASE}/roles/${id(roleId)}`, body),
  deleteRole: (roleId: string) => api.delete<void>(`${BASE}/roles/${id(roleId)}`),

  listPermissions: (signal?: AbortSignal) =>
    api.get<Permission[]>(`${BASE}/permissions`, { signal }),
  setPermissionStatus: (code: string, status: Permission['status']) =>
    api.put<Permission>(`${BASE}/permissions/${id(code)}/status`, { status }),

  accessOf: (userId: string, signal?: AbortSignal) =>
    api.get<UserAccess>(`${BASE}/users/${id(userId)}/permissions`, { signal }),
  assignRoles: (userId: string, body: { version: number; roleIds: string[] }) =>
    api.put<UserAccess>(`${BASE}/users/${id(userId)}/roles`, body),
  setOverrides: (
    userId: string,
    body: { version: number; overrides: { permission: string; effect: Effect; scope?: Scope }[] },
  ) => api.put<UserAccess>(`${BASE}/users/${id(userId)}/permissions`, body),

  allSignIns: (page: number, size: number, signal?: AbortSignal) =>
    api.get<SignIn[]>(`${BASE}/sign-ins`, { signal, query: { page, size } }),
  accessEvents: (
    q: { page: number; size: number; outcome?: AccessEvent['outcome'] },
    signal?: AbortSignal,
  ) =>
    api.get<AccessEvent[]>(`${BASE}/access-events`, {
      signal,
      query: { page: q.page, size: q.size, filter: [q.outcome ? `outcome:eq:${q.outcome}` : ''] },
    }),
  permissionChanges: (
    q: { page: number; size: number; targetType?: PermissionChange['targetType'] },
    signal?: AbortSignal,
  ) =>
    api.get<PermissionChange[]>(`${BASE}/permission-changes`, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        filter: [q.targetType ? `targetType:eq:${q.targetType}` : ''],
      },
    }),
};

export const meApi = {
  me: (signal?: AbortSignal) => api.get<Me>(`${BASE}/me`, { signal }),
  signIns: (page: number, size: number, signal?: AbortSignal) =>
    api.get<SignIn[]>(`${BASE}/me/sign-ins`, { signal, query: { page, size } }),
  sessions: (signal?: AbortSignal) => api.get<SignInSession[]>(`${BASE}/me/sessions`, { signal }),
  endSession: (sessionId: string) => api.delete<void>(`${BASE}/me/sessions/${id(sessionId)}`),
};

export const ACCESS_PERMS = {
  userView: 'access.user.view',
  userUpdate: 'access.user.update',
  userInvite: 'access.user.invite',
  userDeactivate: 'access.user.deactivate',
  roleView: 'access.role.view',
  roleCreate: 'access.role.create',
  roleUpdate: 'access.role.update',
  roleDelete: 'access.role.delete',
  roleAssign: 'access.role.assign',
  exceptionView: 'access.user_permission.view',
  exceptionAssign: 'access.user_permission.assign',
  permissionView: 'access.permission.view',
  permissionUpdate: 'access.permission.update',
  signInView: 'audit.sign_in.view',
  accessLogView: 'audit.access.view',
} as const;
