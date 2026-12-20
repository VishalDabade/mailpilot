/** Campaign reports (delivery-service) and contact, list and group reports (audience-service), T-03. */
import { api, getBlob } from '@/shared/api/client';
import { getDisplayPreferences } from '@/shared/ui/format';

export const REPORT_VIEW = 'analytics.report.view';
export const REPORT_EXPORT = 'analytics.report.export';

export interface Period {
  from: string;
  to: string;
}

export interface Metrics {
  recipients: number;
  sent: number;
  delivered: number;
  bounced: number;
  complained: number;
  unsubscribed: number;
  uniqueOpens: number;
  opens: number;
  uniqueClicks: number;
  clicks: number;
  /** Rates are 0..1; null when there is nothing to divide by. */
  deliveryRate: number | null;
  bounceRate: number | null;
  openRate: number | null;
  clickRate: number | null;
  clickToOpenRate: number | null;
  unsubscribeRate: number | null;
  complaintRate: number | null;
  /** People who wrote back (automatic answers left out), and their share of delivered emails. */
  replied: number;
  replyRate: number | null;
}

export interface CampaignRow {
  campaignId: string;
  name: string;
  sentAt: string | null;
  status: string;
  trackOpens: boolean;
  trackClicks: boolean;
  metrics: Metrics;
}

export interface CampaignDay {
  date: string;
  sent: number;
  opens: number;
  uniqueOpens: number;
  clicks: number;
  uniqueClicks: number;
  bounces: number;
  unsubscribes: number;
}

export interface CampaignReport {
  from: string;
  to: string;
  timeZone: string;
  totals: Metrics;
  days: CampaignDay[];
  campaigns: CampaignRow[];
  options: { campaignId: string; name: string }[];
}

export type ContactSource = 'MANUAL' | 'IMPORT' | 'FORM' | 'API';

export interface ContactFilter {
  source?: ContactSource;
  listId?: string;
  groupId?: string;
}

export interface ContactReport {
  from: string;
  to: string;
  timeZone: string;
  summary: {
    total: number;
    byStatus: Record<string, number>;
    added: number;
    deleted: number;
    unsubscribed: number;
    bounced: number;
    complained: number;
    active: number;
    activeRate: number | null;
  };
  days: { date: string; added: number; deleted: number; unsubscribed: number; total: number }[];
  sources: { source: ContactSource; contacts: number }[];
}

export interface AudienceRow {
  id: string;
  name: string;
  status: string | null;
  members: number;
  added: number;
  active: number;
  opened: number;
  clicked: number;
  activeRate: number | null;
}

/** The person's time zone (company settings, else the browser's): days are counted in it. */
export function reportZone(): string {
  return getDisplayPreferences()?.timezone ?? Intl.DateTimeFormat().resolvedOptions().timeZone;
}

const CAMPAIGNS = '/api/v1/delivery/reports/campaigns';
const AUDIENCE = '/api/v1/audience/reports';

function query(p: Period, extra: Record<string, string | undefined> = {}) {
  return { from: p.from, to: p.to, tz: reportZone(), ...extra };
}

export const reportApi = {
  campaigns: (p: Period, campaignId: string | undefined, signal?: AbortSignal) =>
    api.get<CampaignReport>(CAMPAIGNS, { query: query(p, { campaignId }), signal }),
  exportCampaigns: (p: Period, campaignId: string | undefined) =>
    getBlob(`${CAMPAIGNS}/export`, { query: query(p, { campaignId }) }),
  contacts: (p: Period, f: ContactFilter, signal?: AbortSignal) =>
    api.get<ContactReport>(`${AUDIENCE}/contacts`, { query: query(p, { ...f }), signal }),
  exportContacts: (p: Period, f: ContactFilter) =>
    getBlob(`${AUDIENCE}/contacts/export`, { query: query(p, { ...f }) }),
  audiences: (kind: 'lists' | 'groups', p: Period, signal?: AbortSignal) =>
    api.get<AudienceRow[]>(`${AUDIENCE}/${kind}`, { query: query(p), signal }),
  exportAudiences: (kind: 'lists' | 'groups', p: Period) =>
    getBlob(`${AUDIENCE}/${kind}/export`, { query: query(p) }),
};

/** "12.34%", or a dash when there is no rate. */
export function rate(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return `${(value * 100).toLocaleString(undefined, { maximumFractionDigits: 2 })}%`;
}

export function count(value: number): string {
  return value.toLocaleString();
}

export type RecipientShow =
  | 'ALL'
  | 'OPENED'
  | 'CLICKED'
  | 'NOT_OPENED'
  | 'BOUNCED'
  | 'UNSUBSCRIBED'
  | 'COMPLAINED';

export interface LinkClick {
  url: string;
  clicks: number;
  firstAt: string;
  lastAt: string;
}

export interface RecipientRow {
  messageId: string;
  contactId: string;
  email: string;
  status: string;
  sentAt: string | null;
  /** HARD, SOFT or BLOCKED when a bounce came back. */
  bounce: string | null;
  openedAt: string | null;
  opens: number;
  clickedAt: string | null;
  clicks: number;
  unsubscribedAt: string | null;
  links: LinkClick[];
}

export interface RecipientOverview {
  campaignId: string;
  name: string;
  recipients: number;
  links: { url: string; people: number; clicks: number }[];
}

export interface RecipientQuery {
  show: RecipientShow;
  q?: string;
  link?: string;
}

const recipientsOf = (campaignId: string) =>
  `${CAMPAIGNS}/${encodeURIComponent(campaignId)}/recipients`;

export const recipientApi = {
  overview: (campaignId: string, signal?: AbortSignal) =>
    api.get<RecipientOverview>(`${recipientsOf(campaignId)}/overview`, { signal }),
  list: (campaignId: string, f: RecipientQuery, page: number, signal?: AbortSignal) =>
    api.get<RecipientRow[]>(recipientsOf(campaignId), {
      query: { show: f.show, q: f.q, link: f.link, page, size: 20 },
      signal,
    }),
  export: (campaignId: string, f: RecipientQuery) =>
    getBlob(`${recipientsOf(campaignId)}/export`, {
      query: { show: f.show, q: f.q, link: f.link, tz: reportZone() },
    }),
};
