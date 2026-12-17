import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { groupActivityText } from './activityText';
import type { Contact, ContactGroup, ContactRow } from './api';
import { ContactDetailPage } from './ContactDetailPage';
import { ContactsPage } from './ContactsPage';
import { GroupDetailPage } from './GroupDetailPage';
import { GroupsPage } from './GroupsPage';

const BASE = '/api/v1/audience';
const MANAGER = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.contact.view',
    'audience.contact.update',
    'audience.list.view',
    'audience.group.view',
    'audience.group.create',
    'audience.group.update',
    'audience.group.delete',
  ],
};

const NORTH: ContactGroup = {
  id: 'g1',
  name: 'North',
  description: 'Customers in the north',
  category: 'Region',
  color: 'green',
  status: 'ACTIVE',
  contacts: 2,
  subscribed: 2,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-14T08:00:00Z',
  updatedAt: '2026-12-14T09:00:00Z',
  version: 0,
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
const PAGE = { page: 0, size: 20, totalElements: 1, totalPages: 1 };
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

describe('groups', () => {
  it('shows groups and filters them by category and status', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/groups`]: () => ok([NORTH], PAGE),
      [`GET ${BASE}/groups/categories`]: () => ok(['Region', 'Events']),
    });
    renderPage(<GroupsPage />, '/groups');

    expect(await screen.findByRole('link', { name: 'North' })).toHaveAttribute(
      'href',
      '/groups/g1',
    );
    expect(within(rowOf('North')).getByText('Region')).toBeInTheDocument();
    expect(within(rowOf('North')).getByText('Active')).toBeInTheDocument();

    await pick('Category', 'Events');
    await waitFor(() =>
      expect(
        requests.some((r) => r.url.searchParams.getAll('filter').includes('category:eq:Events')),
      ).toBe(true),
    );
    await pick('Status', 'Inactive');
    await waitFor(() =>
      expect(
        requests.some((r) => r.url.searchParams.getAll('filter').includes('status:eq:INACTIVE')),
      ).toBe(true),
    );
  });

  it('creates an inactive group in a category', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/groups`]: () => ok([], { ...PAGE, totalElements: 0 }),
      [`GET ${BASE}/groups/categories`]: () => ok(['Region']),
      [`POST ${BASE}/groups`]: () => ok({ ...NORTH, id: 'g9' }),
      [`GET ${BASE}/groups/g9`]: () => ok({ ...NORTH, id: 'g9' }),
    });
    renderPage(<GroupsPage />, '/groups');

    fireEvent.click(await screen.findByRole('button', { name: /New group/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Name' }), {
      target: { value: 'South' },
    });
    fireEvent.change(within(dialog).getByRole('combobox', { name: 'Category' }), {
      target: { value: 'Region' },
    });
    fireEvent.click(within(dialog).getByText('Inactive'));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create group' }));

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
        name: 'South',
        description: null,
        category: 'Region',
        color: 'blue',
        status: 'INACTIVE',
      }),
    );
  });
});

describe('a group', () => {
  it('adds every contact of chosen lists', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/groups/g1`]: () => ok(NORTH),
      [`GET ${BASE}/groups/g1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
      [`GET ${BASE}/lists/all`]: () =>
        ok([
          { id: 'l1', name: 'Leads' },
          { id: 'l2', name: 'Customers' },
        ]),
      [`POST ${BASE}/groups/g1/contacts/from-lists`]: () =>
        ok({ added: 40, alreadyIn: 2, skipped: 0 }),
    });
    renderPage(<GroupDetailPage />, '/groups/g1', '/groups/:id');

    expect(await screen.findByRole('heading', { name: 'North' })).toBeInTheDocument();
    expect(
      requests.some((r) => r.url.searchParams.getAll('filter').includes('groupId:eq:g1')),
    ).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: /Add from lists/ }));
    const dialog = await screen.findByRole('dialog');
    await pick('Lists', 'Leads', dialog);
    await pick('Lists', 'Customers', dialog);
    const add = within(dialog).getByRole('button', { name: 'Add contacts' });
    await waitFor(() => expect(add).toBeEnabled());
    fireEvent.click(add);

    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/from-lists'))?.body).toEqual({
        listIds: ['l1', 'l2'],
      }),
    );
    expect(
      await screen.findByText('40 contacts added to North; 2 already in it.'),
    ).toBeInTheDocument();
  });

  it('duplicates the group under a new name', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/groups/g1`]: () => ok(NORTH),
      [`GET ${BASE}/groups/g1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
      [`POST ${BASE}/groups/g1/duplicate`]: () => ok({ ...NORTH, id: 'g2', name: 'North (copy)' }),
      [`GET ${BASE}/groups/g2`]: () => ok({ ...NORTH, id: 'g2', name: 'North (copy)' }),
      [`GET ${BASE}/groups/g2/activity`]: () => ok(EMPTY_ACTIVITY),
    });
    renderPage(<GroupDetailPage />, '/groups/g1', '/groups/:id');

    fireEvent.click(await screen.findByRole('button', { name: /Duplicate/ }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('textbox', { name: 'Name of the new group' })).toHaveValue(
      'North (copy)',
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Duplicate' }));

    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/duplicate'))?.body).toEqual({
        name: 'North (copy)',
      }),
    );
    expect(await screen.findByText('North (copy) created with 2 contacts.')).toBeInTheDocument();
  });
});

