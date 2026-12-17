/** Bulk actions on contacts (audience-service): one change for chosen or filtered contacts. */
import { api } from '@/shared/api/client';
import { contactFilterParams, type ContactFilter } from './api';

const BASE = '/api/v1/audience/contacts/bulk';

/** Actions on up to this many contacts finish in the answer; larger ones run in the background. */
export const BULK_AT_ONCE = 1000;
/** The most contacts one bulk action may change. */
export const BULK_MAX = 100_000;

export type BulkActionType =
  | 'STATUS'
  | 'ADD_TAGS'
  | 'REMOVE_TAGS'
  | 'SET_FIELD'
  | 'OWNER'
  | 'DELETE'
  | 'SUPPRESS'
  | 'ADD_TO_LIST'
  | 'REMOVE_FROM_LIST'
  | 'MOVE_TO_LIST'
  | 'ADD_TO_GROUP'
  | 'REMOVE_FROM_GROUP'
  | 'MOVE_TO_GROUP';

export type BulkStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED' | 'CANCELLED';

export interface BulkAction {
  id: string;
  action: BulkActionType;
  description: string;
  selection: string;
  status: BulkStatus;
  total: number;
  processed: number;
  changed: number;
  skipped: number;
  message: string | null;
  cancelRequested: boolean;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

/** Which contacts: the list's filters (every contact they find), or chosen contacts. */
export type BulkTarget = { filter: ContactFilter } | { contactIds: string[] };

export const bulkApi = {
  start: (target: BulkTarget, action: BulkActionType, params: Record<string, unknown>) =>
    'filter' in target
      ? api.post<BulkAction>(
          BASE,
          { action, params },
          { query: contactFilterParams(target.filter), timeoutMs: 120_000 },
        )
      : api.post<BulkAction>(
          BASE,
          { action, params, contactIds: target.contactIds },
          { timeoutMs: 120_000 },
        ),
  history: (page: number, size: number, signal?: AbortSignal) =>
    api.get<BulkAction[]>(BASE, { signal, query: { page, size } }),
  get: (id: string, signal?: AbortSignal) =>
    api.get<BulkAction>(`${BASE}/${encodeURIComponent(id)}`, { signal }),
  cancel: (id: string) => api.post<BulkAction>(`${BASE}/${encodeURIComponent(id)}/cancel`),
};

export function bulkInProgress(status: BulkStatus): boolean {
  return status === 'QUEUED' || status === 'RUNNING';
}

export function bulkPercent(b: BulkAction): number {
  if (b.status === 'DONE') return 100;
  return b.total > 0 ? Math.min(100, Math.round((b.processed / b.total) * 100)) : 0;
}

/** "120 changed, 3 skipped". */
export function bulkResultText(b: BulkAction): string {
  return `${b.changed.toLocaleString()} changed, ${b.skipped.toLocaleString()} skipped`;
}

/** The menu of actions, in the order it shows them. */
export const BULK_ACTIONS: { value: BulkActionType; label: string; group: string }[] = [
  { value: 'STATUS', label: 'Change status', group: 'Contacts' },
  { value: 'ADD_TAGS', label: 'Add tags', group: 'Contacts' },
  { value: 'REMOVE_TAGS', label: 'Remove tags', group: 'Contacts' },
  { value: 'SET_FIELD', label: 'Set a field', group: 'Contacts' },
  { value: 'OWNER', label: 'Change owner', group: 'Contacts' },
  { value: 'ADD_TO_LIST', label: 'Add to list', group: 'Lists' },
  { value: 'REMOVE_FROM_LIST', label: 'Take off list', group: 'Lists' },
  { value: 'MOVE_TO_LIST', label: 'Move to another list', group: 'Lists' },
  { value: 'ADD_TO_GROUP', label: 'Add to group', group: 'Groups' },
  { value: 'REMOVE_FROM_GROUP', label: 'Take out of group', group: 'Groups' },
  { value: 'MOVE_TO_GROUP', label: 'Move to another group', group: 'Groups' },
  { value: 'SUPPRESS', label: 'Suppress', group: 'Delete' },
  { value: 'DELETE', label: 'Delete', group: 'Delete' },
];
