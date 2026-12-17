import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { FieldDef, Segment, SegmentRow } from './segmentApi';
import { SegmentDetailPage } from './SegmentDetailPage';
import { SegmentEditorPage } from './SegmentEditorPage';
import { SegmentsPage } from './SegmentsPage';

const BASE = '/api/v1/audience';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.segment.view',
    'audience.segment.create',
    'audience.segment.update',
    'audience.segment.delete',
    'audience.contact.view',
  ],
};
const TEXT_OPS = ['IS', 'IS_NOT', 'CONTAINS', 'IS_EMPTY'] as const;
const FIELDS: FieldDef[] = [
  {
    key: 'email',
    label: 'Email',
    category: 'Contact',
    kind: 'TEXT',
    ops: ['IS', 'CONTAINS'],
    choices: [],
  },
  {
    key: 'city',
    label: 'City',
    category: 'Location',
    kind: 'TEXT',
    ops: [...TEXT_OPS],
    choices: [],
  },
  {
    key: 'country',
    label: 'Country',
    category: 'Location',
    kind: 'COUNTRY',
    ops: ['IN', 'NOT_IN'],
    choices: [],
  },
  {
    key: 'createdAt',
    label: 'Added',
    category: 'Dates',
    kind: 'DATE',
    ops: ['IN_LAST', 'BEFORE'],
    choices: [],
  },
];
const ROW: SegmentRow = {
  id: 's1',
  name: 'Pune people',
  description: 'Everyone in Pune',
  kind: 'DYNAMIC',
  conditions: 2,
  contacts: 120,
  eligible: 100,
  snapshotAt: null,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-15T09:00:00Z',
  updatedAt: '2026-12-15T09:00:00Z',
};
const SEGMENT: Segment = {
  ...ROW,
  kind: 'STATIC',
  snapshotAt: '2026-12-15T09:00:00Z',
  definition: {
    match: 'ALL',
    conditions: [
      { field: 'city', op: 'IS', values: ['Pune'] },
      {
        match: 'ANY',
        conditions: [
          { field: 'country', op: 'IN', values: ['IN'] },
          { field: 'createdAt', op: 'IN_LAST', values: ['30'] },
        ],
      },
    ],
  },
  problems: ['The custom field plan no longer exists; its condition matches no one'],
  version: 3,
};
const PAGE = { page: 0, size: 20, totalElements: 1, totalPages: 1 };
const OPTIONS = {
  [`GET ${BASE}/segments/fields`]: () => ok(FIELDS),
  [`GET ${BASE}/contacts/filters`]: () =>
    ok({ statuses: [], countries: ['IN'], owners: [{ id: 'u1', name: 'Mia Manager' }], tags: [] }),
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
const COUNT = {
  matching: 12,
  eligible: 9,
  byStatus: {
    SUBSCRIBED: 9,
    UNSUBSCRIBED: 3,
    PENDING: 0,
    BOUNCED: 0,
    COMPLAINED: 0,
    SUPPRESSED: 0,
  },
};

function option(title: string): HTMLElement {
  const el = [...document.querySelectorAll(`.ant-select-item-option[title="${title}"]`)].at(-1);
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

describe('segments', () => {
  it('lists segments with their counts and filters by type', async () => {
    signIn(ALL);
    const requests = mockApi({ [`GET ${BASE}/segments`]: () => ok([ROW], PAGE) });
    renderPage(<SegmentsPage />, '/segments');

    expect(await screen.findByText('Pune people')).toBeInTheDocument();
    expect(screen.getByText('Dynamic')).toBeInTheDocument();
    expect(screen.getByText('120')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /New segment/ })).toBeInTheDocument();

    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by type' }));
    await waitFor(() => option('Static'));
    fireEvent.click(option('Static'));
    await waitFor(() =>
      expect(
        requests.some((r) => r.url.searchParams.getAll('filter').includes('kind:eq:STATIC')),
      ).toBe(true),
    );
  });

  it('builds nested rules, previews who matches and creates the segment', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...OPTIONS,
      [`POST ${BASE}/segments/preview`]: () =>
        ok({
          count: COUNT,
          contacts: [
            {
              id: 'c1',
              email: 'asha@example.com',
              firstName: 'Asha',
              lastName: null,
              company: null,
              status: 'SUBSCRIBED',
              ownerName: 'Mia Manager',
            },
          ],
        }),
      [`POST ${BASE}/segments`]: () => ({ status: 201, body: { data: { ...SEGMENT, id: 's9' } } }),
    });
    renderPage(<SegmentEditorPage />, '/segments/new', '/segments/new');

    const field = await screen.findByRole('combobox', { name: 'Field of condition 1' });
    fireEvent.mouseDown(field);
    await waitFor(() => option('City'));
    fireEvent.click(option('City'));
    fireEvent.change(screen.getByRole('textbox', { name: 'Value of condition 1' }), {
      target: { value: 'Pune' },
    });

    fireEvent.click(screen.getByRole('button', { name: /Add group/ }));
    const inner = await screen.findByRole('group', { name: 'Group at level 2' });
    fireEvent.mouseDown(within(inner).getByRole('combobox', { name: 'Field of condition 1' }));
    await waitFor(() => option('Country'));
    fireEvent.click(option('Country'));
    fireEvent.mouseDown(within(inner).getByRole('combobox', { name: 'Value of condition 1' }));
    await waitFor(() => option('India'));
    fireEvent.click(option('India'));

    expect(await screen.findByText('asha@example.com', {}, { timeout: 3000 })).toBeInTheDocument();
    expect(screen.getByText('Can receive email')).toBeInTheDocument();
    const preview = requests.filter((r) => r.url.pathname.endsWith('/segments/preview')).at(-1);
    expect(preview?.body).toEqual({
      definition: {
        match: 'ALL',
        conditions: [
          { field: 'city', op: 'IS', values: ['Pune'] },
          { match: 'ANY', conditions: [{ field: 'country', op: 'IN', values: ['IN'] }] },
        ],
      },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Create segment' }));
    expect(await screen.findByText('Give the segment a name')).toBeInTheDocument();
    fireEvent.change(screen.getByRole('textbox', { name: 'Name' }), {
      target: { value: 'Pune people' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Create segment' }));
    expect(await screen.findByText('Other page')).toBeInTheDocument();
    const created = requests.find(
      (r) => r.method === 'POST' && r.url.pathname === `${BASE}/segments`,
    );
    expect(created?.body).toMatchObject({
      name: 'Pune people',
      kind: 'DYNAMIC',
      description: null,
    });
  });

  it('shows a static segment in words, warns about problems and refreshes it', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...OPTIONS,
      [`GET ${BASE}/segments/s1`]: () => ok(SEGMENT),
      [`GET ${BASE}/segments/s1/contacts`]: () => ok([], { ...PAGE, totalElements: 0 }),
      [`POST ${BASE}/segments/s1/refresh`]: () => ok({ ...SEGMENT, contacts: 130, version: 4 }),
    });
    renderPage(<SegmentDetailPage />, '/segments/s1', '/segments/:id');

    expect(await screen.findByRole('heading', { name: 'Pune people' })).toBeInTheDocument();
    expect(screen.getByText(/custom field plan no longer exists/)).toBeInTheDocument();
    expect(screen.getByText('Static')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: 'Conditions' }));
    expect(await screen.findByText('All of these must be true:')).toBeInTheDocument();
    expect(screen.getByText('City is “Pune”')).toBeInTheDocument();
    expect(screen.getByText('At least one of these must be true:')).toBeInTheDocument();
    expect(await screen.findByText('Country is any of India')).toBeInTheDocument();
    expect(screen.getByText('Added is in the last 30 days')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Refresh contacts/ }));
    await waitFor(() =>
      expect(requests.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/refresh'))).toBe(
        true,
      ),
    );
    expect(await screen.findByText('Pune people now has 130 contacts.')).toBeInTheDocument();
  });
});
