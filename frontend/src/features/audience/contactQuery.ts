import type { ContactQuery, ContactSort } from './api';

export const PAGE_SIZES = [10, 20, 50, 100];
const SORTS: ContactSort[] = [
  'email',
  'firstName',
  'lastName',
  'company',
  'jobTitle',
  'country',
  'state',
  'city',
  'status',
  'createdAt',
  'updatedAt',
];
/** The list's state, kept in the address so a filtered list can be shared and reloaded. */
export function readContactQuery(params: URLSearchParams): ContactQuery {
  const page = Math.max(0, Number(params.get('page') ?? '1') - 1) || 0;
  const size = Number(params.get('size'));
  const sort = params.get('sort') as ContactSort | null;
  return {
    page,
    size: PAGE_SIZES.includes(size) ? size : 20,
    sort: sort && SORTS.includes(sort) ? sort : 'createdAt',
    direction: sort ? (params.get('dir') === 'desc' ? 'desc' : 'asc') : 'desc',
    q: params.get('q') ?? undefined,
    status: params.get('status') ?? undefined,
    tagId: params.get('tag') ?? undefined,
    country: params.get('country') ?? undefined,
    ownerId: params.get('owner') ?? undefined,
    listId: params.get('list') ?? undefined,
    groupId: params.get('group') ?? undefined,
    cf: params.getAll('cf'),
  };
}
