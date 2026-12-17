/** The suppression list (audience-service): addresses that never get marketing email. */
import { api, getBlob } from '@/shared/api/client';

const BASE = '/api/v1/audience/suppressions';

export const SUPPRESSION_PERMS = {
  view: 'deliverability.suppression.view',
  create: 'deliverability.suppression.create',
  remove: 'deliverability.suppression.delete',
  import: 'deliverability.suppression.import',
  export: 'deliverability.suppression.export',
} as const;

/** The most addresses added or lifted at once by hand. */
export const SUPPRESS_AT_ONCE = 1000;
export const SUPPRESSION_FILE_MAX_BYTES = 20 * 1024 * 1024;

export const SUPPRESSION_REASONS = ['HARD_BOUNCE', 'COMPLAINT', 'INVALID', 'MANUAL'] as const;
export type SuppressionReason = (typeof SUPPRESSION_REASONS)[number];

export const REASON_LABELS: Record<SuppressionReason, string> = {
  HARD_BOUNCE: 'Hard bounce',
  COMPLAINT: 'Spam complaint',
  INVALID: 'Invalid address',
  MANUAL: 'Manual',
};

export const SOURCE_LABELS: Record<string, string> = {
  MANUAL: 'Added by hand',
  IMPORT: 'Import',
  CONTACT: 'Contact page',
  BULK: 'Bulk action',
  BOUNCE: 'Bounce',
  COMPLAINT: 'Complaint',
  API: 'API',
};

export function reasonLabel(reason: string | null | undefined): string {
  return reason ? (REASON_LABELS[reason as SuppressionReason] ?? reason) : '—';
}

export interface Suppression {
  email: string;
  reason: SuppressionReason;
  source: string;
  note: string | null;
  createdAt: string;
  createdBy: string;
  createdByName: string;
}

export interface SuppressionEvent {
  id: string;
  email: string;
  action: 'ADDED' | 'LIFTED';
  reason: SuppressionReason | null;
  source: string | null;
  note: string | null;
  occurredAt: string;
  actorName: string;
}

export interface SuppressResult {
  added: number;
  already: number;
  invalid: string[];
  contactsChanged: number;
}

export interface LiftResult {
  lifted: number;
  notOnList: number;
  contactsChanged: number;
}

export interface SuppressionImport {
  id: string;
  fileName: string;
  fileSize: number;
  reason: SuppressionReason;
  note: string | null;
  status: 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';
  rowsRead: number;
  added: number;
  already: number;
  invalid: number;
  invalidSample: { row: number; value: string }[];
  message: string | null;
  ownerName: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface SuppressionQuery {
  page: number;
  size: number;
  q?: string;
  reason?: string;
  source?: string;
  sort: 'email' | 'createdAt' | 'reason';
  direction: 'asc' | 'desc';
}

function listQuery(q: Omit<SuppressionQuery, 'page' | 'size'> & { page?: number; size?: number }) {
  const filter: string[] = [];
  if (q.reason) filter.push(`reason:eq:${q.reason}`);
  if (q.source) filter.push(`source:eq:${q.source}`);
  return {
    page: q.page,
    size: q.size,
    q: q.q || undefined,
    sort: `${q.sort},${q.direction}`,
    filter,
  };
}

/** Splits pasted text into addresses: one per line, or separated by commas, semicolons or spaces. */
export function splitAddresses(text: string): string[] {
  return [
    ...new Set(
      text
        .split(/[\s,;]+/)
        .map((s) => s.trim())
        .filter(Boolean),
    ),
  ];
}

export const suppressionsApi = {
  list: (q: SuppressionQuery, signal?: AbortSignal) =>
    api.get<Suppression[]>(BASE, { signal, query: listQuery(q) }),
  add: (emails: string[], reason: SuppressionReason, note: string) =>
    api.post<SuppressResult>(BASE, { emails, reason, note: note || undefined }),
  lift: (emails: string[], reason: string) =>
    api.post<LiftResult>(`${BASE}/lift`, { emails, reason }),
  history: (email: string, signal?: AbortSignal) =>
    api.get<SuppressionEvent[]>(`${BASE}/history`, { signal, query: { email } }),
  exportCsv: (q: Omit<SuppressionQuery, 'page' | 'size'>) =>
    getBlob(`${BASE}/export`, { query: listQuery(q), timeoutMs: 300_000 }),
  suppressContact: (contactId: string, reason: SuppressionReason, note: string) =>
    api.post<SuppressResult>(`${BASE}/contacts/${encodeURIComponent(contactId)}`, {
      reason,
      note: note || undefined,
    }),
  upload: (file: File, reason: SuppressionReason, note: string) => {
    const form = new FormData();
    form.append('file', file);
    return api.post<SuppressionImport>(`${BASE}/imports`, form, {
      query: { reason, note: note || undefined },
      timeoutMs: 300_000,
    });
  },
  imports: (page: number, size: number, signal?: AbortSignal) =>
    api.get<SuppressionImport[]>(`${BASE}/imports`, { signal, query: { page, size } }),
};
