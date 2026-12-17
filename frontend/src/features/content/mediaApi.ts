/** The media library: images for emails (content-service, C-01). */
import { api } from '@/shared/api/client';

const BASE = '/api/v1/content/media';

export const MEDIA_PERMS = {
  view: 'design.media.view',
  create: 'design.media.create',
  update: 'design.media.update',
  delete: 'design.media.delete',
} as const;

export const MEDIA_MAX_FILE_BYTES = 10 * 1024 * 1024;
export const MEDIA_MAX_FILES = 20;
export const MEDIA_MIN_WIDTH = 16;
export const MEDIA_ACCEPT = '.jpg,.jpeg,.png,.gif,.webp,image/jpeg,image/png,image/gif,image/webp';

export type MediaType = 'jpeg' | 'png' | 'gif' | 'webp';

export const MEDIA_TYPE_LABELS: Record<MediaType, string> = {
  jpeg: 'JPG',
  png: 'PNG',
  gif: 'GIF',
  webp: 'WebP',
};

export interface MediaAsset {
  id: string;
  name: string;
  altText: string | null;
  contentType: string;
  sizeBytes: number;
  width: number;
  height: number;
  animated: boolean;
  /** A smaller copy can be made (JPG, PNG and still GIF). */
  resizable: boolean;
  /** The public, signed link emails load the image from. */
  url: string;
  thumbUrl: string;
  resizedFrom: string | null;
  /** The folder it is in; null when in none. */
  folderId: string | null;
  /** Pinned by you (pins are each person's own). */
  pinned: boolean;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface RejectedFile {
  fileName: string;
  code: string;
  message: string;
}

export interface UploadResult {
  uploaded: MediaAsset[];
  rejected: RejectedFile[];
}

export interface DeletedMedia {
  id: string;
  name: string;
  thumbUrl: string;
  deletedAt: string;
  removedForGoodAt: string;
}

export interface BulkResult {
  changed: number;
}

export interface MediaUsage {
  images: number;
  bytes: number;
}

export type MediaSort = 'createdAt,desc' | 'createdAt,asc' | 'name,asc' | 'sizeBytes,desc';

export const MEDIA_SORTS: { value: MediaSort; label: string }[] = [
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'createdAt,asc', label: 'Oldest first' },
  { value: 'name,asc', label: 'Name' },
  { value: 'sizeBytes,desc', label: 'Largest first' },
];

/** A folder; depth 1 is at the top, 3 the deepest. `images` counts only those directly in it. */
export interface MediaFolder {
  id: string;
  name: string;
  parentId: string | null;
  depth: number;
  images: number;
  pinned: boolean;
  version: number;
}

export interface FolderTree {
  folders: MediaFolder[];
  /** Images in no folder. */
  unfiled: number;
}

export const MEDIA_MAX_DEPTH = 3;
export const MEDIA_MAX_BULK = 100;

/** Which images to show: every one, those in no folder, or those directly in a folder. */
export type FolderScope = 'all' | 'none' | string;

export interface MediaQuery {
  page: number;
  size: number;
  sort: MediaSort;
  q?: string;
  type?: MediaType;
  folder?: FolderScope;
  pinned?: boolean;
}

const url = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const mediaApi = {
  list: (q: MediaQuery, signal?: AbortSignal) =>
    api.get<MediaAsset[]>(BASE, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: q.sort,
        q: q.q,
        filter: [
          q.type ? `type:eq:${q.type}` : undefined,
          q.folder && q.folder !== 'all' ? `folder:eq:${q.folder}` : undefined,
          q.pinned === undefined ? undefined : `pinned:eq:${q.pinned}`,
        ].filter((f): f is string => Boolean(f)),
      },
    }),
  usage: (signal?: AbortSignal) => api.get<MediaUsage>(`${BASE}/usage`, { signal }),
  get: (id: string, signal?: AbortSignal) => api.get<MediaAsset>(url(id), { signal }),
  upload: (files: File[], folderId?: string | null) => {
    const form = new FormData();
    files.forEach((f) => form.append('files', f));
    return api.post<UploadResult>(BASE, form, {
      timeoutMs: 300_000,
      query: { folderId: folderId ?? undefined },
    });
  },
  update: (id: string, version: number, name: string, altText: string | null) =>
    api.put<MediaAsset>(url(id), { version, name, altText }),
  resize: (id: string, width: number) => api.post<MediaAsset>(`${url(id)}/resize`, { width }),
  remove: (id: string) => api.delete<void>(url(id)),
  restore: (id: string) => api.post<MediaAsset>(`${url(id)}/restore`),
  move: (ids: string[], folderId: string | null) =>
    api.post<BulkResult>(`${BASE}/move`, { ids, folderId }),
  pin: (ids: string[], pinned: boolean) => api.post<BulkResult>(`${BASE}/pin`, { ids, pinned }),
  removeMany: (ids: string[]) => api.post<BulkResult>(`${BASE}/delete`, { ids }),
  folders: (signal?: AbortSignal) => api.get<FolderTree>(`${BASE}/folders`, { signal }),
  createFolder: (name: string, parentId: string | null) =>
    api.post<MediaFolder>(`${BASE}/folders`, { name, parentId }),
  renameFolder: (id: string, version: number, name: string) =>
    api.put<MediaFolder>(`${BASE}/folders/${encodeURIComponent(id)}`, { version, name }),
  deleteFolder: (id: string) =>
    api.delete<{ images: number; folders: number }>(`${BASE}/folders/${encodeURIComponent(id)}`),
  pinFolder: (id: string) => api.put<void>(`${BASE}/folders/${encodeURIComponent(id)}/pin`),
  unpinFolder: (id: string) => api.delete<void>(`${BASE}/folders/${encodeURIComponent(id)}/pin`),
  deleted: (page: number, size: number, signal?: AbortSignal) =>
    api.get<DeletedMedia[]>(`${BASE}/deleted`, { signal, query: { page, size } }),
};

/** 1.2 MB, 340 KB, 900 B. */
export function formatBytes(n: number): string {
  if (n >= 1024 * 1024 * 1024) return `${(n / 1024 / 1024 / 1024).toFixed(1)} GB`;
  if (n >= 1024 * 1024) return `${(n / 1024 / 1024).toFixed(1)} MB`;
  if (n >= 1024) return `${Math.round(n / 1024)} KB`;
  return `${n} B`;
}

export function typeLabel(contentType: string): string {
  const t = contentType.replace('image/', '') as MediaType;
  return MEDIA_TYPE_LABELS[t] ?? t.toUpperCase();
}

/** Why a picked file cannot be uploaded, before sending it; null when it may go. */
export function fileProblem(f: File): string | null {
  const name = f.name.toLowerCase();
  if (!/\.(jpe?g|png|gif|webp)$/.test(name)) return 'Only JPG, PNG, GIF and WebP images';
  if (f.size > MEDIA_MAX_FILE_BYTES) return 'Larger than 10 MB';
  if (f.size === 0) return 'The file is empty';
  return null;
}

/** The link that saves the original instead of showing it. */
export function downloadUrl(a: MediaAsset): string {
  return `${a.url}?download=true`;
}
