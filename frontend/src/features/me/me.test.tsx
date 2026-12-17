import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { deviceName } from './device';
import { CHANGE_PASSWORD_URL, ProfilePage } from './ProfilePage';

const me = {
  id: ADMIN_CLAIMS.sub,
  email: 'admin@mailpilot.local',
  name: 'Super Admin',
  roles: ['SUPER_ADMIN'],
  permissions: ['access.user.view'],
  permissionScopes: [],
  lastLoginAt: '2026-12-14T08:00:00Z',
  passwordChangedAt: '2026-12-14T07:55:00Z',
};

const session = (id: string, ua: string) => ({
  id,
  userId: me.id,
  userName: me.name,
  userEmail: me.email,
  signedInAt: '2026-12-14T08:00:00Z',
  lastActiveAt: '2026-12-14T09:00:00Z',
  expiresAt: '2026-12-14T17:00:00Z',
  ip: '127.0.0.1',
  userAgent: ua,
});

/** The Preferences card on the profile (platform-service, F-04). */
const display = { timeZone: 'UTC', language: 'en-GB', dateFormat: 'YYYY_MM_DD', timeFormat: 'H24' };
const PREFERENCE_CALLS = {
  'GET /api/v1/platform/me/notification-preferences': () => ok([]),
  'GET /api/v1/platform/me/preferences': () =>
    ok({
      own: { timeZone: null, language: null, dateFormat: null, timeFormat: null },
      company: display,
      effective: display,
      companyName: 'Acme',
      version: 0,
    }),
  'GET /api/v1/platform/settings/options': () =>
    ok({
      languages: [],
      dateFormats: [],
      timeFormats: [],
      industries: [],
      countries: [],
      timeZones: ['UTC'],
    }),
};

const CHROME = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/130.0 Safari/537.36';
const SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Version/18.0 Safari/604.1';

beforeEach(() => {
  desktopScreen();
  signIn();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('deviceName', () => {
  it('names browser and system', () => {
    expect(deviceName(CHROME)).toBe('Chrome on Windows');
    expect(deviceName(SAFARI)).toBe('Safari on iOS');
    expect(deviceName(null)).toBe('Unknown device');
  });
});

describe('ProfilePage', () => {
  it('shows the account, sessions and sign-ins, and links to the change-password page', async () => {
    mockApi({
      ...PREFERENCE_CALLS,
      'GET /api/v1/identity/me': () => ok(me),
      'GET /api/v1/identity/me/sessions': () => ok([session('a', CHROME), session('b', SAFARI)]),
      'GET /api/v1/identity/me/sign-ins': () =>
        ok(
          [
            {
              id: 'e1',
              userId: me.id,
              occurredAt: '2026-12-14T08:00:00Z',
              outcome: 'SIGN_OUT',
              ip: '127.0.0.1',
              userAgent: CHROME,
            },
          ],
          { page: 0, size: 20, totalElements: 1, totalPages: 1 },
        ),
    });
    renderPage(<ProfilePage />, '/profile');

    expect(await screen.findByText('admin@mailpilot.local')).toBeInTheDocument();
    expect(await screen.findByText('Safari on iOS')).toBeInTheDocument();
    expect(screen.getByText('Signed out')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Change name/ })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Save preferences' })).toBeDisabled();
    expect(screen.getByRole('link', { name: /Change password/ })).toHaveAttribute(
      'href',
      CHANGE_PASSWORD_URL,
    );
    expect(CHANGE_PASSWORD_URL).toBe('http://localhost:9081/account/password');
  });

  it('ends a session and reloads the list', async () => {
    let ended = false;
    const requests = mockApi({
      ...PREFERENCE_CALLS,
      'GET /api/v1/identity/me': () => ok(me),
      'GET /api/v1/identity/me/sessions': () =>
        ok(ended ? [session('a', CHROME)] : [session('a', CHROME), session('b', SAFARI)]),
      'GET /api/v1/identity/me/sign-ins': () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      'DELETE /api/v1/identity/me/sessions/b': () => {
        ended = true;
        return { status: 204 };
      },
    });
    renderPage(<ProfilePage />, '/profile');

    fireEvent.click(await screen.findByRole('button', { name: 'End session on Safari on iOS' }));
    fireEvent.click(await screen.findByRole('button', { name: 'End session' }));

    await waitFor(() => expect(screen.queryByText('Safari on iOS')).not.toBeInTheDocument());
    expect(requests.some((r) => r.method === 'DELETE')).toBe(true);
  });
});
