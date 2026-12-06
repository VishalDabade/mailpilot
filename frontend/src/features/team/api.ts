import { api } from '@/shared/api/client';

export type UserStatus = 'ACTIVE' | 'INVITED' | 'DISABLED' | 'LOCKED' | 'PENDING_VERIFICATION';

export interface Assignment {
  id: string;
  roleId: string;
  roleCode: string | null;
  roleName: string;
  workspaceId: string | null;
  expiresAt: string | null;
}

export interface Person {
  id: string;
  name: string;
  email: string;
  status: UserStatus;
  lastLoginAt: string | null;
  invitedAt: string | null;
  roles: Assignment[];
  mfaEnabled: boolean;
  version: number;
}

export interface AssignmentInput {
  roleId: string;
  workspaceId?: string | null;
  expiresAt?: string | null;
}

export interface Grant {
  permission: string;
  scope: 'ALL' | 'TEAM' | 'OWN' | 'WORKSPACE' | 'BRAND';
}

export interface Role {
  id: string;
  code: string | null;
  name: string;
  description: string | null;
  system: boolean;
  grants: Grant[];
  users: number;
  version: number;
}

export interface RoleInput {
  name: string;
  description?: string;
  grants: Grant[];
}

export interface PermissionGroup {
  label: string;
  permissions: string[];
}

export interface TeamMember {
  userId: string;
  name: string;
  email: string;
  roleInTeam: 'MEMBER' | 'LEAD';
}

export interface Team {
  id: string;
  name: string;
  description: string | null;
  workspaceId: string | null;
  ownerUserId: string | null;
  members: TeamMember[];
  version: number;
}

export interface TeamInput {
  name: string;
  description?: string;
  ownerUserId?: string | null;
}

const BASE = '/api/v1/identity';

export const peopleApi = {
  list: (query: { search?: string; status?: string; page: number; size: number }, signal?: AbortSignal) =>
    api.get<Person[]>(`${BASE}/users`, { query, signal }),
  rename: (id: string, name: string) => api.patch<Person>(`${BASE}/users/${id}`, { name }),
  deactivate: (id: string) => api.post<Person>(`${BASE}/users/${id}:deactivate`),
  activate: (id: string) => api.post<Person>(`${BASE}/users/${id}:activate`),
  setRoles: (id: string, roles: AssignmentInput[]) => api.put<Assignment[]>(`${BASE}/users/${id}/role-assignments`, roles),
  invite: (input: { email: string; name: string; roles: AssignmentInput[] }) => api.post<Person>(`${BASE}/invitations`, input),
  resend: (id: string) => api.post<Person>(`${BASE}/invitations/${id}:resend`),
  revoke: (id: string) => api.post<void>(`${BASE}/invitations/${id}:revoke`),
  resetMfa: (id: string) => api.post<Person>(`${BASE}/users/${id}/mfa:reset`),
};

export const rolesApi = {
  list: (signal?: AbortSignal) => api.get<Role[]>(`${BASE}/roles`, { signal }),
  permissions: (signal?: AbortSignal) => api.get<PermissionGroup[]>(`${BASE}/permissions`, { signal }),
  create: (input: RoleInput) => api.post<Role>(`${BASE}/roles`, input),
  update: (id: string, input: RoleInput) => api.patch<Role>(`${BASE}/roles/${id}`, input),
  remove: (id: string) => api.delete<void>(`${BASE}/roles/${id}`),
};

export const teamsApi = {
  list: (signal?: AbortSignal) => api.get<Team[]>(`${BASE}/teams`, { signal }),
  create: (input: TeamInput) => api.post<Team>(`${BASE}/teams`, input),
  update: (id: string, input: TeamInput) => api.patch<Team>(`${BASE}/teams/${id}`, input),
  remove: (id: string) => api.delete<void>(`${BASE}/teams/${id}`),
  setMembers: (id: string, members: { userId: string; roleInTeam: string }[]) =>
    api.put<Team>(`${BASE}/teams/${id}/members`, members),
};
