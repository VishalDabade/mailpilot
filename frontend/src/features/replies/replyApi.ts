/** Replies to campaign emails, found in the senders' mailboxes (delivery-service). */
import { api } from '@/shared/api/client';

export const REPLY_VIEW = 'campaign.reply.view';

export interface ReplyRow {
  id: string;
  fromEmail: string;
  fromName: string | null;
  subject: string | null;
  /** The first lines that are not quoted from the email answered. */
  snippet: string | null;
  campaignId: string;
  campaignName: string;
  contactId: string;
  mailboxId: string;
  mailboxName: string;
  /** Out of office or another automatic answer. */
  autoReply: boolean;
  hasAttachments: boolean;
  receivedAt: string;
  read: boolean;
}

export interface Attachment {
  name: string;
  /** Bytes; -1 when unknown. */
  size: number;
}

export interface ReplyDetail {
  reply: ReplyRow;
  text: string | null;
  /** Shown only in a sandboxed frame: no scripts, remote images only when asked. */
  html: string | null;
  attachments: Attachment[];
  /** Too large to keep: only its headers were read. */
  tooLarge: boolean;
  /** HEADER: it names our email; ADDRESS: it came from an address we emailed. */
  matchedBy: 'HEADER' | 'ADDRESS';
  mailboxAddress: string;
  answeredSubject: string | null;
  answeredAt: string | null;
}

export interface Option {
  id: string;
  name: string;
  replies: number;
}

export interface Filters {
  mailboxes: Option[];
  campaigns: Option[];
}

export interface ReplyQuery {
  page: number;
  size: number;
  search?: string;
  mailboxId?: string;
  campaignId?: string;
  unread?: boolean;
  /** Include automatic replies. */
  auto?: boolean;
}

const BASE = '/api/v1/delivery/replies';
const one = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const replyApi = {
  list: (q: ReplyQuery, signal?: AbortSignal) =>
    api.get<ReplyRow[]>(BASE, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        q: q.search || undefined,
        mailboxId: q.mailboxId,
        campaignId: q.campaignId,
        unread: q.unread ? true : undefined,
        auto: q.auto === false ? false : undefined,
      },
    }),
  get: (id: string, signal?: AbortSignal) => api.get<ReplyDetail>(one(id), { signal }),
  summary: (signal?: AbortSignal) => api.get<{ unread: number }>(`${BASE}/summary`, { signal }),
  filters: (signal?: AbortSignal) => api.get<Filters>(`${BASE}/filters`, { signal }),
  markRead: (id: string) => api.put<ReplyRow>(`${one(id)}/read`),
  markUnread: (id: string) => api.delete<ReplyRow>(`${one(id)}/read`),
};

/** A file size in words: 1.2 MB, 340 KB. */
export function fileSize(bytes: number): string {
  if (bytes < 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toLocaleString(undefined, { maximumFractionDigits: 1 })} MB`;
}

/** The email's remote images (http and https), which stay blocked until asked. */
export function hasRemoteImages(html: string | null): boolean {
  return !!html && /<img[^>]+src\s*=\s*["']?https?:/i.test(html);
}

/**
 * The reply's HTML as a page for a sandboxed frame: a content security policy allows no scripts, no
 * requests and, unless `images`, no remote images (they can tell the sender you read it); links open in
 * a new tab.
 */
export function framedHtml(html: string, images: boolean): string {
  const csp = [
    "default-src 'none'",
    "style-src 'unsafe-inline'",
    `img-src data: cid:${images ? ' https: http:' : ''}`,
    'font-src data:',
  ].join('; ');
  return (
    '<!doctype html><html><head><meta charset="utf-8">' +
    `<meta http-equiv="Content-Security-Policy" content="${csp}">` +
    '<base target="_blank">' +
    '<style>body{font-family:system-ui,-apple-system,Segoe UI,sans-serif;font-size:14px;line-height:1.5;' +
    'color:#0f172a;margin:12px;overflow-wrap:anywhere}img{max-width:100%;height:auto}' +
    'blockquote{margin:0 0 0 8px;padding-left:8px;border-left:2px solid #e5e7eb;color:#64748b}</style>' +
    `</head><body>${html}</body></html>`
  );
}
