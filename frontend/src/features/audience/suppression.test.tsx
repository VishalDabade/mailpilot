import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { ContactRow } from './api';
import { ContactsPage } from './ContactsPage';
import type { Suppression } from './suppressionApi';
import { SuppressionPage } from './SuppressionPage';

const BASE = '/api/v1/audience';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: [
    'deliverability.suppression.view',
    'deliverability.suppression.create',
    'deliverability.suppression.delete',
    'deliverability.suppression.import',
    'deliverability.suppression.export',
  ],
};
const ROW: Suppression = {
  email: 'gone@example.com',
  reason: 'HARD_BOUNCE',
  source: 'IMPORT',
  note: 'Old tool',
  createdAt: '2026-12-15T09:00:00Z',
  createdBy: 'u1',
  createdByName: 'Mia Manager',
};
const PAGE = { page: 0, size: 20, totalElements: 1, totalPages: 1 };
const LIST = {
  [`GET ${BASE}/suppressions`]: () => ok([ROW], PAGE),
  [`GET ${BASE}/suppressions/imports`]: () => ok([], { ...PAGE, totalElements: 0 }),
};

function option(title: string): HTMLElement {
  const el = document.querySelector(`.ant-select-item-option[title="${title}"]`);
  if (!el) throw new Error(`${title} not shown`);
  return el as HTMLElement;
}

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('suppression list', () => {
  it('lists, filters by reason and suppresses pasted addresses', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIST,
      [`POST ${BASE}/suppressions`]: () =>
        ok({ added: 2, already: 0, invalid: ['nope'], contactsChanged: 1 }),
    });
    renderPage(<SuppressionPage />, '/deliverability/suppression');

    expect(await screen.findByText('gone@example.com')).toBeInTheDocument();
    expect(screen.getByText('Hard bounce')).toBeInTheDocument();
    expect(screen.getByText('Import')).toBeInTheDocument();

    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by reason' }));
    await waitFor(() => option('Spam complaint'));
    fireEvent.click(option('Spam complaint'));
    await waitFor(() =>
      expect(
        requests.some((r) => r.url.searchParams.getAll('filter').includes('reason:eq:COMPLAINT')),
      ).toBe(true),
    );

    fireEvent.click(screen.getByRole('button', { name: /Suppress addresses/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Email addresses' }), {
      target: { value: 'a@example.com, b@example.com\nnope' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Suppress' }));

    expect(await screen.findByText('2 added, 1 contacts changed.')).toBeInTheDocument();
    expect(await screen.findByText(/1 not added, not email addresses: nope/)).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      emails: ['a@example.com', 'b@example.com', 'nope'],
      reason: 'MANUAL',
    });
  });

  it('lifts an address only with a reason, and shows its history', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIST,
      [`POST ${BASE}/suppressions/lift`]: () => ok({ lifted: 1, notOnList: 0, contactsChanged: 1 }),
      [`GET ${BASE}/suppressions/history`]: () =>
        ok([
          {
            id: 'e1',
            email: 'gone@example.com',
            action: 'ADDED',
            reason: 'HARD_BOUNCE',
            source: 'IMPORT',
            note: 'Old tool',
            occurredAt: '2026-12-15T09:00:00Z',
            actorName: 'Mia Manager',
          },
        ]),
    });
    renderPage(<SuppressionPage />, '/deliverability/suppression');

    fireEvent.click(await screen.findByRole('button', { name: /History of gone@example.com/ }));
    expect(await screen.findByText('Suppressed: Hard bounce')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Lift' }));
    const dialog = await waitFor(() => {
      const found = screen
        .getAllByRole('dialog')
        .find((d) => d.textContent?.includes('Lift suppression'));
      if (!found) throw new Error('no lift dialog');
      return found;
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lift' }));
    expect(await within(dialog).findByText('Give a reason.')).toBeInTheDocument();
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Reason for lifting' }), {
      target: { value: 'Mailbox fixed' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lift' }));

    expect(
      await screen.findByText('1 taken off the list; 1 contacts are now unsubscribed.'),
    ).toBeInTheDocument();
    expect(requests.find((r) => r.url.pathname.endsWith('/lift'))?.body).toEqual({
      emails: ['gone@example.com'],
      reason: 'Mailbox fixed',
    });
  });

  it('shows only the list to someone who may only look', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['deliverability.suppression.view'] });
    mockApi(LIST);
    renderPage(<SuppressionPage />, '/deliverability/suppression');
    expect(await screen.findByText('gone@example.com')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Suppress addresses/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Import file/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Export/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Lift' })).not.toBeInTheDocument();
  });
});

describe('suppressing contacts in bulk', () => {
  const ANA: ContactRow = {
    id: 'c1',
    email: 'ana@example.com',
    firstName: 'Ana',
    lastName: 'Silva',
    phone: null,
    company: null,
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

  it('offers Suppress to those who may suppress and sends the reason', async () => {
    signIn({
      ...ADMIN_CLAIMS,
      perms: [
        'audience.contact.view',
        'audience.contact.bulk_update',
        'deliverability.suppression.create',
      ],
    });
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/contacts/filters`]: () =>
        ok({ statuses: [], countries: [], owners: [], tags: [] }),
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
      'GET /api/v1/platform/settings/options': () =>
        ok({
          languages: [],
          dateFormats: [],
          timeFormats: [],
          industries: [],
          countries: [],
          timeZones: ['UTC'],
        }),
      [`POST ${BASE}/contacts/bulk`]: () =>
        ok({
          id: 'b1',
          action: 'SUPPRESS',
          description: 'Suppress (Manual)',
          selection: '1 chosen contact',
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
          startedAt: null,
          finishedAt: null,
        }),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getAllByRole('checkbox')[1] as HTMLElement);
    fireEvent.click(await screen.findByRole('button', { name: /^Bulk actions/ }));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Suppress' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Note' }), {
      target: { value: 'Old list' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Suppress' }));

    expect(await screen.findByText('Suppress (Manual): 1 changed, 0 skipped.')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      action: 'SUPPRESS',
      params: { reason: 'MANUAL', note: 'Old list' },
      contactIds: ['c1'],
    });
  });
});
