/** Who an email to some lists, groups and segments reaches, and group and list overviews (audience-service). */
import { api } from '@/shared/api/client';
import type { ContactStatus } from './api';

const BASE = '/api/v1/audience';

/** The most lists, groups and segments one selection may name (of each, chosen and left out each). */
export const RECIPIENT_MAX_CHOSEN = 20;

export interface RecipientSelection {
  lists: string[];
  groups: string[];
  excludeLists: string[];
  excludeGroups: string[];
  segments: string[];
  excludeSegments: string[];
}

export const EMPTY_SELECTION: RecipientSelection = {
  lists: [],
  groups: [],
  excludeLists: [],
  excludeGroups: [],
  segments: [],
  excludeSegments: [],
};

export interface ChosenSource {
  id: string;
  kind: 'LIST' | 'GROUP' | 'SEGMENT';
  name: string;
  contacts: number;
}

export interface RecipientCount {
  chosen: ChosenSource[];
  excludedFrom: ChosenSource[];
  /** Contacts of the chosen lists, groups and segments, once per list, group or segment. */
  memberships: number;
  /** The extra times a contact is in more than one. */
  duplicates: number;
  unique: number;
  /** In an excluded list or group. */
  excluded: number;
  /** Per status other than SUBSCRIBED: never sent to. */
  notSubscribed: Partial<Record<ContactStatus, number>>;
  /** Who will receive: subscribed, not excluded, each once. */
  eligible: number;
}

export interface Recipient {
  id: string;
  email: string;
  firstName: string | null;
  lastName: string | null;
  company: string | null;
  ownerName: string | null;
}

export interface GrowthPoint {
  /** First day of the day or week (UTC), yyyy-mm-dd. */
  start: string;
  added: number;
  removed: number;
}

export interface AudienceOverview {
  total: number;
  eligible: number;
  byStatus: Record<ContactStatus, number>;
  bySource: Record<string, number>;
  days: number;
  bucket: 'DAY' | 'WEEK';
  added: number;
  removed: number;
  growth: GrowthPoint[];
}

export const OVERVIEW_PERIODS = [30, 90, 365] as const;
export type OverviewPeriod = (typeof OVERVIEW_PERIODS)[number];

export function hasChoice(s: RecipientSelection): boolean {
  return s.lists.length > 0 || s.groups.length > 0 || s.segments.length > 0;
}

export const recipientsApi = {
  count: (s: RecipientSelection, signal?: AbortSignal) =>
    api.post<RecipientCount>(`${BASE}/recipients/count`, s, { signal }),
  preview: (s: RecipientSelection, q: string, page: number, size: number, signal?: AbortSignal) =>
    api.post<Recipient[]>(`${BASE}/recipients/preview`, s, {
      signal,
      query: { q: q || undefined, page, size },
    }),
  overview: (kind: 'lists' | 'groups', id: string, days: number, signal?: AbortSignal) =>
    api.get<AudienceOverview>(`${BASE}/${kind}/${encodeURIComponent(id)}/overview`, {
      signal,
      query: { days },
    }),
};

/** How members came in, in words. */
export const SOURCE_LABELS: Record<string, string> = {
  MANUAL: 'Added by hand',
  LIST: 'From a list',
  COPY: 'Copied group',
  MOVE: 'Moved in',
  IMPORT: 'Import',
  FORM: 'Signup form',
  API: 'API',
};
