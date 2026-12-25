import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Providers } from '@/app/Providers';
import { HomePage } from '@/pages/HomePage';
import { api } from '@/shared/api/client';
import { RequireAuth } from '@/shared/auth/RequireAuth';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok } from '@/test/render';
import { desktopScreen, phoneScreen } from '@/test/screen';
import { ADMIN_CLAIMS, MANAGER_CLAIMS, signIn } from '@/test/tokens';
import { AppShell } from './AppShell';
import { activeNavItem, NAV_ITEMS, visibleNavItems, type NavItem } from './navigation';

function renderApp(path = '/') {
  return render(
    <Providers>
      <MemoryRouter
        initialEntries={[path]}
        future={{ v7_startTransition: true, v7_relativeSplatPath: true }}
      >
        <Routes>
          <Route
            path="/"
            element={
              <RequireAuth>
                <AppShell />
              </RequireAuth>
            }
          >
            <Route index element={<HomePage />} />
          </Route>
        </Routes>
      </MemoryRouter>
    </Providers>,
  );
}

// the entries, without the section headings (which open and close)
const menuLabels = () =>
  screen
    .queryAllByRole('menuitem')
    .filter((m) => !m.classList.contains('ant-menu-submenu-title'))
    .map((m) => m.textContent?.trim() ?? '');

describe('app shell', () => {
  beforeEach(() => {
    desktopScreen();
    mockApi({
      'GET /api/v1/platform/me/notifications/unread-count': () => ok({ count: 0 }),
      // the dashboard's campaigns, for people who may see campaigns
      'GET /api/v1/campaigns/overview': () =>
        ok({ total: 0, byStatus: {}, scheduled: [], drafts: [], failed: [], recent: [] }),
    });
  });
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    setSession(null);
    sessionStorage.clear();
    localStorage.clear();
    phoneScreen();
  });

  it('asks a new visitor to sign in', () => {
    renderApp();
    expect(screen.getByRole('heading', { name: 'Sign in to MailPilot' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Sign in$/ })).toBeEnabled();
  });

  it('shows the signed-in user and the menu entries their permissions allow', () => {
    signIn(ADMIN_CLAIMS);
    renderApp();

    expect(screen.getByRole('heading', { name: 'Welcome, Super Admin' })).toBeInTheDocument();
    expect(menuLabels()).toEqual(['Dashboard', 'Users', 'Roles', 'System admin']);
    expect(screen.getByRole('menuitem', { name: /Dashboard/ })).toHaveClass(
      'ant-menu-item-selected',
    );
  });

  it('shows a campaign manager only their modules', () => {
    signIn(MANAGER_CLAIMS);
    renderApp();
    expect(menuLabels()).toEqual([
      'Dashboard',
      'All contacts',
      'All campaigns',
      'Scheduled',
      'Drafts',
    ]);
    expect(screen.queryByText('Users')).not.toBeInTheDocument();
  });

  it('collapses the sidebar and remembers it', () => {
    signIn(MANAGER_CLAIMS);
    renderApp();
    fireEvent.click(screen.getByRole('button', { name: 'Collapse menu' }));
    expect(screen.getByRole('button', { name: 'Expand menu' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );
    expect(localStorage.getItem('mailpilot.sider.collapsed')).toBe('1');
  });

  it('folds a menu section away and remembers it; the open page keeps its section open', () => {
    signIn(MANAGER_CLAIMS);
    localStorage.setItem('mailpilot.sider.closedSections', JSON.stringify(['Main']));
    renderApp();
    const heading = (name: string) =>
      screen
        .getAllByRole('menuitem')
        .find(
          (m) => m.classList.contains('ant-menu-submenu-title') && m.textContent?.trim() === name,
        );
    // all sections start open; Main is remembered as closed, but the dashboard is open, so it shows
    expect(heading('Main')).toHaveAttribute('aria-expanded', 'true');
    expect(heading('Campaigns')).toHaveAttribute('aria-expanded', 'true');

    fireEvent.click(heading('Campaigns')!);
    expect(heading('Campaigns')).toHaveAttribute('aria-expanded', 'false');
    expect(JSON.parse(localStorage.getItem('mailpilot.sider.closedSections') ?? '[]')).toEqual([
      'Main',
      'Campaigns',
    ]);

    fireEvent.click(heading('Campaigns')!);
    expect(heading('Campaigns')).toHaveAttribute('aria-expanded', 'true');
  });

  it('signs out from the account menu', async () => {
    signIn(MANAGER_CLAIMS);
    const assign = vi.fn();
    vi.spyOn(window, 'location', 'get').mockReturnValue({ ...window.location, assign } as Location);
    renderApp();

    fireEvent.click(screen.getByRole('button', { name: 'Account menu' }));
    fireEvent.click(await screen.findByText('Sign out'));

    expect(new URL(assign.mock.calls[0]?.[0] as string).pathname).toBe('/connect/logout');
  });

  it('offers to sign in again when the API rejects the session', async () => {
    signIn(MANAGER_CLAIMS);
    renderApp();
    expect(screen.queryByText(/session has expired/)).not.toBeInTheDocument();

    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('{}', { status: 401 }));
    await act(async () => {
      await api.get('/api/v1/anything').catch(() => undefined);
    });

    expect(screen.getByRole('alert')).toHaveTextContent('Your session has expired');
    expect(screen.getByRole('button', { name: 'Sign in again' })).toBeInTheDocument();
  });

  it('signs a newly activated user in without the sign-in screen', async () => {
    const assign = vi.fn();
    vi.spyOn(window, 'location', 'get').mockReturnValue({ ...window.location, assign } as Location);
    renderApp('/?welcome=1');

    expect(screen.getByRole('heading', { name: 'Signing you in…' })).toBeInTheDocument();
    await vi.waitFor(() => expect(assign).toHaveBeenCalled());
    expect(new URL(assign.mock.calls[0]?.[0] as string).pathname).toBe('/oauth2/authorize');
    const pending = JSON.parse(sessionStorage.getItem('mailpilot.oauth.pending') ?? '{}') as {
      returnTo?: string;
    };
    expect(pending.returnTo).toBe('/?welcome=1');
  });

  it('uses a drawer menu on phones', async () => {
    phoneScreen();
    signIn(MANAGER_CLAIMS);
    renderApp();
    expect(menuLabels()).toEqual([]); // no sidebar
    fireEvent.click(screen.getByRole('button', { name: 'Open menu' }));
    await waitFor(() => expect(menuLabels()).toContain('All contacts'));
  });
});

