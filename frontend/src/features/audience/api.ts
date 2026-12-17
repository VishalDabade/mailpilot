/** Contacts, custom fields, tags, lists and groups (audience-service). */
import { api } from '@/shared/api/client';

const BASE = '/api/v1/audience';

export const CONTACT_STATUSES = [
  'SUBSCRIBED',
  'UNSUBSCRIBED',
  'PENDING',
  'BOUNCED',
  'COMPLAINED',
  'SUPPRESSED',
] as const;
export type ContactStatus = (typeof CONTACT_STATUSES)[number];

export const AUDIENCE_PERMS = {
  contactView: 'audience.contact.view',
  contactCreate: 'audience.contact.create',
  contactUpdate: 'audience.contact.update',
  contactDelete: 'audience.contact.delete',
  contactImport: 'audience.contact.import',
  contactExport: 'audience.contact.export',
  contactBulk: 'audience.contact.bulk_update',
  contactAssign: 'audience.contact.assign',
  fieldView: 'audience.field.view',
  fieldCreate: 'audience.field.create',
  fieldUpdate: 'audience.field.update',
  fieldDelete: 'audience.field.delete',
  tagView: 'audience.tag.view',
  tagCreate: 'audience.tag.create',
  tagUpdate: 'audience.tag.update',
  tagDelete: 'audience.tag.delete',
  listView: 'audience.list.view',
  listCreate: 'audience.list.create',
  listUpdate: 'audience.list.update',
  listDelete: 'audience.list.delete',
  groupView: 'audience.group.view',
  groupCreate: 'audience.group.create',
  groupUpdate: 'audience.group.update',
  groupDelete: 'audience.group.delete',
} as const;

/** The most contacts one add, remove or move may name. */
export const MAX_CONTACTS_AT_ONCE = 1000;

export interface TagRef {
  id: string;
  name: string;
  color: string;
}

export type CustomValue = string | number | boolean;

export interface ContactRow {
  id: string;
  email: string;
  firstName: string | null;
  lastName: string | null;
  phone: string | null;
  company: string | null;
  jobTitle: string | null;
  country: string | null;
  state: string | null;
  city: string | null;
  status: ContactStatus;
  tags: TagRef[];
  custom: Record<string, CustomValue>;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  updatedAt: string;
}

/** A list a contact is on. */
export interface ListRef {
  id: string;
  name: string;
  addedAt: string;
}

/** A group a contact is in. */
export interface GroupRef {
  id: string;
  name: string;
  color: string;
  addedAt: string;
}

export interface Contact extends ContactRow {
  lists: ListRef[];
  groups: GroupRef[];
  dateOfBirth: string | null;
  statusChangedAt: string;
  source: 'MANUAL' | 'IMPORT' | 'FORM' | 'API';
  consentAt: string | null;
  version: number;
}

export interface ContactInput {
  email: string;
  firstName?: string | null;
  lastName?: string | null;
  phone?: string | null;
  company?: string | null;
  jobTitle?: string | null;
  country?: string | null;
  state?: string | null;
  city?: string | null;
  dateOfBirth?: string | null;
  custom: Record<string, CustomValue>;
}

/** How a bulk restore went; conflicts are addresses another live contact now has. */
export interface RestoreResult {
  restored: number;
  conflicts: string[];
  skipped: number;
}

export interface DeletedContact {
  id: string;
  email: string;
  name: string | null;
  deletedAt: string;
  removedForGoodAt: string;
}

export interface StatusChange {
  id: string;
  fromStatus: ContactStatus | null;
  toStatus: ContactStatus;
  reason: string;
  changedAt: string;
  changedByName: string;
}

export interface ActivityItem {
  id: string;
  type: string;
  occurredAt: string;
  actorName: string;
  details: Record<string, unknown>;
}

export interface ActivityPage {
  items: ActivityItem[];
  nextBefore: string | null;
}

export interface ContactFilterOptions {
  statuses: ContactStatus[];
  countries: string[];
  owners: { id: string; name: string }[];
  tags: TagRef[];
}

export type FieldType = 'TEXT' | 'NUMBER' | 'DATE' | 'BOOLEAN' | 'CHOICE';

