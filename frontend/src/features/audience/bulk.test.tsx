import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { ContactRow } from './api';
import type { BulkAction } from './bulkApi';
import { BulkActionsPage } from './BulkActionsPage';
import { ContactsPage } from './ContactsPage';
import { DeletedContactsPage } from './DeletedContactsPage';

const BASE = '/api/v1/audience';
const BULKER = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.contact.view',
    'audience.contact.bulk_update',
    'audience.contact.delete',
    'audience.tag.view',
  ],
};

const ANA: ContactRow = {
  id: 'c1',
  email: 'ana@example.com',
  firstName: 'Ana',
  lastName: 'Silva',
  phone: null,
  company: 'Acme',
  jobTitle: null,
  state: null,
  country: null,
  city: null,
  status: 'SUBSCRIBED',
  tags: [],
  custom: {},
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-14T08:00:00Z',
  updatedAt: '2026-12-14T09:00:00Z',
};
const VIP = {
  id: 't1',
  name: 'VIP',
  color: 'gold',
  contacts: 0,
  version: 0,
  createdAt: '2026-12-14T08:00:00Z',
};
const DONE: BulkAction = {
  id: 'b1',
  action: 'ADD_TAGS',
  description: 'Add tag VIP',
  selection: '1 contact chosen',
  status: 'DONE',
  total: 1,
  processed: 1,
  changed: 1,
  skipped: 0,
  message: null,
  cancelRequested: false,
  ownerId: 'u1',
  ownerName: 'Super Admin',
  createdAt: '2026-12-15T09:00:00Z',
  startedAt: '2026-12-15T09:00:00Z',
  finishedAt: '2026-12-15T09:00:01Z',
};
const contactsPage = (total: number) => ({
  [`GET ${BASE}/fields`]: () => ok([]),
  [`GET ${BASE}/tags`]: () => ok([VIP]),
  [`GET ${BASE}/contacts/filters`]: () =>
    ok({
      statuses: [],
      countries: [],
      owners: [],
      tags: [{ id: 't1', name: 'VIP', color: 'gold' }],
    }),
  [`GET ${BASE}/contacts`]: () =>
    ok([ANA], { page: 0, size: 20, totalElements: total, totalPages: Math.ceil(total / 20) }),
  'GET /api/v1/platform/settings/options': () =>
    ok({
      languages: [],
      dateFormats: [],
      timeFormats: [],
      industries: [],
      countries: [],
      timeZones: ['UTC'],
    }),
});

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('bulk actions on the contact list', () => {
  it('adds a tag to the chosen contacts', async () => {
    signIn(BULKER);
    const requests = mockApi({
      ...contactsPage(1),
      [`POST ${BASE}/contacts/bulk`]: () => ok(DONE),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getAllByRole('checkbox')[1] as HTMLElement);
    fireEvent.click(await screen.findByRole('button', { name: /^Bulk actions/ }));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Add tags' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Tags' }));
    fireEvent.click(
      await waitFor(() => {
        const option = document.querySelector('.ant-select-item-option[title="VIP"]');
        if (!option) throw new Error('VIP not shown');
        return option;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add tags' }));

    expect(await screen.findByText('Add tag VIP: 1 changed, 0 skipped.')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      action: 'ADD_TAGS',
      params: { tagIds: ['t1'] },
      contactIds: ['c1'],
    });
  });

  it('deletes every contact the filters find', async () => {
    signIn(BULKER);
    const requests = mockApi({
      ...contactsPage(50),
      [`POST ${BASE}/contacts/bulk`]: () =>
        ok({ ...DONE, action: 'DELETE', description: 'Delete', total: 50, changed: 50 }),
    });
    renderPage(<ContactsPage />, '/contacts?status=SUBSCRIBED', '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getAllByRole('checkbox')[1] as HTMLElement);
    fireEvent.click(await screen.findByText('Choose all 50 that match'));
    expect(screen.getByText('All 50 matching contacts chosen')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Bulk actions/ }));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Delete 50 contacts' }));

    expect(await screen.findByText('Delete: 50 changed, 0 skipped.')).toBeInTheDocument();
    const post = requests.find((r) => r.method === 'POST');
    expect(post?.url.searchParams.getAll('filter')).toEqual(['status:eq:SUBSCRIBED']);
    expect(post?.body).toEqual({ action: 'DELETE', params: {} });
  });
});

describe('bulk action history', () => {
  it('shows progress and cancels a running action', async () => {
    signIn(BULKER);
    const running: BulkAction = {
      ...DONE,
      id: 'b2',
      description: 'Unsubscribe: asked by phone',
      selection: 'Contacts matching: Status is Subscribed',
      status: 'RUNNING',
      total: 4000,
      processed: 1000,
      changed: 990,
      skipped: 10,
    };
    const requests = mockApi({
      [`GET ${BASE}/contacts/bulk`]: () =>
        ok([running, DONE], { page: 0, size: 20, totalElements: 2, totalPages: 1 }),
      [`POST ${BASE}/contacts/bulk/b2/cancel`]: () => ok({ ...running, cancelRequested: true }),
    });
    renderPage(<BulkActionsPage />, '/contacts/bulk?action=b2', '/contacts/bulk');

    expect(await screen.findByText('Unsubscribe: asked by phone')).toBeInTheDocument();
    expect(screen.getByText('990 changed, 10 skipped')).toBeInTheDocument();
    expect(screen.getByText('25%')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Cancel action' }));
    await waitFor(() =>
      expect(requests.some((r) => r.url.pathname.endsWith('/b2/cancel'))).toBe(true),
    );
  });
});

describe('deleted contacts', () => {
  it('restores the chosen contacts and names the ones it could not', async () => {
    signIn(BULKER);
    const deleted = (id: string, email: string) => ({
      id,
      email,
      name: null,
      deletedAt: '2026-12-14T08:00:00Z',
      removedForGoodAt: '2027-01-13T08:00:00Z',
    });
    const requests = mockApi({
      [`GET ${BASE}/contacts/deleted`]: () =>
        ok([deleted('c1', 'ana@example.com'), deleted('c2', 'bo@example.com')], {
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
        }),
      [`POST ${BASE}/contacts/deleted/restore`]: () =>
        ok({ restored: 1, conflicts: ['bo@example.com'], skipped: 0 }),
    });
    renderPage(<DeletedContactsPage />, '/contacts/deleted');

    await screen.findByText('ana@example.com');
    fireEvent.click(screen.getAllByRole('checkbox')[0] as HTMLElement);
    fireEvent.click(await screen.findByRole('button', { name: /Restore chosen/ }));

    expect(await screen.findByText('1 restored.')).toBeInTheDocument();
    expect(await screen.findByText(/1 not restored.*bo@example.com/)).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      contactIds: ['c1', 'c2'],
    });
  });
});
