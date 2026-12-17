/** The audit log (platform-service, F-05). */
import { api, getBlob } from '@/shared/api/client';

const BASE = '/api/v1/platform/audit-log';

export type AuditAction =
  | 'CREATE'
  | 'UPDATE'
  | 'SOFT_DELETE'
  | 'RESTORE'
  | 'DELETE'
  | 'REVEAL'
  | 'EXPORT'
  | 'VIEW';

export interface AuditChange {
  field: string;
  before: unknown;
  after: unknown;
}

export interface AuditEntry {
  id: string;
  occurredAt: string;
  actorId: string | null;
  actorName: string;
  action: AuditAction;
  entityType: string;
  entityId: string;
  source: string;
  traceId: string | null;
  changes: AuditChange[];
}

export interface AuditFilterOptions {
  actions: AuditAction[];
  entityTypes: string[];
  actors: { id: string; name: string }[];
}

export interface AuditQuery {
  page: number;
  size: number;
  /** ISO instants: from (inclusive) and to (exclusive). */
  from?: string;
  to?: string;
  actorId?: string;
  action?: string;
  entityType?: string;
  entityId?: string;
  q?: string;
}

export const AUDIT_PERMS = {
  view: 'audit.log.view',
  export: 'audit.log.export',
} as const;

function filters(q: Omit<AuditQuery, 'page' | 'size'>): string[] {
  return [
    q.from ? `occurredAt:gte:${q.from}` : '',
    q.to ? `occurredAt:lt:${q.to}` : '',
    q.actorId ? `actorId:eq:${q.actorId}` : '',
    q.action ? `action:eq:${q.action}` : '',
    q.entityType ? `entityType:eq:${q.entityType}` : '',
    q.entityId ? `entityId:eq:${q.entityId}` : '',
  ];
}

export const auditApi = {
  search: (q: AuditQuery, signal?: AbortSignal) =>
    api.get<AuditEntry[]>(BASE, {
      signal,
      query: { page: q.page, size: q.size, q: q.q, filter: filters(q) },
    }),
  get: (id: string, signal?: AbortSignal) =>
    api.get<AuditEntry>(`${BASE}/${encodeURIComponent(id)}`, { signal }),
  filters: (signal?: AbortSignal) => api.get<AuditFilterOptions>(`${BASE}/filters`, { signal }),
  /** The same filters as the list, as a CSV file made by the server (at most 50,000 rows). */
  export: (q: Omit<AuditQuery, 'page' | 'size'>) =>
    getBlob(`${BASE}/export`, { query: { q: q.q, filter: filters(q) }, timeoutMs: 120_000 }),
};

const ACTIONS: Record<AuditAction, { label: string; color?: string }> = {
  CREATE: { label: 'Created', color: 'green' },
  UPDATE: { label: 'Changed', color: 'blue' },
  SOFT_DELETE: { label: 'Deleted', color: 'red' },
  RESTORE: { label: 'Restored', color: 'cyan' },
  DELETE: { label: 'Deleted for good', color: 'red' },
  REVEAL: { label: 'Shown in full', color: 'orange' },
  EXPORT: { label: 'Exported', color: 'purple' },
  VIEW: { label: 'Opened' },
};

export function actionLabel(action: string): { label: string; color?: string } {
  return ACTIONS[action as AuditAction] ?? { label: action };
}

const RECORD_TYPES: Record<string, string> = {
  UserAccount: 'User',
  UserAccess: 'User access',
  UserInvitation: 'Invitation',
  PasswordReset: 'Password reset',
  Role: 'Role',
  RoleAccess: 'Role permissions',
  Permission: 'Permission',
  CompanySettings: 'Company settings',
  AuditLog: 'Audit log',
};

/** "CompanySettings" → "Company settings"; known types get their screen name. */
export function recordTypeLabel(type: string): string {
  if (RECORD_TYPES[type]) return RECORD_TYPES[type];
  const words = type.replace(/([a-z0-9])([A-Z])/g, '$1 $2').toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** How a changed value reads on screen. */
export function auditValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—';
  if (value === '***') return 'Hidden';
  if (typeof value === 'boolean') return value ? 'Yes' : 'No';
  return String(value);
}