export const FIELD_TYPES: { value: FieldType; label: string }[] = [
  { value: 'TEXT', label: 'Text' },
  { value: 'NUMBER', label: 'Number' },
  { value: 'DATE', label: 'Date' },
  { value: 'BOOLEAN', label: 'Yes / no' },
  { value: 'CHOICE', label: 'Choice' },
];

export interface CustomField {
  id: string;
  key: string;
  label: string;
  type: FieldType;
  choices: string[];
  required: boolean;
  shown: boolean;
  position: number;
  version: number;
  createdAt: string;
}

/** A built-in contact attribute ("firstName") or a custom one, as the contact form shows it. */
export type FormFieldKind = 'STANDARD' | 'CUSTOM';

export interface ContactFormField {
  kind: FormFieldKind;
  key: string;
  /** Set for custom fields only. */
  id: string | null;
  label: string;
  type: FieldType | 'EMAIL';
  choices: string[];
  shown: boolean;
  required: boolean;
  /** Email: always shown and required. */
  locked: boolean;
  position: number;
}

export interface ContactFormSetting {
  kind: FormFieldKind;
  key: string;
  shown: boolean;
  required: boolean;
}

export interface FieldInput {
  label: string;
  type: FieldType;
  choices: string[];
  required: boolean;
}

export interface TagSummary extends TagRef {
  contacts: number;
  version: number;
  createdAt: string;
}

export const TAG_COLORS = [
  'default',
  'blue',
  'green',
  'red',
  'orange',
  'gold',
  'purple',
  'cyan',
  'magenta',
  'geekblue',
  'lime',
  'volcano',
] as const;

export type ContactSort =
  | 'email'
  | 'firstName'
  | 'lastName'
  | 'company'
  | 'jobTitle'
  | 'country'
  | 'state'
  | 'city'
  | 'status'
  | 'createdAt'
  | 'updatedAt';

export interface ContactQuery {
  page: number;
  size: number;
  sort: ContactSort;
  direction: 'asc' | 'desc';
  q?: string;
  status?: string;
  tagId?: string;
  country?: string;
  ownerId?: string;
  listId?: string;
  groupId?: string;
  /** Custom field conditions, `key:op:value`. */
  cf: string[];
}

/** Which contacts a query finds, as the contact list's parameters (also used by exports). */
export type ContactFilter = Omit<ContactQuery, 'page' | 'size' | 'sort' | 'direction'>;

export function contactFilterParams(q: ContactFilter) {
  return {
    q: q.q,
    filter: [
      q.status ? `status:eq:${q.status}` : '',
      q.tagId ? `tagId:eq:${q.tagId}` : '',
      q.country ? `country:eq:${q.country}` : '',
      q.ownerId ? `ownerId:eq:${q.ownerId}` : '',
      q.listId ? `listId:eq:${q.listId}` : '',
      q.groupId ? `groupId:eq:${q.groupId}` : '',
    ].filter(Boolean),
    cf: q.cf,
  };
}

export const contactsApi = {
  list: (q: ContactQuery, signal?: AbortSignal) =>
    api.get<ContactRow[]>(`${BASE}/contacts`, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: `${q.sort},${q.direction}`,
        ...contactFilterParams(q),
      },
    }),
  filters: (signal?: AbortSignal) =>
    api.get<ContactFilterOptions>(`${BASE}/contacts/filters`, { signal }),
  get: (id: string, signal?: AbortSignal) =>
    api.get<Contact>(`${BASE}/contacts/${encodeURIComponent(id)}`, { signal }),
  create: (body: {
    contact: ContactInput;
    status: 'SUBSCRIBED' | 'UNSUBSCRIBED';
    consent: boolean;
    tagIds: string[];
  }) => api.post<Contact>(`${BASE}/contacts`, body),
  update: (id: string, version: number, contact: ContactInput) =>
    api.put<Contact>(`${BASE}/contacts/${encodeURIComponent(id)}`, { version, contact }),
  changeStatus: (id: string, body: { status: string; reason: string; consent: boolean }) =>
    api.post<Contact>(`${BASE}/contacts/${encodeURIComponent(id)}/status`, body),
  setTags: (id: string, tagIds: string[]) =>
    api.put<Contact>(`${BASE}/contacts/${encodeURIComponent(id)}/tags`, { tagIds }),
  remove: (id: string) => api.delete<void>(`${BASE}/contacts/${encodeURIComponent(id)}`),
  restore: (id: string) => api.post<Contact>(`${BASE}/contacts/${encodeURIComponent(id)}/restore`),
  restoreMany: (contactIds: string[]) =>
    api.post<RestoreResult>(`${BASE}/contacts/deleted/restore`, { contactIds }),
  deleted: (page: number, size: number, signal?: AbortSignal) =>
    api.get<DeletedContact[]>(`${BASE}/contacts/deleted`, { signal, query: { page, size } }),
  statusHistory: (id: string, signal?: AbortSignal) =>
    api.get<StatusChange[]>(`${BASE}/contacts/${encodeURIComponent(id)}/status-history`, {
      signal,
    }),
  activity: (id: string, before?: string, signal?: AbortSignal) =>
    api.get<ActivityPage>(`${BASE}/contacts/${encodeURIComponent(id)}/activity`, {
      signal,
      query: { before, size: 20 },
    }),
};

