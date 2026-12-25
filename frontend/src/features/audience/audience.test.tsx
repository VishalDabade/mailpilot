import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { fail, mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { activityText } from './activityText';
import type { Contact, CustomField, TagSummary } from './api';
import { ContactDetailPage } from './ContactDetailPage';
import { ContactsPage } from './ContactsPage';
import { DeletedContactsPage } from './DeletedContactsPage';
import { FieldsAndTagsPage } from './FieldsAndTagsPage';

const BASE = '/api/v1/audience';
const ALL_PERMS = [
  'audience.contact.view',
  'audience.contact.create',
  'audience.contact.update',
  'audience.contact.delete',
  'audience.field.view',
  'audience.field.create',
  'audience.field.update',
  'audience.field.delete',
  'audience.tag.view',
  'audience.tag.create',
  'audience.tag.update',
  'audience.tag.delete',
];
const MANAGER = { ...ADMIN_CLAIMS, perms: ALL_PERMS };
const VIEWER = { ...ADMIN_CLAIMS, perms: ['audience.contact.view'] };

const PLAN: CustomField = {
  id: 'f1',
  key: 'plan',
  label: 'Plan',
  type: 'CHOICE',
  choices: ['Free', 'Pro'],
  required: false,
  shown: true,
  position: 1,
  version: 0,
  createdAt: '2026-12-14T08:00:00Z',
};
const SEATS: CustomField = {
  ...PLAN,
  id: 'f2',
  key: 'seats',
  label: 'Seats',
  type: 'NUMBER',
  choices: [],
  position: 2,
};
const VIP: TagSummary = {
  id: 't1',
  name: 'VIP',
  color: 'gold',
  contacts: 1,
  version: 0,
  createdAt: '2026-12-14T08:00:00Z',
};

const ANA: Contact = {
  id: 'c1',
  email: 'ana@example.com',
  firstName: 'Ana',
  lastName: 'Silva',
  phone: null,
  company: 'Acme',
  jobTitle: null,
  state: null,
  country: 'IN',
  city: 'Pune',
  dateOfBirth: null,
  status: 'SUBSCRIBED',
  statusChangedAt: '2026-12-14T08:00:00Z',
  source: 'MANUAL',
  consentAt: '2026-12-14T08:00:00Z',
  tags: [{ id: 't1', name: 'VIP', color: 'gold' }],
  lists: [],
  groups: [],
  custom: { plan: 'Pro', seats: 12 },
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-14T08:00:00Z',
  updatedAt: '2026-12-14T09:00:00Z',
  version: 3,
};

const PAGE = { page: 0, size: 20, totalElements: 1, totalPages: 1 };
const COMMON = {
  [`GET ${BASE}/fields`]: () => ok([PLAN, SEATS]),
  [`GET ${BASE}/tags`]: () => ok([VIP]),
  [`GET ${BASE}/contacts/filters`]: () =>
    ok({
      statuses: [],
      countries: ['IN'],
      owners: [{ id: 'u1', name: 'Mia Manager' }],
      tags: [VIP],
    }),
  'GET /api/v1/platform/settings/options': () =>
    ok({
      languages: [],
      dateFormats: [],
      timeFormats: [],
      industries: [],
      countries: [{ value: 'IN', label: 'India' }],
      timeZones: ['UTC'],
    }),
};

async function pick(label: string, option: string) {
  fireEvent.mouseDown(await screen.findByRole('combobox', { name: label }));
  fireEvent.click(
    await waitFor(() => {
      const el = document.querySelector<HTMLElement>(`.ant-select-item-option[title="${option}"]`);
      if (!el) throw new Error(`option ${option} not shown`);
      return el;
    }),
  );
}

async function openAddContact() {
  const button = await screen.findByRole('button', { name: /Add contact/ });
  await waitFor(() => expect(button).toBeEnabled());
  fireEvent.click(button);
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

describe('all contacts', () => {
  it('lists contacts and sends search and filters to the server', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
    });
    renderPage(<ContactsPage />, '/contacts');

    expect(await screen.findByRole('link', { name: 'Ana Silva' })).toHaveAttribute(
      'href',
      '/contacts/c1',
    );
    expect(screen.getByText('ana@example.com')).toBeInTheDocument();
    expect(screen.getByText('India')).toBeInTheDocument();
    expect(screen.getByText('VIP')).toBeInTheDocument();

    await pick('Status', 'Unsubscribed');
    await waitFor(() =>
      expect(
        requests.some((r) =>
          r.url.searchParams.getAll('filter').includes('status:eq:UNSUBSCRIBED'),
        ),
      ).toBe(true),
    );
    fireEvent.change(screen.getByRole('textbox', { name: 'Search contacts' }), {
      target: { value: 'ana' },
    });
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('q') === 'ana')).toBe(true),
    );
  });

  it('keeps the less used filters under Advanced filters and clears all filters at once', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
    });
    const { router } = renderPage(
      <ContactsPage />,
      '/contacts?country=IN&status=SUBSCRIBED',
      '/contacts',
    );

    // a country is set: the advanced filters show, their button counts it
    const toggle = await screen.findByRole('button', { name: /Advanced filters/ });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('group', { name: 'Advanced filters' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Status' })).toBeInTheDocument();
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('group', { name: 'Advanced filters' })).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Clear all filters/ }));
    await waitFor(() => expect(router.state.location.search).toBe(''));
    await waitFor(() => expect(requests.at(-1)?.url.searchParams.has('country')).toBe(false));
    expect(screen.queryByRole('button', { name: /Clear all filters/ })).not.toBeInTheDocument();
  });

  it('filters on a custom field', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE),
    });
    renderPage(<ContactsPage />, '/contacts');

    // less used filters are under Advanced filters
    fireEvent.click(await screen.findByRole('button', { name: /Advanced filters/ }));
    fireEvent.click(await screen.findByRole('button', { name: /Custom field filter/ }));
    await pick('Field', 'Seats');
    await pick('Condition', '>');
    fireEvent.change(screen.getByRole('textbox', { name: 'Value' }), { target: { value: '5' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add filter' }));

    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.getAll('cf').includes('seats:gt:5'))).toBe(
        true,
      ),
    );
    expect(await screen.findByText('Seats > 5')).toBeInTheDocument();
  });

  it('adds a contact with consent, custom values and a new tag', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts`]: () => ok([], { ...PAGE, totalElements: 0 }),
      [`POST ${BASE}/tags`]: () => ok({ ...VIP, id: 't9', name: 'Webinar' }),
      [`POST ${BASE}/contacts`]: () => ok(ANA),
    });
    renderPage(<ContactsPage />, '/contacts');

    await openAddContact();
    const dialog = await screen.findByRole('dialog');
    expect(
      within(dialog).getByText('Add contact', { selector: '.ant-modal-title' }),
    ).toBeInTheDocument();
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Email' }), {
      target: { value: 'ana@example.com' },
    });
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'First name' }), {
      target: { value: 'Ana' },
    });
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Seats' }), {
      target: { value: '12' },
    });

    fireEvent.click(within(dialog).getByRole('button', { name: 'Add contact' }));
    expect(
      await within(dialog).findByText('Confirm consent, or add the contact as unsubscribed.'),
    ).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('checkbox'));
    const tagBox = within(dialog).getByRole('combobox', { name: 'Tags' });
    fireEvent.mouseDown(tagBox);
    fireEvent.change(tagBox, { target: { value: 'Webinar' } });
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>('.ant-select-item-option[title="Webinar"]');
        if (!el) throw new Error('new tag not offered');
        return el;
      }),
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add contact' }));

    expect(await screen.findByText('Other page')).toBeInTheDocument();
    const created = requests.find(
      (r) => r.method === 'POST' && r.url.pathname === `${BASE}/contacts`,
    );
    expect(created?.body).toMatchObject({
      contact: { email: 'ana@example.com', firstName: 'Ana', custom: { seats: 12 } },
      status: 'SUBSCRIBED',
      consent: true,
      tagIds: ['t9'],
    });
  });

  it('shows the server’s field errors in the form', async () => {
    signIn(MANAGER);
    mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts`]: () => ok([], { ...PAGE, totalElements: 0 }),
      [`POST ${BASE}/contacts`]: () =>
        fail(409, 'CONTACT_EMAIL_TAKEN', 'There is already a contact with ana@example.com'),
    });
    renderPage(<ContactsPage />, '/contacts');
    await openAddContact();
    const dialog = await screen.findByRole('dialog');
    expect(
      within(dialog).getByText('Add contact', { selector: '.ant-modal-title' }),
    ).toBeInTheDocument();
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Email' }), {
      target: { value: 'ana@example.com' },
    });
    fireEvent.click(within(dialog).getByRole('checkbox'));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add contact' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent(
      'There is already a contact with ana@example.com',
    );
  });

  it('offers only what the permissions allow', async () => {
    signIn(VIEWER);
    mockApi({ ...COMMON, [`GET ${BASE}/contacts`]: () => ok([ANA], PAGE) });
    renderPage(<ContactsPage />, '/contacts');
    await screen.findByRole('link', { name: 'Ana Silva' });
    expect(screen.queryByRole('button', { name: /Add contact/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Deleted/ })).not.toBeInTheDocument();
  });
});

