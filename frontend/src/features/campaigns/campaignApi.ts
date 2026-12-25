/** Campaigns (campaign-service, D-03). Sending comes with D-04, scheduling with D-06. */
import dayjs from 'dayjs';
import { api } from '@/shared/api/client';
import { EMPTY_SELECTION, type RecipientSelection } from '@/features/audience/recipientApi';
import { templatesApi } from '@/features/content/templateApi';

const BASE = '/api/v1/campaigns';

export const CAMPAIGN_PERMS = {
  view: 'campaign.campaign.view',
  create: 'campaign.campaign.create',
  update: 'campaign.campaign.update',
  delete: 'campaign.campaign.delete',
} as const;

export type CampaignStatus =
  | 'DRAFT'
  | 'SCHEDULED'
  | 'PROCESSING'
  | 'SENDING'
  | 'SENT'
  | 'PAUSED'
  | 'CANCELLED'
  | 'FAILED';

export const STATUS_FILTERS: { value: CampaignStatus | 'ARCHIVED'; label: string }[] = [
  { value: 'DRAFT', label: 'Draft' },
  { value: 'SCHEDULED', label: 'Scheduled' },
  { value: 'SENDING', label: 'Sending' },
  { value: 'SENT', label: 'Sent' },
  { value: 'PAUSED', label: 'Paused' },
  { value: 'CANCELLED', label: 'Cancelled' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'ARCHIVED', label: 'Archived' },
];

export type SendMode = 'NOW' | 'SCHEDULED';

export interface Checklist {
  to: boolean;
  from: boolean;
  subject: boolean;
  sendTime: boolean;
  content: boolean;
}

export interface Campaign {
  id: string;
  name: string;
  description: string | null;
  type: 'REGULAR';
  status: CampaignStatus;
  archived: boolean;
  recipients: RecipientSelection;
  /** The count when the recipients were saved; counted again when sending. */
  recipientsEstimate: number | null;
  recipientsSummary: string | null;
  senderId: string | null;
  fromName: string | null;
  fromEmail: string | null;
  replyTo: string | null;
  subject: string | null;
  previewText: string | null;
  /** Open and click tracking (T-02); the company switches must be on too. */
  tracking: { opens: boolean; clicks: boolean };
  sendMode: SendMode;
  scheduledAt: string | null;
  timeZone: string | null;
  /** The campaign's own email in content-service. */
  contentId: string | null;
  ownerId: string;
  ownerName: string;
  updatedByName: string;
  createdAt: string;
  updatedAt: string;
  checklist: Checklist;
  /** How many of the five sections are done. */
  done: number;
  version: number;
  /** Null until Send is pressed. */
  sending: Sending | null;
}

export interface Sending {
  requestedAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  /** Recipients found when sending started. */
  total: number | null;
  sent: number | null;
  failed: number | null;
  failureReason: string | null;
}

export interface Changes {
  setup?: { name: string; description: string | null };
  recipients?: { audience: RecipientSelection; estimate: number | null; summary: string | null };
  from?: {
    senderId: string | null;
    name: string | null;
    email: string | null;
    replyTo: string | null;
  };
  subject?: { subject: string | null; previewText: string | null };
  sendTime?: { mode: SendMode; scheduledAt: string | null; timeZone: string | null };
  content?: { contentId: string | null };
  tracking?: { opens?: boolean; clicks?: boolean };
}

export type CampaignSort = 'updatedAt,desc' | 'createdAt,desc' | 'name,asc' | 'scheduledAt,asc';

export interface CampaignQuery {
  page: number;
  size: number;
  sort: CampaignSort;
  q?: string;
  status?: CampaignStatus | 'ARCHIVED';
  mine?: boolean;
}

