import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { fail, mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { AudienceOverview } from './AudienceOverview';
import type { AudienceOverview as Overview, RecipientCount } from './recipientApi';
import { RecipientCheckPage } from './RecipientCheckPage';

const BASE = '/api/v1/audience';
const PICKER = {
  ...ADMIN_CLAIMS,
  perms: ['audience.contact.view', 'audience.list.view', 'audience.group.view'],
};
const PAGE = { page: 0, size: 20, totalElements: 2, totalPages: 1 };

const COUNT: RecipientCount = {
  chosen: [
    { id: 'l1', kind: 'LIST', name: 'Newsletter', contacts: 4 },
    { id: 'g1', kind: 'GROUP', name: 'VIP', contacts: 3 },
  ],
  excludedFrom: [],
  memberships: 7,
  duplicates: 2,
  unique: 5,
  excluded: 1,
  notSubscribed: { UNSUBSCRIBED: 1, PENDING: 0, BOUNCED: 1, COMPLAINED: 0, SUPPRESSED: 0 },
  eligible: 2,
};
const COMMON = {
  [`GET ${BASE}/lists/all`]: () =>
    ok([
      { id: 'l1', name: 'Newsletter' },
      { id: 'l2', name: 'Blocked' },
    ]),
  [`GET ${BASE}/groups/all`]: () =>
    ok([
      { id: 'g1', name: 'VIP', color: 'gold', status: 'ACTIVE' },
      { id: 'g2', name: 'Old', color: 'default', status: 'INACTIVE' },
    ]),
  [`POST ${BASE}/recipients/count`]: () => ok(COUNT),
  [`POST ${BASE}/recipients/preview`]: () =>
    ok(
      [
        {
          id: 'c1',
          email: 'ana@example.com',
          firstName: 'Ana',
          lastName: 'Silva',
          company: 'Acme',
          ownerName: 'Mia',
        },
        {
          id: 'c2',
          email: 'bo@example.com',
          firstName: null,
          lastName: null,
          company: null,
          ownerName: 'Mia',
        },
      ],
      PAGE,
    ),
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

describe('recipient check', () => {
  it('counts and previews the lists and groups in the address', async () => {
    signIn(PICKER);
    const requests = mockApi(COMMON);
    renderPage(
      <RecipientCheckPage />,
      '/contacts/recipients?list=l1&group=g1',
      '/contacts/recipients',
    );

    expect(await screen.findByText('ana@example.com')).toBeInTheDocument();
    expect(screen.getByText('Duplicates removed (in more than one)')).toBeInTheDocument();
    expect(screen.getByText('−2')).toBeInTheDocument();
    expect(screen.getByText('Not sent: Bounced')).toBeInTheDocument();
    expect(screen.queryByText(/Waiting for double opt-in/)).not.toBeInTheDocument();
    expect(screen.getByText('bo@example.com')).toBeInTheDocument();
    const count = requests.find((r) => r.url.pathname.endsWith('/recipients/count'));
    expect(count?.body).toEqual({
      lists: ['l1'],
      groups: ['g1'],
      excludeLists: [],
      excludeGroups: [],
      segments: [],
      excludeSegments: [],
    });
  });

  it('asks for a choice first, then counts what is picked; inactive groups cannot be sent to', async () => {
    signIn(PICKER);
    const requests = mockApi(COMMON);
    renderPage(<RecipientCheckPage />, '/contacts/recipients');

    expect(
      await screen.findByText('Choose at least one list, group or segment to send to.'),
    ).toBeInTheDocument();
    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Groups to send to' }));
    await waitFor(() => option('VIP'));
    expect(option('Old').getAttribute('aria-disabled') ?? option('Old').className).toMatch(
      /true|disabled/,
    );
    fireEvent.click(option('VIP'));
    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Lists to leave out' }));
    await waitFor(() => option('Blocked'));
    fireEvent.click(option('Blocked'));

    await waitFor(() =>
      expect(
        requests.filter((r) => r.url.pathname.endsWith('/recipients/count')).at(-1)?.body,
      ).toEqual({
        lists: [],
        groups: ['g1'],
        excludeLists: ['l2'],
        excludeGroups: [],
        segments: [],
        excludeSegments: [],
      }),
    );
  });

  it('shows why a selection cannot be counted', async () => {
    signIn(PICKER);
    mockApi({
      ...COMMON,
      [`POST ${BASE}/recipients/count`]: () =>
        fail(422, 'GROUP_INACTIVE', 'The group Old is inactive; make it active to send to it'),
    });
    renderPage(<RecipientCheckPage />, '/contacts/recipients?group=g2', '/contacts/recipients');
    expect(await screen.findByRole('alert')).toHaveTextContent('The group Old is inactive');
  });
});

describe('group overview', () => {
  const OVERVIEW: Overview = {
    total: 10,
    eligible: 7,
    byStatus: {
      SUBSCRIBED: 7,
      UNSUBSCRIBED: 2,
      PENDING: 0,
      BOUNCED: 1,
      COMPLAINED: 0,
      SUPPRESSED: 0,
    },
    bySource: { MANUAL: 6, LIST: 4 },
    days: 30,
    bucket: 'DAY',
    added: 12,
    removed: 2,
    growth: [
      { start: '2026-12-14', added: 10, removed: 0 },
      { start: '2026-12-15', added: 2, removed: 2 },
    ],
  };

  it('shows the numbers, switches the period and offers the growth as a table', async () => {
    signIn(PICKER);
    const requests = mockApi({
      [`GET ${BASE}/groups/g1/overview`]: (r) =>
        ok(
          r.url.searchParams.get('days') === '365'
            ? { ...OVERVIEW, days: 365, bucket: 'WEEK' }
            : OVERVIEW,
        ),
    });
    renderPage(<AudienceOverview kind="groups" id="g1" version={0} />, '/groups/g1', '/groups/:id');

    expect(await screen.findByText('70% subscribed')).toBeInTheDocument();
    expect(screen.getByText('Added by hand')).toBeInTheDocument();
    expect(screen.getByText('From a list')).toBeInTheDocument();
    expect(screen.getByRole('img', { name: /12 added, 2 taken out/ })).toBeInTheDocument();

    fireEvent.click(screen.getByText('Table'));
    const table = await screen.findByRole('table');
    expect(within(table).getAllByRole('row')).toHaveLength(3);

    fireEvent.click(screen.getByText('12 months'));
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('days') === '365')).toBe(true),
    );
  });

  it('says when an inactive group is not sent to', async () => {
    signIn(PICKER);
    mockApi({
      [`GET ${BASE}/groups/g2/overview`]: () => ok({ ...OVERVIEW, added: 0, removed: 0 }),
    });
    renderPage(
      <AudienceOverview kind="groups" id="g2" version={0} inactive />,
      '/groups/g2',
      '/groups/:id',
    );
    expect(await screen.findByText('Inactive: not offered for sending')).toBeInTheDocument();
    expect(
      screen.getByText('No contacts were added to or taken out of this group in this period.'),
    ).toBeInTheDocument();
  });
});
