/** The dashboard (module.md section 1, T-04): one call to each service for its own figures. */
import { api } from '@/shared/api/client';
import type { Campaign, CampaignStatus } from '@/features/campaigns/campaignApi';
import {
  reportZone,
  type CampaignDay,
  type ContactReport,
  type Metrics,
  type Period,
} from '@/features/reports/reportApi';

export const DASHBOARD_VIEW = 'dashboard.overview.view';

/** Sending figures of the period (delivery-service). */
export interface DeliveryOverview {
  from: string;
  to: string;
  timeZone: string;
  campaignsSent: number;
  totals: Metrics;
  days: CampaignDay[];
  /** Emails a provider accepted since the first of this month. */
  sentThisMonth: number;
  monthStart: string;
}

/** A contact activity entry with the contact it is about. */
export interface RecentContact {
  id: string;
  contactId: string;
  email: string;
  type: string;
  occurredAt: string;
  actorName: string;
  details: Record<string, unknown>;
}

/** Contact figures of the period (audience-service). */
export interface AudienceOverview {
  from: string;
  to: string;
  timeZone: string;
  summary: ContactReport['summary'];
  days: ContactReport['days'];
  /** Null when the person may not see contacts. */
  recent: RecentContact[] | null;
}

/** Campaigns by status and what is next (campaign-service); archived ones left out. */
export interface CampaignOverview {
  total: number;
  byStatus: Record<CampaignStatus, number>;
  scheduled: Campaign[];
  drafts: Campaign[];
  failed: Campaign[];
  recent: Campaign[];
}

const query = (p: Period) => ({ from: p.from, to: p.to, tz: reportZone() });

export const dashboardApi = {
  delivery: (p: Period, signal?: AbortSignal) =>
    api.get<DeliveryOverview>('/api/v1/delivery/dashboard', { signal, query: query(p) }),
  audience: (p: Period, signal?: AbortSignal) =>
    api.get<AudienceOverview>('/api/v1/audience/dashboard', { signal, query: query(p) }),
  campaigns: (signal?: AbortSignal) =>
    api.get<CampaignOverview>('/api/v1/campaigns/overview', { signal }),
};