describe('contacts and groups', () => {
  it('puts the chosen contacts in a group from the contact table', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/contacts/filters`]: () =>
        ok({ statuses: [], countries: [], owners: [], tags: [] }),
      'GET /api/v1/platform/settings/options': () => ok({ countries: [] }),
      [`GET ${BASE}/lists/all`]: () => ok([]),
      [`GET ${BASE}/groups/all`]: () =>
        ok([{ id: 'g1', name: 'North', color: 'green', status: 'ACTIVE' }]),
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
      [`POST ${BASE}/groups/g1/contacts`]: () => ok({ added: 1, alreadyIn: 0, skipped: 0 }),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    expect(screen.queryByRole('button', { name: /Add to list/ })).not.toBeInTheDocument();
    fireEvent.click(within(rowOf('Ana Silva')).getByRole('checkbox'));
    expect(screen.queryByRole('button', { name: /Add to list/ })).not.toBeInTheDocument();
    fireEvent.click(await screen.findByRole('button', { name: /Add to group/ }));
    const dialog = await screen.findByRole('dialog');
    await pick('Group', 'North', dialog);
    const add = within(dialog).getByRole('button', { name: 'Add to group' });
    await waitFor(() => expect(add).toBeEnabled());
    fireEvent.click(add);

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ contactIds: ['c1'] }),
    );
    expect(await screen.findByText('1 contact added to North.')).toBeInTheDocument();
  });

  it('shows the groups of a contact and takes it out of one', async () => {
    signIn(MANAGER);
    const contact: Contact = {
      ...ANA,
      dateOfBirth: null,
      statusChangedAt: '2026-12-14T08:00:00Z',
      source: 'MANUAL',
      consentAt: null,
      lists: [],
      groups: [{ id: 'g1', name: 'North', color: 'green', addedAt: '2026-12-14T08:00:00Z' }],
      version: 1,
    };
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/tags`]: () => ok([]),
      'GET /api/v1/platform/settings/options': () => ok({ countries: [] }),
      [`GET ${BASE}/contacts/c1`]: () => ok(contact),
      [`GET ${BASE}/contacts/c1/status-history`]: () => ok([]),
      [`GET ${BASE}/contacts/c1/activity`]: () => ok(EMPTY_ACTIVITY),
      [`POST ${BASE}/groups/g1/contacts/remove`]: () => ok({ removed: 1, notInGroup: 0 }),
    });
    renderPage(<ContactDetailPage />, '/contacts/c1', '/contacts/:id');

    expect(await screen.findByRole('link', { name: 'North' })).toHaveAttribute(
      'href',
      '/groups/g1',
    );
    expect(screen.getByText('Not on any list.')).toBeInTheDocument();
    fireEvent.click(screen.getByLabelText('Take out of North'));

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ contactIds: ['c1'] }),
    );
    expect(await screen.findByText('Taken out of North.')).toBeInTheDocument();
  });
});

describe('group activity text', () => {
  it('reads like a sentence', () => {
    const at = { id: 'a', occurredAt: '2026-12-14T08:00:00Z', actorName: 'Mia' };
    expect(
      groupActivityText({
        ...at,
        type: 'CREATED',
        details: { copiedFrom: 'North', count: 2 },
      }),
    ).toBe('Group created as a copy of North, with 2 contacts');
    expect(
      groupActivityText({
        ...at,
        type: 'CONTACTS_ADDED',
        details: { count: 40, lists: ['Customers', 'Leads'] },
      }),
    ).toBe('Added 40 contacts from the lists Customers, Leads');
    expect(
      groupActivityText({ ...at, type: 'UPDATED', details: { fields: ['color', 'status'] } }),
    ).toBe('Changed colour, status');
  });
});