describe('a contact', () => {
  it('shows details, custom values and activity, and unsubscribes with a reason', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts/c1`]: () => ok(ANA),
      [`GET ${BASE}/contacts/c1/status-history`]: () => ok([]),
      [`GET ${BASE}/contacts/c1/activity`]: () =>
        ok({
          items: [
            {
              id: 'a2',
              type: 'UPDATED',
              occurredAt: '2026-12-14T09:00:00Z',
              actorName: 'Mia Manager',
              details: { fields: ['company', 'custom:plan'] },
            },
            {
              id: 'a1',
              type: 'CREATED',
              occurredAt: '2026-12-14T08:00:00Z',
              actorName: 'Mia Manager',
              details: {},
            },
          ],
          nextBefore: null,
        }),
      [`POST ${BASE}/contacts/c1/status`]: () => ok({ ...ANA, status: 'UNSUBSCRIBED', version: 4 }),
    });
    renderPage(<ContactDetailPage />, '/contacts/c1', '/contacts/:id');

    expect(await screen.findByRole('heading', { name: 'Ana Silva' })).toBeInTheDocument();
    expect(await screen.findByText('Changed Company, Plan')).toBeInTheDocument();
    expect(screen.getByText('Contact added')).toBeInTheDocument();
    expect(screen.getByText('Pro')).toBeInTheDocument();
    expect(screen.getByText('12')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Unsubscribe/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Reason' }), {
      target: { value: 'Asked by phone' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Unsubscribe' }));

    expect(await screen.findByRole('button', { name: /^.*Subscribe$/ })).toBeInTheDocument();
    const sent = requests.find((r) => r.url.pathname.endsWith('/status') && r.method === 'POST');
    expect(sent?.body).toEqual({
      status: 'UNSUBSCRIBED',
      reason: 'Asked by phone',
      consent: false,
    });
  });

  it('cannot change a status MailPilot sets', async () => {
    signIn(MANAGER);
    mockApi({
      ...COMMON,
      [`GET ${BASE}/contacts/c1`]: () => ok({ ...ANA, status: 'BOUNCED' }),
      [`GET ${BASE}/contacts/c1/status-history`]: () => ok([]),
      [`GET ${BASE}/contacts/c1/activity`]: () => ok({ items: [], nextBefore: null }),
    });
    renderPage(<ContactDetailPage />, '/contacts/c1', '/contacts/:id');
    expect(await screen.findByRole('button', { name: /Change status/ })).toBeDisabled();
  });
});

describe('deleted contacts', () => {
  it('restores one', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/contacts/deleted`]: () =>
        ok(
          [
            {
              id: 'c1',
              email: 'ana@example.com',
              name: 'Ana Silva',
              deletedAt: '2026-12-14T08:00:00Z',
              removedForGoodAt: '2027-01-13T08:00:00Z',
            },
          ],
          PAGE,
        ),
      [`POST ${BASE}/contacts/c1/restore`]: () => ok(ANA),
    });
    renderPage(<DeletedContactsPage />, '/contacts/deleted');
    fireEvent.click(await screen.findByRole('button', { name: 'Restore ana@example.com' }));
    expect(await screen.findByText('Other page')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/restore'))).toBe(
      true,
    );
  });
});

