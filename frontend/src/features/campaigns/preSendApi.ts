/** Checks before sending a campaign (D-05, delivery-service). */
import { api } from '@/shared/api/client';

export type CheckGroup = 'SUBJECT' | 'SENDER' | 'CONTENT' | 'LINKS' | 'IMAGES' | 'SPAM';
export type CheckLevel = 'OK' | 'WARN' | 'FAIL';
/** READY: nothing to fix; WARNINGS: may be sent, worth a look; BLOCKED: fix the failures first. */
export type CheckVerdict = 'READY' | 'WARNINGS' | 'BLOCKED';

export interface CheckItem {
  group: CheckGroup;
  level: CheckLevel;
  title: string;
  detail: string | null;
}

export interface CheckReport {
  verdict: CheckVerdict;
  failures: number;
  warnings: number;
  /** How many different web addresses were opened. */
  linksChecked: number;
  checkedAt: string;
  items: CheckItem[];
}

export interface CheckInput {
  html: string;
  subject: string | null;
  previewText: string | null;
  senderId: string | null;
}

export const GROUP_LABELS: Record<CheckGroup, string> = {
  SUBJECT: 'Subject and preview text',
  SENDER: 'Sender',
  CONTENT: 'Content',
  LINKS: 'Links',
  IMAGES: 'Images',
  SPAM: 'Spam filters',
};

export const preSendApi = {
  check: (input: CheckInput, signal?: AbortSignal) =>
    api.post<CheckReport>('/api/v1/delivery/pre-send-checks', input, { signal }),
};
