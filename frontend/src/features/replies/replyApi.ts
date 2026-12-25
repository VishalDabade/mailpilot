/** Replies to campaign emails, found in the senders' mailboxes (delivery-service). */
import { api } from '@/shared/api/client';

export const REPLY_VIEW = 'campaign.reply.view';
export const REPLY_SEND = 'campaign.reply.send';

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
  /** Over 2 MB: its text was kept, its attachments stayed in the mailbox. */
  tooLarge: boolean;
  /**
   * HEADER: it names our email; SUBJECT: it came from an address we emailed and answers that email's
   * subject; ADDRESS: it came from an address we emailed (the last email sent there); MANUAL: chosen by a
   * person.
   */
  matchedBy: 'HEADER' | 'SUBJECT' | 'ADDRESS' | 'MANUAL';
  mailboxAddress: string;
  answeredSubject: string | null;
  answeredAt: string | null;
  /** Answers sent from MailPilot, oldest first. */
  answers: Answer[];
  /** Who the reply was addressed to; empty when not known. */
  to: string[];
  cc: string[];
  /** Who Reply all answers: the sender and everyone else on the reply, without our own addresses. */
  replyAll: { to: string[]; cc: string[] };
}

/** An email template used in an answer: its style sheet and its body, filled in for the contact. */
export interface ReplyDesign {
  css: string;
  html: string;
}

export interface Answer {
  id: string;
  fromEmail: string;
  /** Addresses separated by commas. */
  toEmail: string;
  cc: string | null;
  bcc: string | null;
  subject: string;
  text: string;
  /** The formatted answer (cleaned), without the quoted reply. */
  html: string | null;
  status: 'SENT' | 'FAILED';
  error: string | null;
  sentByName: string | null;
  sentAt: string;
}

/** What the reply editor sends: the HTML is cleaned by the server before it goes out. */
export interface AnswerDraft {
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string;
  html: string;
  /** A template shown below the text. */
  design?: ReplyDesign;
}

/** A campaign email sent to the person who replied, that the reply can be moved to. */
export interface Candidate {
  messageId: string;
  campaignId: string;
  campaignName: string;
  subject: string;
  sentAt: string;
  current: boolean;
}

export interface Option {
  id: string;
  name: string;
  replies: number;
}

/** A sender mailbox in the folder list. */
export interface MailboxOption {
  id: string;
  name: string;
  /** Its sign-in name, usually the From address replies come back to. */
  address: string;
  /** Replies from people (automatic ones left out). */
  replies: number;
  unread: number;
}

export interface Filters {
  mailboxes: MailboxOption[];
  campaigns: Option[];
  /** Automatic replies (out of office and the like), shown under Other. */
  automatic: number;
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
  /** Only automatic replies (the Other tab). */
  autoOnly?: boolean;
}

/** One email in the Sent folder: a campaign email to one contact, or an answer sent from MailPilot. */
export interface SentRow {
  kind: 'CAMPAIGN' | 'ANSWER';
  /** The campaign email, or the answer. */
  id: string;
  /** For an answer: the reply it answers. */
  replyId: string | null;
  campaignId: string;
  campaignName: string;
  contactId: string;
  fromEmail: string | null;
  toEmail: string;
  subject: string;
  status: string;
  sentAt: string;
  openedAt: string | null;
  clickedAt: string | null;
  /** For a campaign email: the replies from people it got. */
  replies: number;
}

/** A campaign email as its contact got it (unsubscribe link disabled), with the replies it got. */
export interface SentDetail {
  id: string;
  campaignId: string;
  campaignName: string;
  contactId: string;
  fromEmail: string | null;
  fromName: string | null;
  toEmail: string;
  subject: string;
  status: string;
  sentAt: string;
  openedAt: string | null;
  clickedAt: string | null;
  /** Null when the campaign's HTML is gone. */
  html: string | null;
  replies: ReplyRow[];
}

export interface SentQuery {
  page: number;
  size: number;
  search?: string;
  mailboxId?: string;
  contactId?: string;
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
        autoOnly: q.autoOnly ? true : undefined,
      },
    }),
  get: (id: string, signal?: AbortSignal) => api.get<ReplyDetail>(one(id), { signal }),
  summary: (signal?: AbortSignal) => api.get<{ unread: number }>(`${BASE}/summary`, { signal }),
  filters: (signal?: AbortSignal) => api.get<Filters>(`${BASE}/filters`, { signal }),
  markRead: (id: string) => api.put<ReplyRow>(`${one(id)}/read`),
  markUnread: (id: string) => api.delete<ReplyRow>(`${one(id)}/read`),
  candidates: (id: string, signal?: AbortSignal) =>
    api.get<Candidate[]>(`${one(id)}/candidates`, { signal }),
  reassign: (id: string, messageId: string) =>
    api.put<ReplyDetail>(`${one(id)}/campaign`, { messageId }),
  /** A template's HTML made ready for the answer: filled in for the contact, and cleaned. */
  template: (id: string, html: string) => api.post<ReplyDesign>(`${one(id)}/template`, { html }),
  answer: (id: string, body: AnswerDraft) => api.post<ReplyDetail>(`${one(id)}/answer`, body),
  /** The Sent folder: campaign emails sent to contacts and answers sent from MailPilot, newest first. */
  sent: (q: SentQuery, signal?: AbortSignal) =>
    api.get<SentRow[]>(`${BASE}/sent`, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        q: q.search || undefined,
        mailboxId: q.mailboxId,
        contactId: q.contactId,
      },
    }),
  sentEmail: (id: string, signal?: AbortSignal) =>
    api.get<SentDetail>(`${BASE}/sent/${encodeURIComponent(id)}`, { signal }),
  /** The campaign email a reply answers, as its contact got it. */
  original: (id: string, signal?: AbortSignal) =>
    api.get<SentDetail>(`${one(id)}/original`, { signal }),
};

const CHANGED = 'mailpilot:replies-changed';

/** Tells the menu badge that read state changed. */
export function repliesChanged(): void {
  window.dispatchEvent(new Event(CHANGED));
}

export function onRepliesChanged(listener: () => void): () => void {
  window.addEventListener(CHANGED, listener);
  return () => window.removeEventListener(CHANGED, listener);
}

const EMAIL = /^[^\s@<>()",;:\\[\]]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$/;

/** Whether an address looks valid (the server checks again). */
export function isEmail(value: string): boolean {
  return EMAIL.test(value.trim());
}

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
