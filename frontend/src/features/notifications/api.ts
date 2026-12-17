/** Your notifications and which ones you get (platform-service, F-06). */
import { api } from '@/shared/api/client';

const BASE = '/api/v1/platform/me';

export type NotificationCategory = 'SECURITY' | 'TEAM' | 'AUDIENCE' | 'CAMPAIGN' | 'DELIVERABILITY';

export interface AppNotification {
  id: string;
  kind: string;
  category: NotificationCategory;
  title: string;
  body: string;
  /** A path in the app, or null. */
  link: string | null;
  createdAt: string;
  readAt: string | null;
}

export interface NotificationPage {
  items: AppNotification[];
  /** Pass as `before` for the next page; null on the last page. */
  nextBefore: string | null;
  unreadCount: number;
}

export interface NotificationPreference {
  kind: string;
  category: NotificationCategory;
  label: string;
  description: string;
  inApp: boolean;
  email: boolean;
  /** False when the email about it is sent from elsewhere (e.g. password changes). */
  emailAvailable: boolean;
  /** A security notice: cannot be switched off. */
  locked: boolean;
}

export interface PreferenceChoice {
  kind: string;
  inApp: boolean;
  email: boolean;
}

export const notificationsApi = {
  list: (q: { before?: string; unreadOnly?: boolean; size?: number }, signal?: AbortSignal) =>
    api.get<NotificationPage>(`${BASE}/notifications`, {
      signal,
      query: { before: q.before, unreadOnly: q.unreadOnly || undefined, size: q.size },
    }),
  unreadCount: (signal?: AbortSignal) =>
    api.get<{ count: number }>(`${BASE}/notifications/unread-count`, { signal }),
  markRead: (id: string) =>
    api.post<AppNotification>(`${BASE}/notifications/${encodeURIComponent(id)}/read`),
  markAllRead: () => api.post<{ updated: number }>(`${BASE}/notifications/read-all`),
  preferences: (signal?: AbortSignal) =>
    api.get<NotificationPreference[]>(`${BASE}/notification-preferences`, { signal }),
  choose: (preferences: PreferenceChoice[]) =>
    api.put<NotificationPreference[]>(`${BASE}/notification-preferences`, { preferences }),
};

export const CATEGORY_LABELS: Record<NotificationCategory, string> = {
  SECURITY: 'Security',
  TEAM: 'Team',
  AUDIENCE: 'Audience',
  CAMPAIGN: 'Campaigns',
  DELIVERABILITY: 'Deliverability',
};

/** Told when notifications were read here, so the bell and the page stay in step. */
const CHANGED = 'mailpilot:notifications-changed';

export function notificationsChanged(): void {
  window.dispatchEvent(new Event(CHANGED));
}

export function onNotificationsChanged(listener: () => void): () => void {
  window.addEventListener(CHANGED, listener);
  return () => window.removeEventListener(CHANGED, listener);
}

/** "Just now", "5 min ago", "3 h ago", "Yesterday", or the date and time. */
export function timeAgo(iso: string, format: (iso: string) => string, now = Date.now()): string {
  const minutes = Math.floor((now - new Date(iso).getTime()) / 60_000);
  if (minutes < 1) return 'Just now';
  if (minutes < 60) return `${minutes} min ago`;
  if (minutes < 24 * 60) return `${Math.floor(minutes / 60)} h ago`;
  if (minutes < 48 * 60) return 'Yesterday';
  return format(iso);
}
