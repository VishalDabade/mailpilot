/** Segments: contacts picked by saved rules (audience-service, A-06). */
import { api } from '@/shared/api/client';
import type { ActivityPage, ContactStatus } from './api';

const BASE = '/api/v1/audience/segments';

export const SEGMENT_PERMS = {
  view: 'audience.segment.view',
  create: 'audience.segment.create',
  update: 'audience.segment.update',
  delete: 'audience.segment.delete',
} as const;

/** Groups can go this many levels deep, the outer one included. */
export const SEGMENT_MAX_DEPTH = 3;
export const SEGMENT_MAX_CONDITIONS = 50;

export type SegmentKind = 'DYNAMIC' | 'STATIC';
export type Match = 'ALL' | 'ANY';

export type FieldKind =
  | 'TEXT'
  | 'COUNTRY'
  | 'STATUS'
  | 'SOURCE'
  | 'OWNER'
  | 'DATE'
  | 'DAY'
  | 'NUMBER'
  | 'BOOLEAN'
  | 'CHOICE'
  | 'LIST'
  | 'GROUP'
  | 'TAG'
  /** Campaigns sent, opened or clicked (T-04); values are campaign ids. */
  | 'ENGAGEMENT'
  /** Links clicked in campaigns (T-04). */
  | 'LINK';

export type Op =
  | 'IS'
  | 'IS_NOT'
  | 'CONTAINS'
  | 'NOT_CONTAINS'
  | 'STARTS_WITH'
  | 'ENDS_WITH'
  | 'IN'
  | 'NOT_IN'
  | 'EQ'
  | 'NEQ'
  | 'GT'
  | 'GTE'
  | 'LT'
  | 'LTE'
  | 'BETWEEN'
  | 'ON'
  | 'BEFORE'
  | 'AFTER'
  | 'IN_LAST'
  | 'MORE_THAN_AGO'
  | 'NOT_IN_LAST'
  | 'NONE_OF_LAST'
  | 'IS_TRUE'
  | 'IS_FALSE'
  | 'IS_EMPTY'
  | 'IS_NOT_EMPTY';

/** A group of conditions, or one condition. Values are text: dates yyyy-mm-dd, ids as UUIDs. */
export interface RuleGroup {
  match: Match;
  conditions: Rule[];
}
export interface RuleCondition {
  field: string;
  op: Op;
  values: string[];
}
export type Rule = RuleGroup | RuleCondition;

export function isGroup(r: Rule): r is RuleGroup {
  return 'conditions' in r;
}

/** What a condition can look at, as the server offers it. */
export interface FieldDef {
  key: string;
  label: string;
  category: string;
  kind: FieldKind;
  ops: Op[];
  choices: string[];
}

export interface SegmentRow {
  id: string;
  name: string;
  description: string | null;
  kind: SegmentKind;
  conditions: number;
  contacts: number;
  /** Subscribed and not suppressed: who an email to the segment reaches. */
  eligible: number;
  snapshotAt: string | null;
  ownerId: string;
  ownerName: string;
  createdAt: string;
  updatedAt: string;
}

export interface Segment extends SegmentRow {
  definition: RuleGroup;
  /** Conditions that no longer make sense (say on a deleted field); they match no one. */
  problems: string[];
  version: number;
}

export interface SegmentOption {
  id: string;
  name: string;
  kind: SegmentKind;
}

/** A campaign sent, to choose in engagement conditions (T-04). */
export interface EngagementCampaign {
  id: string;
  name: string;
  sentAt: string;
}

export interface SegmentCount {
  matching: number;
  eligible: number;
  byStatus: Record<ContactStatus, number>;
}

export interface SegmentContact {
  id: string;
  email: string;
  firstName: string | null;
  lastName: string | null;
  company: string | null;
  status: ContactStatus;
  ownerName: string | null;
}

export interface SegmentPreview {
  count: SegmentCount;
  contacts: SegmentContact[];
}

export type SegmentSort = 'name' | 'createdAt' | 'updatedAt';

export interface SegmentQuery {
  page: number;
  size: number;
  sort: SegmentSort;
  direction: 'asc' | 'desc';
  q?: string;
  kind?: SegmentKind;
}

export interface SegmentInput {
  name: string;
  description: string | null;
  kind: SegmentKind;
  definition: RuleGroup;
}

const url = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const segmentsApi = {
  list: (q: SegmentQuery, signal?: AbortSignal) =>
    api.get<SegmentRow[]>(BASE, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: `${q.sort},${q.direction}`,
        q: q.q,
        filter: q.kind ? `kind:eq:${q.kind}` : undefined,
      },
    }),
  all: (signal?: AbortSignal) => api.get<SegmentOption[]>(`${BASE}/all`, { signal }),
  fields: (signal?: AbortSignal) => api.get<FieldDef[]>(`${BASE}/fields`, { signal }),
  campaigns: (signal?: AbortSignal) =>
    api.get<EngagementCampaign[]>(`${BASE}/campaigns`, { signal }),
  preview: (definition: RuleGroup, signal?: AbortSignal) =>
    api.post<SegmentPreview>(`${BASE}/preview`, { definition }, { signal, query: { size: 10 } }),
  get: (id: string, signal?: AbortSignal) => api.get<Segment>(url(id), { signal }),
  contacts: (id: string, q: string, page: number, size: number, signal?: AbortSignal) =>
    api.get<SegmentContact[]>(`${url(id)}/contacts`, {
      signal,
      query: { q: q || undefined, page, size },
    }),
  activity: (id: string, before?: string, signal?: AbortSignal) =>
    api.get<ActivityPage>(`${url(id)}/activity`, { signal, query: { before } }),
  create: (s: SegmentInput) => api.post<Segment>(BASE, s),
  update: (id: string, version: number, s: SegmentInput) =>
    api.put<Segment>(url(id), { version, ...s }),
  copy: (id: string) => api.post<Segment>(`${url(id)}/copy`),
  refresh: (id: string) => api.post<Segment>(`${url(id)}/refresh`),
  remove: (id: string) => api.delete<void>(url(id)),
};