describe('fields and tags', () => {
  it('adds a choice field', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([SEATS]),
      [`POST ${BASE}/fields`]: () => ok(PLAN),
    });
    renderPage(<FieldsAndTagsPage />, '/contacts/fields');

    fireEvent.click(await screen.findByRole('tab', { name: 'Custom fields' }));
    expect(await screen.findByText('Seats')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Add field/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Add field' });
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Label' }), {
      target: { value: 'Plan' },
    });
    await pick('Type', 'Choice');
    const choices = await within(dialog).findByRole('combobox', { name: 'Choices' });
    for (const c of ['Free', 'Pro']) {
      fireEvent.change(choices, { target: { value: c } });
      fireEvent.keyDown(choices, { key: 'Enter', code: 'Enter' });
    }
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add field' }));

    await waitFor(() => expect(requests.some((r) => r.method === 'POST')).toBe(true));
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      label: 'Plan',
      type: 'CHOICE',
      choices: ['Free', 'Pro'],
      required: false,
    });
  });

  it('deletes a tag after confirmation', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/tags`]: () => ok([VIP]),
      [`DELETE ${BASE}/tags/t1`]: () => ({ status: 204 }),
    });
    renderPage(<FieldsAndTagsPage />, '/contacts/fields');
    fireEvent.click(await screen.findByRole('tab', { name: 'Tags' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete VIP' }));
    expect(await screen.findByText('It comes off 1 contact.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(requests.some((r) => r.method === 'DELETE')).toBe(true));
  });
});

describe('activity text', () => {
  it('reads like a sentence', () => {
    const at = { id: 'x', occurredAt: '', actorName: '' };
    expect(activityText({ ...at, type: 'TAGGED', details: { tags: ['VIP', 'Lead'] } }, [])).toBe(
      'Tagged VIP, Lead',
    );
    expect(
      activityText(
        {
          ...at,
          type: 'STATUS_CHANGED',
          details: { from: 'SUBSCRIBED', to: 'UNSUBSCRIBED', reason: 'Asked' },
        },
        [],
      ),
    ).toBe('Unsubscribed (was subscribed): Asked');
    expect(activityText({ ...at, type: 'UPDATED', details: { fields: ['custom:gone'] } }, [])).toBe(
      'Changed gone',
    );
    expect(
      activityText(
        {
          ...at,
          type: 'EMAIL_OPENED',
          details: { campaignName: 'Spring sale', device: 'Mobile', country: 'IN' },
        },
        [],
      ),
    ).toBe('Opened the campaign Spring sale (on a phone, in IN)');
    expect(
      activityText(
        {
          ...at,
          type: 'EMAIL_CLICKED',
          details: { campaignName: 'Spring sale', url: 'https://shop.example/sale' },
        },
        [],
      ),
    ).toBe('Clicked https://shop.example/sale in the campaign Spring sale');
  });
});