describe('navigation', () => {
  const items: NavItem[] = [
    { to: '/', label: 'Dashboard', icon: 'dashboard', section: 'Main', step: 'T-04' },
    {
      to: '/contacts',
      label: 'All contacts',
      icon: 'contacts',
      section: 'Contacts',
      anyPermission: ['audience.contact.view'],
      step: 'A-01',
    },
    {
      to: '/team/users',
      label: 'Users',
      icon: 'users',
      section: 'Team & roles',
      anyPermission: ['access.user.view'],
      step: 'F-02',
    },
  ];

  it('shows only entries the user has a permission for', () => {
    const { user } = signIn(MANAGER_CLAIMS);
    expect(visibleNavItems(user, items).map((i) => i.label)).toEqual(['Dashboard', 'All contacts']);
    setSession(null);
  });

  it('highlights the section of nested pages', () => {
    expect(activeNavItem('/contacts/123', NAV_ITEMS)?.label).toBe('All contacts');
    expect(activeNavItem('/contacts/imports', NAV_ITEMS)?.label).toBe('Import / export');
    expect(activeNavItem('/', NAV_ITEMS)?.label).toBe('Dashboard');
    expect(activeNavItem('/contactsx', NAV_ITEMS)).toBeUndefined();
  });

  it('names a build step for every menu entry', () => {
    expect(NAV_ITEMS.every((i) => /^[A-Z]{1,2}-\d{2}$/.test(i.step))).toBe(true);
  });
});
