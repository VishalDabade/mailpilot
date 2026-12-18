/** How a campaign's send goes, and its sending log (delivery-service, D-04). */
import { api } from '@/shared/api/client';

export type SendStatus =
  | 'WAITING'
  | 'READY'
  | 'SENDING'
  | 'PAUSED'
  | 'SENT'
  | 'FAILED'
  | 'CANCELLED';
export type MessageStatus =
  | 'QUEUED'
  | 'SENDING'
  | 'SENT'
  | 'DEFERRED'
  | 'FAILED'
  | 'BOUNCED'
  | 'COMPLAINED'
  | 'CANCELLED';

export interface SendSummary {
  sendId: string;
  campaignId: string;
  status: SendStatus;
  fromEmail: string | null;
  fromName: string | null;
  providerName: string | null;
  total: number;
  /** Not sent yet (queued or being sent). */
  queued: number;
  /** Accepted by the email provider. */
  sent: number;
  /** Refused for now; tried again later. */
  deferred: number;
  failed: number;
  /** Refused because of the address, at once or reported later (T-01). */
  bounced: number;
  /** Delivered, then marked as spam by the person. */
  complained: number;
  /** Not sent because the send was cancelled. */
  cancelled: number;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  failureReason: string | null;
}

export interface SentMessage {
  id: string;
  email: string;
  status: MessageStatus;
  attempts: number;
  sentAt: string | null;
  /** When a deferred email is tried again. */
  nextAttemptAt: string | null;
  lastError: string | null;
  /** The provider's answer when it accepted the email. */
  reply: string | null;
  updatedAt: string;
  /** First open by a person (T-02); a click counts as an open. */
  openedAt: string | null;
  opens: number;
  clickedAt: string | null;
  clicks: number;
}

/** A name and how many people (devices, browsers, countries). */
export interface PeopleCount {
  name: string;
  people: number;
}

export interface TrackedLink {
  number: number;
  /** As in the email; {{variables}} are filled in per person. */
  url: string;
  people: number;
  clicks: number;
}

/** Opens and clicks of a campaign (T-02); people only, machines counted apart. */
export interface Engagement {
  trackOpens: boolean;
  trackClicks: boolean;
  sent: number;
  opened: number;
  opens: number;
  clicked: number;
  clicks: number;
  /** Image loads by Apple Mail Privacy Protection, scanners and other programs. */
  machineOpens: number;
  /** Link checks by security scanners and other programs. */
  machineClicks: number;
  links: TrackedLink[];
  devices: PeopleCount[];
  browsers: PeopleCount[];
  countries: PeopleCount[];
}

export const MESSAGE_STATUS_LABELS: Record<MessageStatus, string> = {
  QUEUED: 'Waiting',
  SENDING: 'Sending',
  SENT: 'Sent',
  DEFERRED: 'Trying again',
  FAILED: 'Failed',
  BOUNCED: 'Bounced',
  COMPLAINED: 'Marked as spam',
  CANCELLED: 'Not sent',
};

const url = (campaignId: string) => `/api/v1/delivery/campaigns/${encodeURIComponent(campaignId)}`;

export const sendingApi = {
  summary: (campaignId: string, signal?: AbortSignal) =>
    api.get<SendSummary>(`${url(campaignId)}/send`, { signal }),
  engagement: (campaignId: string, signal?: AbortSignal) =>
    api.get<Engagement>(`${url(campaignId)}/engagement`, { signal }),
  log: (
    campaignId: string,
    q: { page: number; size: number; status?: MessageStatus; search?: string },
    signal?: AbortSignal,
  ) =>
    api.get<SentMessage[]>(`${url(campaignId)}/messages`, {
      signal,
      query: { page: q.page, size: q.size, status: q.status, q: q.search },
    }),
};
