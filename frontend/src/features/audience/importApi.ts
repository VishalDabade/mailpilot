/** Contact imports (audience-service): upload, match columns, start, follow, cancel. */
import { api, getBlob } from '@/shared/api/client';
import { AUDIENCE_PERMS, type CustomField } from './api';

const BASE = '/api/v1/audience/imports';

export const IMPORT_PERMISSION = AUDIENCE_PERMS.contactImport;

/** The largest file the server accepts. */
export const IMPORT_MAX_BYTES = 50 * 1024 * 1024;

export type ImportStatus = 'UPLOADED' | 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED' | 'CANCELLED';

export interface ContactImport {
  id: string;
  fileName: string;
  fileType: 'CSV' | 'XLSX';
  fileSize: number;
  status: ImportStatus;
  columns: string[];
  sample: string[][];
  /** Column number ("0", "1", …) to target; before the start, the suggestion. */
  mapping: Record<string, string>;
  duplicates: 'SKIP' | 'UPDATE' | null;
  contactStatus: 'SUBSCRIBED' | 'UNSUBSCRIBED' | null;
  list: { id: string; name: string } | null;
  group: { id: string; name: string } | null;
  tagIds: string[];
  totalRows: number | null;
  processedRows: number;
  created: number;
  updated: number;
  skipped: number;
  failed: number;
  cancelRequested: boolean;
  message: string | null;
  createdBy: string;
  ownerName: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface ImportChoices {
  mapping: Record<string, string>;
  duplicates: 'SKIP' | 'UPDATE';
  status: 'SUBSCRIBED' | 'UNSUBSCRIBED';
  consent: boolean;
  listId?: string;
  groupId?: string;
  tagIds: string[];
}

/** A rejected row: its row in the file, the problem, its values by field (empty for older imports). */
export interface RejectedRow {
  row: number;
  email: string | null;
  problem: string;
  values: Record<string, string>;
}

const importUrl = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const importsApi = {
  upload: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return api.post<ContactImport>(BASE, form, { timeoutMs: 300_000 });
  },
  history: (page: number, size: number, signal?: AbortSignal) =>
    api.get<ContactImport[]>(BASE, { signal, query: { page, size } }),
  get: (id: string, signal?: AbortSignal) => api.get<ContactImport>(importUrl(id), { signal }),
  start: (id: string, choices: ImportChoices) =>
    api.post<ContactImport>(`${importUrl(id)}/start`, choices),
  cancel: (id: string) => api.post<ContactImport>(`${importUrl(id)}/cancel`),
  discard: (id: string) => api.delete<void>(importUrl(id)),
  errors: (id: string) => getBlob(`${importUrl(id)}/errors`),
  /** The rejected rows with their values by field, to correct and import again. */
  rejected: (id: string, signal?: AbortSignal) =>
    api.get<RejectedRow[]>(`${importUrl(id)}/rejected`, { signal }),
  /** A file to fill in: the columns the import matches by itself and three example rows. */
  sample: (format: 'CSV' | 'XLSX') => getBlob(`${BASE}/sample`, { query: { format } }),
};

/** Still going: the screen keeps asking for progress. */
export function inProgress(status: ImportStatus): boolean {
  return status === 'QUEUED' || status === 'RUNNING';
}

/** Where a column can go, in the order the matching step lists them. */
export function importTargets(fields: CustomField[]): { value: string; label: string }[] {
  return [
    { value: 'email', label: 'Email' },
    { value: 'firstName', label: 'First name' },
    { value: 'lastName', label: 'Last name' },
    { value: 'phone', label: 'Phone' },
    { value: 'company', label: 'Company' },
    { value: 'jobTitle', label: 'Job title' },
    { value: 'country', label: 'Country' },
    { value: 'state', label: 'State' },
    { value: 'city', label: 'City' },
    { value: 'dateOfBirth', label: 'Date of birth' },
    { value: 'tags', label: 'Tags (names separated by commas)' },
    ...fields.map((f) => ({ value: `custom:${f.key}`, label: f.label })),
  ];
}

export function fileSizeText(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** "120 added, 4 updated, 3 skipped, 1 rejected". */
export function importResultText(i: ContactImport): string {
  return [
    `${i.created.toLocaleString()} added`,
    `${i.updated.toLocaleString()} updated`,
    `${i.skipped.toLocaleString()} skipped`,
    `${i.failed.toLocaleString()} rejected`,
  ].join(', ');
}

/** How far an import got, as a bar while it runs. */
export function importPercent(i: ContactImport): number {
  if (i.status === 'DONE') return 100;
  if (!i.totalRows) return 0;
  return Math.min(100, Math.floor((i.processedRows * 100) / i.totalRows));
}
