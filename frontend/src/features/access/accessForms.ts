import { USER_STATUSES, type UserListQuery, type UserSort, type UserStatus } from './api';

/** Rows per page offered on the user list (the API allows up to 200). */
export const PAGE_SIZES = [10, 20, 50, 100];
const SORTABLE: UserSort[] = ['name', 'email', 'status', 'createdAt', 'lastLoginAt'];
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * User list state lives in the URL (`?page=2&size=50&sort=email&dir=desc&status=INVITED&role=…&q=`),
 * so refresh, Back and shared links keep it. Pages are 1-based in the URL and 0-based in the API.
 * Anything invalid falls back to the default instead of breaking the page.
 */
export function readUserQuery(params: URLSearchParams): UserListQuery {
  const sort = params.get('sort') as UserSort | null;
  const status = params.get('status') as UserStatus | null;
  const role = params.get('role');
  const size = Number(params.get('size'));
  const page = Math.floor(Number(params.get('page')));
  return {
    page: Number.isFinite(page) && page > 1 ? page - 1 : 0,
    size: PAGE_SIZES.includes(size) ? size : 20,
    q: params.get('q') ?? undefined,
    status: status && USER_STATUSES.includes(status) ? status : undefined,
    roleId: role && UUID.test(role) ? role : undefined,
    sort: sort && SORTABLE.includes(sort) ? sort : 'name',
    direction: params.get('dir') === 'desc' ? 'desc' : 'asc',
  };
}

// Same rules as the backend request record (InvitationController.InviteRequest).
export const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export interface InviteValues {
  name: string;
  email: string;
  roleIds: string[];
}

export function validateInvite(v: InviteValues): Partial<Record<keyof InviteValues, string>> {
  const errors: Partial<Record<keyof InviteValues, string>> = {};
  if (!v.name.trim()) errors.name = 'Enter the person’s name.';
  if (!v.email.trim()) errors.email = 'Enter their work email.';
  else if (!EMAIL.test(v.email.trim()) || v.email.trim().length > 254)
    errors.email = 'Enter a valid email address, such as asha@company.com.';
  if (v.roleIds.length === 0) errors.roleIds = 'Choose at least one role.';
  return errors;
}