const url = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const campaignsApi = {
  list: (q: CampaignQuery, signal?: AbortSignal) =>
    api.get<Campaign[]>(BASE, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: q.sort,
        q: q.q,
        filter: [q.status ? `status:eq:${q.status}` : null, q.mine ? 'owner:eq:me' : null].filter(
          (f): f is string => f !== null,
        ),
      },
    }),
  get: (id: string, signal?: AbortSignal) => api.get<Campaign>(url(id), { signal }),
  create: (name?: string) => api.post<Campaign>(BASE, { name }),
  update: (id: string, version: number, changes: Changes) =>
    api.put<Campaign>(url(id), { version, ...changes }),
  /** Sends a finished draft now (D-04): it becomes Processing, then Sending and Sent. */
  send: (id: string, version: number) => api.post<Campaign>(`${url(id)}/send`, { version }),
  /** Schedules a finished draft for its Send time (D-06). */
  schedule: (id: string, version: number) => api.post<Campaign>(`${url(id)}/schedule`, { version }),
  reschedule: (id: string, version: number, scheduledAt: string, timeZone: string) =>
    api.put<Campaign>(`${url(id)}/schedule`, { version, scheduledAt, timeZone }),
  /** Takes it off the schedule: a draft again. */
  unschedule: (id: string, version: number) =>
    api.delete<Campaign>(`${url(id)}/schedule`, { query: { version } }),
  pause: (id: string) => api.post<Campaign>(`${url(id)}/pause`),
  resume: (id: string) => api.post<Campaign>(`${url(id)}/resume`),
  cancel: (id: string) => api.post<Campaign>(`${url(id)}/cancel`),
  archive: (id: string, archived: boolean) =>
    api.put<Campaign>(`${url(id)}/archived`, { archived }),
  remove: (id: string) => api.delete<void>(url(id)),
  /** A new draft; its email is copied first so the copy has its own. */
  duplicate: async (c: Campaign) => {
    const created = await api.post<Campaign>(`${url(c.id)}/copy`, { contentId: null });
    if (!c.contentId) return created;
    const email = await templatesApi.copyTo(c.contentId, created.data.id, created.data.name);
    return campaignsApi.update(created.data.id, created.data.version, {
      content: { contentId: email.data.template.id },
    });
  },
  /** Deletes the draft, then its email (an email left behind stays out of every list). */
  removeWithEmail: async (c: Campaign) => {
    await campaignsApi.remove(c.id);
    if (c.contentId) {
      try {
        await templatesApi.remove(c.contentId);
      } catch {
        // already gone, or not allowed: it is hidden either way
      }
    }
  },
};

/** "Email campaign · Dec 16, 2026, 10:42 AM": the name a new campaign starts with. */
/**
 * The name a new campaign starts with, the same for everyone whatever their browser's language:
 * "Email campaign · 25 Dec 2026, 10:40" (day, short month, year, 24-hour time).
 */
export function defaultCampaignName(now = new Date()): string {
  return `Email campaign · ${dayjs(now).locale('en').format('D MMM YYYY, HH:mm')}`;
}

export function selectionOf(c: Campaign): RecipientSelection {
  return { ...EMPTY_SELECTION, ...c.recipients };
}

/** "2 lists · 1 group, leaving out 1 segment". */
export function describeSelection(s: RecipientSelection): string {
  const part = (n: number, one: string) => (n ? `${n} ${one}${n === 1 ? '' : 's'}` : null);
  const sent = [
    part(s.lists.length, 'list'),
    part(s.groups.length, 'group'),
    part(s.segments.length, 'segment'),
  ]
    .filter(Boolean)
    .join(' · ');
  const out = s.excludeLists.length + s.excludeGroups.length + s.excludeSegments.length;
  return out ? `${sent}, leaving out ${out}` : sent;
}

/** The IANA time zones the browser knows, the browser's own first. */
export function timeZones(): string[] {
  const own = Intl.DateTimeFormat().resolvedOptions().timeZone;
  let all: string[] = [];
  try {
    all =
      (Intl as unknown as { supportedValuesOf?: (k: string) => string[] }).supportedValuesOf?.(
        'timeZone',
      ) ?? [];
  } catch {
    all = [];
  }
  return [own, ...all.filter((z) => z !== own)];
}