export const fieldsApi = {
  list: (signal?: AbortSignal) => api.get<CustomField[]>(`${BASE}/fields`, { signal }),
  create: (field: FieldInput) => api.post<CustomField>(`${BASE}/fields`, field),
  update: (id: string, version: number, field: FieldInput) =>
    api.put<CustomField>(`${BASE}/fields/${encodeURIComponent(id)}`, { version, field }),
  order: (ids: string[]) => api.put<CustomField[]>(`${BASE}/fields/order`, { ids }),
  remove: (id: string) => api.delete<void>(`${BASE}/fields/${encodeURIComponent(id)}`),
  form: (signal?: AbortSignal) => api.get<ContactFormField[]>(`${BASE}/fields/form`, { signal }),
  saveForm: (fields: ContactFormSetting[]) =>
    api.put<ContactFormField[]>(`${BASE}/fields/form`, { fields }),
  resetForm: () => api.post<ContactFormField[]>(`${BASE}/fields/form/reset`),
};

export const tagsApi = {
  list: (signal?: AbortSignal) => api.get<TagSummary[]>(`${BASE}/tags`, { signal }),
  create: (name: string, color: string) => api.post<TagSummary>(`${BASE}/tags`, { name, color }),
  update: (id: string, version: number, name: string, color: string) =>
    api.put<TagSummary>(`${BASE}/tags/${encodeURIComponent(id)}`, { version, name, color }),
  remove: (id: string) => api.delete<void>(`${BASE}/tags/${encodeURIComponent(id)}`),
};

/** "Ana Silva", or the email when there is no name. */
export function contactName(c: {
  firstName: string | null;
  lastName: string | null;
  email: string;
}) {
  const name = [c.firstName, c.lastName].filter(Boolean).join(' ').trim();
  return name || c.email;
}

/** A custom value as it reads on screen. */
export function customValueText(field: CustomField | undefined, value: CustomValue | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  if (field?.type === 'BOOLEAN' || typeof value === 'boolean') return value ? 'Yes' : 'No';
  return String(value);
}

const STANDARD_LABELS: Record<string, string> = {
  email: 'Email',
  firstName: 'First name',
  lastName: 'Last name',
  phone: 'Phone',
  company: 'Company',
  jobTitle: 'Job title',
  country: 'Country',
  state: 'State',
  city: 'City',
  dateOfBirth: 'Date of birth',
};

/** "firstName" → "First name"; "custom:plan" → the field's label (or its key once deleted). */
export function changedFieldLabel(name: string, fields: CustomField[]): string {
  if (name.startsWith('custom:')) {
    const key = name.slice('custom:'.length);
    return fields.find((f) => f.key === key)?.label ?? key;
  }
  return STANDARD_LABELS[name] ?? name;
}

export const CUSTOM_OPERATORS: Record<FieldType, { value: string; label: string }[]> = {
  TEXT: [
    { value: 'eq', label: 'is' },
    { value: 'like', label: 'contains' },
    { value: 'null', label: 'is empty' },
  ],
  NUMBER: [
    { value: 'eq', label: '=' },
    { value: 'gt', label: '>' },
    { value: 'gte', label: '≥' },
    { value: 'lt', label: '<' },
    { value: 'lte', label: '≤' },
    { value: 'null', label: 'is empty' },
  ],
  DATE: [
    { value: 'eq', label: 'on' },
    { value: 'gte', label: 'on or after' },
    { value: 'lte', label: 'on or before' },
    { value: 'null', label: 'is empty' },
  ],
  BOOLEAN: [
    { value: 'eq', label: 'is' },
    { value: 'null', label: 'is empty' },
  ],
  CHOICE: [
    { value: 'eq', label: 'is' },
    { value: 'ne', label: 'is not' },
    { value: 'null', label: 'is empty' },
  ],
};

