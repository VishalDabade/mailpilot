import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { listActivityText } from './activityText';
import type { Contact, ContactList, ContactRow } from './api';
import { ContactDetailPage } from './ContactDetailPage';
import { ContactsPage } from './ContactsPage';
import { ListDetailPage } from './ListDetailPage';
import { ListsPage } from './ListsPage';

const BASE = '/api/v1/audience';
const MANAGER = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.contact.view',
    'audience.contact.update',
    'audience.list.view',
    'audience.list.create',
    'audience.list.update',
    'audience.list.delete',
  ],
};
const LIST_VIEWER = { ...ADMIN_CLAIMS, perms: ['audience.contact.view', 'audience.list.view'] };

const LEADS: ContactList = {
  id: 'l1',
  name: 'Leads',
  description: 'From the website',
  contacts: 2,
  subscribed: 1,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-14T08:00:00Z',
  updatedAt: '2026-12-14T09:00:00Z',
  version: 0,
};
const CUSTOMERS = { id: 'l2', name: 'Customers' };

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
const BEN: ContactRow = { ...ANA, id: 'c2', email: 'ben@example.com', firstName: 'Ben' };
const PAGE = { page: 0, size: 20, totalElements: 2, totalPages: 1 };
const EMPTY_ACTIVITY = { items: [], nextBefore: null };

async function pick(label: string, option: string, inside: HTMLElement = document.body) {
  fireEvent.mouseDown(await within(inside).findByRole('combobox', { name: label }));
  fireEvent.click(
    await waitFor(() => {
      const el = document.querySelector<HTMLElement>(`.ant-select-item-option[title="${option}"]`);
      if (!el) throw new Error(`option ${option} not shown`);
      return el;
    }),
  );
}

