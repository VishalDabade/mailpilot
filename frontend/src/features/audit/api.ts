import { api } from '@/shared/api/client';

export type AuditCategory = 'PEOPLE' | 'PERMISSIONS' | 'SECURITY' | 'CONFIGURATION' | 'SUBSCRIPTION' | 'COMPANY' | 'OTHER';

export interface AuditEntry {
  id: string;
  occurredAt: string;
  action: string;
  category: AuditCategory;
  entityType: string | null;
  entityId: string | null;
  /** null for MailPilot staff in a company's own log */
  actorId: string | null;
  actorType: string;
  actorName: string | null;
  ip: string | null;
  userAgent: string | null;
  changes: Record<string, unknown>;
  tenantId: string | null;
  workspaceId: string | null;
  traceId: string | null;
}

export interface AuditFilter {
  category?: string;
  actorId?: string;
  from?: string;
  to?: string;
  page: number;
  size: number;
}

/** Console only: one company, or actions that belong to no company. */
export interface AuditScope {
  tenantId?: string;
  platformOnly?: boolean;
}

export const auditApi = {
  own: (filter: AuditFilter, signal?: AbortSignal) =>
    api.get<AuditEntry[]>('/api/v1/audit/events', { query: { ...filter }, signal }),
  all: (scope: AuditScope, filter: AuditFilter, signal?: AbortSignal) =>
    api.get<AuditEntry[]>('/api/v1/audit/admin/events', { query: { ...scope, ...filter }, signal }),
};