/** "plan:eq:Pro" → "Plan is Pro". */
export function customConditionText(condition: string, fields: CustomField[]): string {
  const [key, op, ...rest] = condition.split(':');
  const value = rest.join(':');
  const field = fields.find((f) => f.key === key);
  const label = field?.label ?? key;
  if (op === 'null') return `${label} ${value === 'true' ? 'is empty' : 'is not empty'}`;
  const opLabel = field
    ? (CUSTOM_OPERATORS[field.type].find((o) => o.value === op)?.label ?? op)
    : op;
  const shown = field?.type === 'BOOLEAN' ? (value === 'true' ? 'Yes' : 'No') : value;
  return `${label} ${opLabel} ${shown}`;
}

// ---- lists

export interface ListRow {
  id: string;
  name: string;
  description: string | null;
  /** Live contacts on the list. */
  contacts: number;
  subscribed: number;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  updatedAt: string;
}

export interface ContactList extends ListRow {
  version: number;
}

export interface ListOption {
  id: string;
  name: string;
}

export interface DeletedList {
  id: string;
  name: string;
  deletedAt: string;
  removedForGoodAt: string;
}

export type ListSort = 'name' | 'createdAt' | 'updatedAt';

export interface ListQuery {
  page: number;
  size: number;
  sort: ListSort;
  direction: 'asc' | 'desc';
  q?: string;
}

/** `skipped`: deleted, unknown or out of reach. */
export interface AddResult {
  added: number;
  alreadyOn: number;
  skipped: number;
}

export interface RemoveResult {
  removed: number;
  notOnList: number;
}

export interface MoveResult {
  moved: number;
  alreadyOnTarget: number;
  notOnList: number;
}

const listUrl = (id: string) => `${BASE}/lists/${encodeURIComponent(id)}`;

export const listsApi = {
  list: (q: ListQuery, signal?: AbortSignal) =>
    api.get<ListRow[]>(`${BASE}/lists`, {
      signal,
      query: { page: q.page, size: q.size, sort: `${q.sort},${q.direction}`, q: q.q },
    }),
  all: (editable: boolean, signal?: AbortSignal) =>
    api.get<ListOption[]>(`${BASE}/lists/all`, { signal, query: { editable } }),
  get: (id: string, signal?: AbortSignal) => api.get<ContactList>(listUrl(id), { signal }),
  create: (name: string, description: string | null) =>
    api.post<ContactList>(`${BASE}/lists`, { name, description }),
  update: (id: string, version: number, name: string, description: string | null) =>
    api.put<ContactList>(listUrl(id), { version, name, description }),
  remove: (id: string) => api.delete<void>(listUrl(id)),
  restore: (id: string) => api.post<ContactList>(`${listUrl(id)}/restore`),
  deleted: (page: number, size: number, signal?: AbortSignal) =>
    api.get<DeletedList[]>(`${BASE}/lists/deleted`, { signal, query: { page, size } }),
  activity: (id: string, before?: string, signal?: AbortSignal) =>
    api.get<ActivityPage>(`${listUrl(id)}/activity`, { signal, query: { before, size: 20 } }),
  addContacts: (id: string, contactIds: string[]) =>
    api.post<AddResult>(`${listUrl(id)}/contacts`, { contactIds }),
  removeContacts: (id: string, contactIds: string[]) =>
    api.post<RemoveResult>(`${listUrl(id)}/contacts/remove`, { contactIds }),
  moveContacts: (id: string, contactIds: string[], toListId: string) =>
    api.post<MoveResult>(`${listUrl(id)}/contacts/move`, { contactIds, toListId }),
};

/** "3 contacts", "1 contact". */
export function contactCount(n: number): string {
  return `${n.toLocaleString()} ${n === 1 ? 'contact' : 'contacts'}`;
}