function rowOf(text: string): HTMLElement {
  const row = screen.getByText(text).closest('tr');
  if (!row) throw new Error(`no row for ${text}`);
  return row;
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

describe('lists', () => {
  it('shows lists with their numbers and creates one', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/lists`]: () => ok([LEADS], { ...PAGE, totalElements: 1 }),
      [`POST ${BASE}/lists`]: () => ok({ ...LEADS, id: 'l9', name: 'Webinar', contacts: 0 }),
      [`GET ${BASE}/lists/l9`]: () => ok({ ...LEADS, id: 'l9', name: 'Webinar', contacts: 0 }),
    });
    renderPage(<ListsPage />, '/lists');

    expect(await screen.findByRole('link', { name: 'Leads' })).toHaveAttribute('href', '/lists/l1');
    expect(screen.getByText('From the website')).toBeInTheDocument();
    expect(within(rowOf('Leads')).getByText('2')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /New list/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Name' }), {
      target: { value: ' Webinar ' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create list' }));

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
        name: 'Webinar',
        description: null,
      }),
    );
  });

  it('hides changes from someone who may only look', async () => {
    signIn(LIST_VIEWER);
    mockApi({ [`GET ${BASE}/lists`]: () => ok([LEADS], { ...PAGE, totalElements: 1 }) });
    renderPage(<ListsPage />, '/lists');

    expect(await screen.findByRole('link', { name: 'Leads' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /New list/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Edit Leads' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Delete Leads' })).not.toBeInTheDocument();
  });
});

describe('a list', () => {
  it('shows its contacts and moves the chosen ones to another list', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/lists/l1`]: () => ok(LEADS),
      [`GET ${BASE}/lists/l1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`GET ${BASE}/lists/all`]: () => ok([{ id: 'l1', name: 'Leads' }, CUSTOMERS]),
      [`GET ${BASE}/contacts`]: () => ok([ANA, BEN], PAGE),
      [`POST ${BASE}/lists/l1/contacts/move`]: () =>
        ok({ moved: 1, alreadyOnTarget: 0, notOnList: 0 }),
    });
    renderPage(<ListDetailPage />, '/lists/l1', '/lists/:id');

    expect(await screen.findByRole('heading', { name: 'Leads' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Ana Silva' })).toBeInTheDocument();
    expect(requests.some((r) => r.url.searchParams.getAll('filter').includes('listId:eq:l1'))).toBe(
      true,
    );

    fireEvent.click(within(rowOf('Ana Silva')).getByRole('checkbox'));
    fireEvent.click(await screen.findByRole('button', { name: /Move to list/ }));
    const dialog = await screen.findByRole('dialog');
    await pick('List', 'Customers');
    expect(document.querySelector('.ant-select-item-option[title="Leads"]')).toBeNull();
    const move = within(dialog).getByRole('button', { name: 'Move' });
    await waitFor(() => expect(move).toBeEnabled());
    fireEvent.click(move);

    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/move'))?.body).toEqual({
        contactIds: ['c1'],
        toListId: 'l2',
      }),
    );
    expect(await screen.findByText('1 contact moved to Customers.')).toBeInTheDocument();
  });

  it('takes the chosen contacts off the list', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/lists/l1`]: () => ok(LEADS),
      [`GET ${BASE}/lists/l1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`GET ${BASE}/contacts`]: () => ok([ANA, BEN], PAGE),
      [`POST ${BASE}/lists/l1/contacts/remove`]: () => ok({ removed: 2, notOnList: 0 }),
    });
    renderPage(<ListDetailPage />, '/lists/l1', '/lists/:id');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(within(rowOf('Ana Silva')).getByRole('checkbox'));
    fireEvent.click(within(rowOf('Ben Silva')).getByRole('checkbox'));
    fireEvent.click(await screen.findByRole('button', { name: /Take off list/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Take off' }));

    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/remove'))?.body).toEqual({
        contactIds: ['c1', 'c2'],
      }),
    );
    expect(await screen.findByText('2 contacts taken off Leads.')).toBeInTheDocument();
  });
});

describe('contacts and lists', () => {
  it('puts the chosen contacts on a list from the contact table', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/contacts/filters`]: () =>
        ok({ statuses: [], countries: [], owners: [], tags: [] }),
      'GET /api/v1/platform/settings/options': () => ok({ countries: [] }),
      [`GET ${BASE}/lists/all`]: () => ok([{ id: 'l1', name: 'Leads' }, CUSTOMERS]),
      [`GET ${BASE}/contacts`]: () => ok([ANA, BEN], PAGE),
      [`POST ${BASE}/lists/l2/contacts`]: () => ok({ added: 1, alreadyOn: 1, skipped: 0 }),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(within(rowOf('Ana Silva')).getByRole('checkbox'));
    fireEvent.click(within(rowOf('Ben Silva')).getByRole('checkbox'));
    fireEvent.click(await screen.findByRole('button', { name: /Add to list/ }));
    const dialog = await screen.findByRole('dialog');
    await pick('List', 'Customers', dialog);
    const add = within(dialog).getByRole('button', { name: 'Add to list' });
    await waitFor(() => expect(add).toBeEnabled());
    fireEvent.click(add);

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
        contactIds: ['c1', 'c2'],
      }),
    );
    expect(
      await screen.findByText('1 contact added to Customers; 1 already on it.'),
    ).toBeInTheDocument();
  });

  it('shows the lists of a contact and takes it off one', async () => {
    signIn(MANAGER);
    const contact: Contact = {
      ...ANA,
      dateOfBirth: null,
      statusChangedAt: '2026-12-14T08:00:00Z',
      source: 'MANUAL',
      consentAt: null,
      lists: [{ id: 'l1', name: 'Leads', addedAt: '2026-12-14T08:00:00Z' }],
      groups: [],
      version: 1,
    };
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/tags`]: () => ok([]),
      'GET /api/v1/platform/settings/options': () => ok({ countries: [] }),
      [`GET ${BASE}/contacts/c1`]: () => ok(contact),
      [`GET ${BASE}/contacts/c1/status-history`]: () => ok([]),
      [`GET ${BASE}/contacts/c1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`POST ${BASE}/lists/l1/contacts/remove`]: () => ok({ removed: 1, notOnList: 0 }),
    });
    renderPage(<ContactDetailPage />, '/contacts/c1', '/contacts/:id');

    expect(await screen.findByRole('link', { name: 'Leads' })).toHaveAttribute('href', '/lists/l1');
    fireEvent.click(screen.getByLabelText('Take off Leads'));

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ contactIds: ['c1'] }),
    );
    expect(await screen.findByText('Taken off Leads.')).toBeInTheDocument();
  });
});

describe('list activity text', () => {
  it('reads like a sentence', () => {
    const at = { id: 'a', occurredAt: '2026-12-14T08:00:00Z', actorName: 'Mia' };
    expect(listActivityText({ ...at, type: 'CONTACTS_ADDED', details: { count: 3 } })).toBe(
      'Added 3 contacts',
    );
    expect(
      listActivityText({ ...at, type: 'CONTACTS_MOVED_OUT', details: { count: 1, to: 'VIP' } }),
    ).toBe('Moved 1 contact to VIP');
    expect(listActivityText({ ...at, type: 'UPDATED', details: { fields: ['name'] } })).toBe(
      'Changed name',
    );
  });
});
