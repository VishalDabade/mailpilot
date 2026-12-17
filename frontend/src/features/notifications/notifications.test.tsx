import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { signIn } from '@/test/tokens';
import { timeAgo, type AppNotification, type NotificationPreference } from './api';
import { NotificationBell } from './NotificationBell';
import { NotificationPreferencesCard } from './NotificationPreferencesCard';
import { NotificationsPage } from './NotificationsPage';

const BASE = '/api/v1/platform/me';

const note = (id: string, title: string, read = false): AppNotification => ({
  id,
  kind: 'team.invitation_accepted',
  category: 'TEAM',
  title,
  body: `${title} body`,
  link: `/team/users/${id}`,
  createdAt: new Date(Date.now() - 5 * 60_000).toISOString(),
  readAt: read ? '2026-12-14T09:00:00Z' : null,
});

const pref = (over: Partial<NotificationPreference>): NotificationPreference => ({
  kind: 'team.invitation_accepted',
  category: 'TEAM',
  label: 'Invitation accepted',
  description: 'Someone you invited joined.',
  inApp: true,
  email: false,
  emailAvailable: true,
  locked: false,
  ...over,
});

beforeEach(() => {
  desktopScreen();
  signIn();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.useRealTimers();
  setSession(null);
});

describe('notification bell', () => {
  it('shows the unread count, the latest notifications, and opens one', async () => {
    let unread = 2;
    const requests = mockApi({
      [`GET ${BASE}/notifications/unread-count`]: () => ok({ count: unread }),
      [`GET ${BASE}/notifications`]: () =>
        ok({
          items: [note('n1', 'Ana joined'), note('n2', 'Old news', true)],
          nextBefore: null,
          unreadCount: unread,
        }),
      [`POST ${BASE}/notifications/n1/read`]: () => {
        unread = 1;
        return ok(note('n1', 'Ana joined', true));
      },
    });
    renderPage(<NotificationBell />);

    const bell = await screen.findByRole('button', { name: 'Notifications, 2 unread' });
    fireEvent.click(bell);
    const row = await screen.findByRole('button', { name: 'Unread: Ana joined' });
    expect(screen.getByRole('button', { name: 'Old news' })).toBeInTheDocument();
    expect(screen.getAllByText('5 min ago')).toHaveLength(2);

    fireEvent.click(row);
    expect(await screen.findByText('Other page')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/n1/read'))).toBe(
      true,
    );
  });

  it('marks everything read', async () => {
    let unread = 3;
    const requests = mockApi({
      [`GET ${BASE}/notifications/unread-count`]: () => ok({ count: unread }),
      [`GET ${BASE}/notifications`]: () =>
        ok({ items: [note('n1', 'Ana joined')], nextBefore: null, unreadCount: unread }),
      [`POST ${BASE}/notifications/read-all`]: () => {
        unread = 0;
        return ok({ updated: 3 });
      },
    });
    renderPage(<NotificationBell />);
    fireEvent.click(await screen.findByRole('button', { name: 'Notifications, 3 unread' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Mark all as read' }));

    expect(await screen.findByRole('button', { name: 'Notifications' })).toBeInTheDocument();
    expect(requests.filter((r) => r.url.pathname.endsWith('/read-all'))).toHaveLength(1);
  });

  it('asks again every minute and when the window gets focus, and stays quiet on errors', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let count = 0;
    let broken = false;
    mockApi({
      [`GET ${BASE}/notifications/unread-count`]: () =>
        broken ? { status: 500, body: {} } : ok({ count: ++count }),
    });
    renderPage(<NotificationBell />);
    expect(
      await screen.findByRole('button', { name: 'Notifications, 1 unread' }),
    ).toBeInTheDocument();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });
    expect(
      await screen.findByRole('button', { name: 'Notifications, 2 unread' }),
    ).toBeInTheDocument();

    fireEvent.focus(window);
    expect(
      await screen.findByRole('button', { name: 'Notifications, 3 unread' }),
    ).toBeInTheDocument();

    broken = true;
    fireEvent.focus(window);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(10);
    });
    expect(screen.getByRole('button', { name: 'Notifications, 3 unread' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});

describe('notifications page', () => {
  it('lists, filters to unread and loads more', async () => {
    const requests = mockApi({
      [`GET ${BASE}/notifications`]: ({ url }) => {
        if (url.searchParams.get('before') === 'n2') {
          return ok({ items: [note('n3', 'Third', true)], nextBefore: null, unreadCount: 1 });
        }
        if (url.searchParams.get('unreadOnly') === 'true') {
          return ok({ items: [note('n1', 'First')], nextBefore: null, unreadCount: 1 });
        }
        return ok({
          items: [note('n1', 'First'), note('n2', 'Second', true)],
          nextBefore: 'n2',
          unreadCount: 1,
        });
      },
    });
    renderPage(<NotificationsPage />, '/notifications');

    const list = await screen.findByRole('list', { name: 'Notifications' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(2);
    fireEvent.click(screen.getByRole('button', { name: 'Load more' }));
    expect(await screen.findByRole('button', { name: 'Third' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument();

    fireEvent.click(screen.getByText('Unread (1)'));
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Second' })).not.toBeInTheDocument(),
    );
    expect(screen.getByRole('button', { name: 'Unread: First' })).toBeInTheDocument();
    expect(requests.some((r) => r.url.searchParams.get('unreadOnly') === 'true')).toBe(true);
  });

  it('says when there is nothing', async () => {
    mockApi({
      [`GET ${BASE}/notifications`]: () => ok({ items: [], nextBefore: null, unreadCount: 0 }),
    });
    renderPage(<NotificationsPage />, '/notifications');
    expect(await screen.findByText('You have no notifications.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Mark all as read/ })).toBeDisabled();
  });
});

describe('notification preferences', () => {
  it('saves a switch at once and keeps security notices on', async () => {
    const requests = mockApi({
      [`GET ${BASE}/notification-preferences`]: () =>
        ok([
          pref({
            kind: 'security.password_changed',
            category: 'SECURITY',
            label: 'Password changed',
            emailAvailable: false,
            locked: true,
          }),
          pref({}),
        ]),
      [`PUT ${BASE}/notification-preferences`]: () => ok([pref({ email: true })]),
    });
    renderPage(<NotificationPreferencesCard />);

    expect(
      await screen.findByRole('switch', { name: 'In the app: Password changed' }),
    ).toBeDisabled();
    expect(screen.getByText('Always')).toBeInTheDocument();
    const email = screen.getByRole('switch', { name: 'Email: Invitation accepted' });
    expect(email).not.toBeChecked();

    fireEvent.click(email);
    await waitFor(() =>
      expect(screen.getByRole('switch', { name: 'Email: Invitation accepted' })).toBeChecked(),
    );
    const put = requests.find((r) => r.method === 'PUT');
    expect(put?.body).toEqual({
      preferences: [{ kind: 'team.invitation_accepted', inApp: true, email: true }],
    });
  });
});

describe('timeAgo', () => {
  const now = Date.parse('2026-12-14T12:00:00Z');
  const fmt = () => 'formatted';
  it('reads like people talk', () => {
    expect(timeAgo('2026-12-14T11:59:40Z', fmt, now)).toBe('Just now');
    expect(timeAgo('2026-12-14T11:45:00Z', fmt, now)).toBe('15 min ago');
    expect(timeAgo('2026-12-14T09:00:00Z', fmt, now)).toBe('3 h ago');
    expect(timeAgo('2026-12-13T09:00:00Z', fmt, now)).toBe('Yesterday');
    expect(timeAgo('2026-12-10T09:00:00Z', fmt, now)).toBe('formatted');
  });
});
