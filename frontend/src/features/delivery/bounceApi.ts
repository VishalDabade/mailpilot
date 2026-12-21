/** Bounces and spam complaints, and the mailboxes they are read from (T-01, delivery-service). */
import { api } from '@/shared/api/client';
import type { SmtpSecurity } from './providerApi';

export type BounceKind = 'HARD' | 'SOFT' | 'BLOCKED' | 'COMPLAINT';
export type RateLevel = 'OK' | 'WARN' | 'FAIL' | 'NONE';
/**
 * PASSWORD, or an app registered in Microsoft Entra: GRAPH reads through Microsoft Graph, MICROSOFT over IMAP
 * (XOAUTH2).
 */
export type MailboxAuth = 'PASSWORD' | 'MICROSOFT' | 'GRAPH';

/** Signs in as an app; the saved secret is its client secret. */
export const viaMicrosoft = (auth: MailboxAuth) => auth !== 'PASSWORD';

/** Microsoft 365's IMAP server, used for every MICROSOFT mailbox. */
export const MICROSOFT_IMAP = {
  host: 'outlook.office365.com',
  port: 993,
  security: 'SSL' as SmtpSecurity,
};

export interface BounceMailbox {
  id: string;
  name: string;
  host: string;
  port: number;
  security: SmtpSecurity;
  username: string;
  folder: string;
  enabled: boolean;
  authMethod: MailboxAuth;
  /** With MICROSOFT or GRAPH: the Directory (tenant) ID and the Application (client) ID. */
  tenantId: string | null;
  clientId: string | null;
  /** A password, or with MICROSOFT or GRAPH the app's client secret, is saved. */
  hasPassword: boolean;
  checkedAt: string | null;
  /** The last read worked; null: not read yet. */
  checkOk: boolean | null;
  checkMessage: string | null;
  reportsFound: number;
  repliesFound: number;
  version: number;
}

export interface MailboxInput {
  name: string;
  host: string;
  port: number | null;
  security: SmtpSecurity;
  username: string;
  /** The password, or with MICROSOFT or GRAPH the client secret. Empty when changing: keep the saved one. */
  password: string;
  folder: string;
  enabled: boolean;
  authMethod: MailboxAuth;
  tenantId: string;
  clientId: string;
}

export interface ReadResult {
  ok: boolean;
  emailsRead: number;
  reportsFound: number;
  repliesFound: number;
  message: string;
  mailbox: BounceMailbox;
}

export interface Bounce {
  id: string;
  kind: BounceKind;
  email: string;
  campaignId: string | null;
  fromDomain: string | null;
  statusCode: string | null;
  diagnostic: string | null;
  source: 'SMTP' | 'MAILBOX' | 'WEBHOOK';
  /** The address was put on the suppression list because of it. */
  suppressed: boolean;
  occurredAt: string;
}

export interface DomainRates {
  domain: string;
  days: number;
  sent: number;
  hard: number;
  soft: number;
  blocked: number;
  complaints: number;
  /** Fractions: 0.02 is 2%. */
  bounceRate: number;
  blockedRate: number;
  complaintRate: number;
  level: RateLevel;
  advice: string | null;
}

export const KIND_LABELS: Record<BounceKind, string> = {
  HARD: 'Hard bounce',
  SOFT: 'Soft bounce',
  BLOCKED: 'Blocked',
  COMPLAINT: 'Spam complaint',
};

export const KIND_HELP: Record<BounceKind, string> = {
  HARD: 'The address does not exist. It is suppressed at once.',
  SOFT: 'Refused for now (mailbox full, server busy). Suppressed after 3 on different campaigns within 30 days.',
  BLOCKED:
    'Refused as spam or by the receiving server’s policy. About your sender, not the address: the address is kept.',
  COMPLAINT: 'The person marked the email as spam. Suppressed at once.',
};

/** IMAP: SSL/TLS on 993 is usual. */
export const IMAP_SECURITY: { value: SmtpSecurity; label: string; port: number }[] = [
  { value: 'SSL', label: 'SSL/TLS', port: 993 },
  { value: 'STARTTLS', label: 'STARTTLS', port: 143 },
  { value: 'NONE', label: 'None', port: 143 },
];

export const percent = (fraction: number, digits = 1) =>
  `${(fraction * 100).toLocaleString(undefined, { maximumFractionDigits: digits })}%`;

const MAILBOXES = '/api/v1/delivery/bounce-mailboxes';

export const bounceApi = {
  mailboxes: (signal?: AbortSignal) => api.get<BounceMailbox[]>(MAILBOXES, { signal }),
  addMailbox: (input: MailboxInput) => api.post<BounceMailbox>(MAILBOXES, input),
  updateMailbox: (m: BounceMailbox, input: MailboxInput) =>
    api.put<BounceMailbox>(`${MAILBOXES}/${encodeURIComponent(m.id)}`, {
      ...input,
      version: m.version,
    }),
  removeMailbox: (m: BounceMailbox) => api.delete<void>(`${MAILBOXES}/${encodeURIComponent(m.id)}`),
  read: (m: BounceMailbox) => api.post<ReadResult>(`${MAILBOXES}/${encodeURIComponent(m.id)}/read`),
  list: (
    q: { page: number; size: number; kind?: BounceKind; search?: string },
    signal?: AbortSignal,
  ) =>
    api.get<Bounce[]>('/api/v1/delivery/bounces', {
      signal,
      query: { page: q.page, size: q.size, kind: q.kind, q: q.search },
    }),
  rates: (signal?: AbortSignal) =>
    api.get<DomainRates[]>('/api/v1/delivery/bounces/rates', { signal }),
};