export const KIND_LABELS: Record<SegmentKind, string> = {
  DYNAMIC: 'Dynamic',
  STATIC: 'Static',
};

export const KIND_HELP: Record<SegmentKind, string> = {
  DYNAMIC: 'Worked out each time it is used, so it follows your contacts as they change.',
  STATIC:
    'Keeps the contacts that match when you save it. Refresh it to work out its contacts again.',
};

/** How many values a comparison takes: 0, 1, 2 (between) or many. */
export function arity(op: Op): 0 | 1 | 2 | 'many' {
  switch (op) {
    case 'IS_TRUE':
    case 'IS_FALSE':
    case 'IS_EMPTY':
    case 'IS_NOT_EMPTY':
      return 0;
    case 'BETWEEN':
      return 2;
    case 'IN':
    case 'NOT_IN':
      return 'many';
    default:
      return 1;
  }
}

const MEMBERSHIP: FieldKind[] = ['LIST', 'GROUP', 'TAG'];

const ENGAGEMENT_LABELS: Partial<Record<Op, string>> = {
  IN: 'any of the campaigns',
  NOT_IN: 'none of the campaigns',
  IN_LAST: 'a campaign in the last',
  NOT_IN_LAST: 'no campaign in the last',
  NONE_OF_LAST: 'none of their last',
  IS_NOT_EMPTY: 'a campaign, ever',
  IS_EMPTY: 'no campaign, ever',
};

/** A comparison in words, for the field it applies to. */
export function opLabel(op: Op, kind: FieldKind): string {
  const member = MEMBERSHIP.includes(kind);
  if (kind === 'ENGAGEMENT' && ENGAGEMENT_LABELS[op]) return ENGAGEMENT_LABELS[op];
  if (kind === 'LINK' && op === 'NOT_CONTAINS') return 'never contains';
  switch (op) {
    case 'IS':
      return 'is';
    case 'IS_NOT':
      return 'is not';
    case 'CONTAINS':
      return 'contains';
    case 'NOT_CONTAINS':
      return 'does not contain';
    case 'STARTS_WITH':
      return 'starts with';
    case 'ENDS_WITH':
      return 'ends with';
    case 'IN':
      return member ? 'is in any of' : 'is any of';
    case 'NOT_IN':
      return member ? 'is in none of' : 'is none of';
    case 'EQ':
      return 'equals';
    case 'NEQ':
      return 'does not equal';
    case 'GT':
      return 'is more than';
    case 'GTE':
      return 'is at least';
    case 'LT':
      return 'is less than';
    case 'LTE':
      return 'is at most';
    case 'BETWEEN':
      return 'is between';
    case 'ON':
      return 'is on';
    case 'BEFORE':
      return 'is before';
    case 'AFTER':
      return 'is after';
    case 'IN_LAST':
      return 'is in the last';
    case 'MORE_THAN_AGO':
      return 'is more than';
    case 'NOT_IN_LAST':
      return 'is not in the last';
    case 'NONE_OF_LAST':
      return 'is none of the last';
    case 'IS_TRUE':
      return 'is yes';
    case 'IS_FALSE':
      return 'is no';
    case 'IS_EMPTY':
      return 'is empty';
    case 'IS_NOT_EMPTY':
      return 'is not empty';
  }
}

/** Words after the value: "7 days" in "is in the last 7 days". */
export function opSuffix(op: Op): string | null {
  if (op === 'IN_LAST' || op === 'NOT_IN_LAST') return 'days';
  if (op === 'NONE_OF_LAST') return 'campaigns';
  if (op === 'MORE_THAN_AGO') return 'days ago';
  return null;
}

export function newCondition(field: FieldDef): RuleCondition {
  return { field: field.key, op: field.ops[0] ?? 'IS', values: [] };
}

export function emptyRules(): RuleGroup {
  return { match: 'ALL', conditions: [] };
}

export function countConditions(r: Rule): number {
  return isGroup(r) ? r.conditions.reduce((n, c) => n + countConditions(c), 0) : 1;
}

/** Whether every condition has the values its comparison needs (the server checks the rest). */
export function isComplete(r: Rule): boolean {
  if (isGroup(r)) return r.conditions.every(isComplete);
  const a = arity(r.op);
  const filled = r.values.filter((v) => v.trim() !== '').length;
  return a === 'many' ? filled > 0 : filled === a;
}
