/** Contact exports (audience-service): CSV or Excel files of chosen or filtered contacts. */
import { api, getBlob } from '@/shared/api/client';
import { contactFilterParams, type ContactFilter } from './api';

const BASE = '/api/v1/audience/exports';

/** Exports up to this size are ready at once; larger ones run in the background. */
export const EXPORT_AT_ONCE = 1000;

export type ExportStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED' | 'EXPIRED';
export type ExportFormat = 'CSV' | 'XLSX';

export interface ContactExport {
  id: string;
  fileName: string;
  format: ExportFormat;
  description: string;
  columns: string[];
  status: ExportStatus;
  totalRows: number | null;
  writtenRows: number;
  fileSize: number | null;
  message: string | null;
  downloadable: boolean;
  createdBy: string;
  ownerName: string;
  createdAt: string;
  finishedAt: string | null;
  expiresAt: string | null;
}

export interface ExportColumn {
  key: string;
  label: string;
}

/** Which contacts: the list's filters, or chosen contacts. */
export type ExportTarget = { filter: ContactFilter } | { contactIds: string[] };

/** The columns ticked when the dialog opens. */
export const DEFAULT_EXPORT_COLUMNS = [
  'email',
  'firstName',
  'lastName',
  'phone',
  'company',
  'country',
  'city',
  'status',
  'tags',
  'createdAt',
];

const exportUrl = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const exportsApi = {
  columns: (signal?: AbortSignal) => api.get<ExportColumn[]>(`${BASE}/columns`, { signal }),
  create: (target: ExportTarget, format: ExportFormat, columns: string[]) =>
    'filter' in target
      ? api.post<ContactExport>(
          BASE,
          { format, columns },
          { query: contactFilterParams(target.filter), timeoutMs: 120_000 },
        )
      : api.post<ContactExport>(
          BASE,
          { format, columns, contactIds: target.contactIds },
          { timeoutMs: 120_000 },
        ),
  history: (page: number, size: number, signal?: AbortSignal) =>
    api.get<ContactExport[]>(BASE, { signal, query: { page, size } }),
  get: (id: string, signal?: AbortSignal) => api.get<ContactExport>(exportUrl(id), { signal }),
  file: (id: string) => getBlob(`${exportUrl(id)}/file`, { timeoutMs: 300_000 }),
};

export function exportInProgress(status: ExportStatus): boolean {
  return status === 'QUEUED' || status === 'RUNNING';
}