/** A short summary of adding contacts to a list, for a toast. */
export function addResultText(r: AddResult, listName: string): string {
  const parts = [`${contactCount(r.added)} added to ${listName}`];
  if (r.alreadyOn) parts.push(`${r.alreadyOn.toLocaleString()} already on it`);
  if (r.skipped) parts.push(`${r.skipped.toLocaleString()} skipped`);
  return `${parts.join('; ')}.`;
}

// ---- groups

export type GroupStatus = 'ACTIVE' | 'INACTIVE';

export interface GroupRow {
  id: string;
  name: string;
  description: string | null;
  category: string | null;
  color: string;
  status: GroupStatus;
  /** Live contacts in the group. */
  contacts: number;
  subscribed: number;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  updatedAt: string;
}

export interface ContactGroup extends GroupRow {
  version: number;
}

export interface GroupInput {
  name: string;
  description: string | null;
  category: string | null;
  color: string;
  status: GroupStatus;
}

export interface GroupOption {
  id: string;
  name: string;
  color: string;
  status: GroupStatus;
}

export type GroupSort = 'name' | 'category' | 'createdAt' | 'updatedAt';

export interface GroupQuery {
  page: number;
  size: number;
  sort: GroupSort;
  direction: 'asc' | 'desc';
  q?: string;
  status?: string;
  category?: string;
}

/** `skipped`: deleted, unknown or out of reach. */
export interface GroupAddResult {
  added: number;
  alreadyIn: number;
  skipped: number;
}

const groupUrl = (id: string) => `${BASE}/groups/${encodeURIComponent(id)}`;

export const groupsApi = {
  list: (q: GroupQuery, signal?: AbortSignal) =>
    api.get<GroupRow[]>(`${BASE}/groups`, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: `${q.sort},${q.direction}`,
        q: q.q,
        filter: [
          q.status ? `status:eq:${q.status}` : '',
          q.category ? `category:eq:${q.category}` : '',
        ].filter(Boolean),
      },
    }),
  all: (editable: boolean, signal?: AbortSignal) =>
    api.get<GroupOption[]>(`${BASE}/groups/all`, { signal, query: { editable } }),
  categories: (signal?: AbortSignal) => api.get<string[]>(`${BASE}/groups/categories`, { signal }),
  get: (id: string, signal?: AbortSignal) => api.get<ContactGroup>(groupUrl(id), { signal }),
  create: (group: GroupInput) => api.post<ContactGroup>(`${BASE}/groups`, group),
  update: (id: string, version: number, group: GroupInput) =>
    api.put<ContactGroup>(groupUrl(id), { version, group }),
  duplicate: (id: string, name: string) =>
    api.post<ContactGroup>(`${groupUrl(id)}/duplicate`, { name }),
  remove: (id: string) => api.delete<void>(groupUrl(id)),
  restore: (id: string) => api.post<ContactGroup>(`${groupUrl(id)}/restore`),
  deleted: (page: number, size: number, signal?: AbortSignal) =>
    api.get<DeletedList[]>(`${BASE}/groups/deleted`, { signal, query: { page, size } }),
  activity: (id: string, before?: string, signal?: AbortSignal) =>
    api.get<ActivityPage>(`${groupUrl(id)}/activity`, { signal, query: { before, size: 20 } }),
  addContacts: (id: string, contactIds: string[]) =>
    api.post<GroupAddResult>(`${groupUrl(id)}/contacts`, { contactIds }),
  addFromLists: (id: string, listIds: string[]) =>
    api.post<GroupAddResult>(`${groupUrl(id)}/contacts/from-lists`, { listIds }),
  removeContacts: (id: string, contactIds: string[]) =>
    api.post<{ removed: number; notInGroup: number }>(`${groupUrl(id)}/contacts/remove`, {
      contactIds,
    }),
  moveContacts: (id: string, contactIds: string[], toGroupId: string) =>
    api.post<{ moved: number; alreadyInTarget: number; notInGroup: number }>(
      `${groupUrl(id)}/contacts/move`,
      { contactIds, toGroupId },
    ),
};

/** A short summary of adding contacts to a group, for a toast. */
export function groupAddResultText(r: GroupAddResult, groupName: string): string {
  const parts = [`${contactCount(r.added)} added to ${groupName}`];
  if (r.alreadyIn) parts.push(`${r.alreadyIn.toLocaleString()} already in it`);
  if (r.skipped) parts.push(`${r.skipped.toLocaleString()} skipped`);
  return `${parts.join('; ')}.`;
}
