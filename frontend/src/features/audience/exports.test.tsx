import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { fail, mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { ContactRow } from './api';
import { ContactsPage } from './ContactsPage';
import type { ContactExport } from './exportApi';
import { ImportsPage } from './ImportsPage';

const BASE = '/api/v1/audience';
const EXPORTER = {
  ...ADMIN_CLAIMS,
  perms: ['audience.contact.view', 'audience.contact.export'],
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
const DONE: ContactExport = {
  id: 'e1',
  fileName: 'contacts-2026-12-15-0900.xlsx',
  format: 'XLSX',
  description: 'Filtered contacts',
  columns: ['email'],
  status: 'DONE',
  totalRows: 1,
  writtenRows: 1,
  fileSize: 5120,
  message: null,
  downloadable: true,
  createdBy: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-15T09:00:00Z',
  finishedAt: '2026-12-15T09:00:01Z',
  expiresAt: '2026-12-22T09:00:01Z',
};
const COLUMNS = [
  { key: 'email', label: 'Email' },
  { key: 'firstName', label: 'First name' },
  { key: 'status', label: 'Status' },
  { key: 'custom:plan', label: 'Plan' },
];
const COMMON = {
  [`GET ${BASE}/fields`]: () => ok([]),
  [`GET ${BASE}/tags`]: () => ok([]),
  [`GET ${BASE}/contacts/filters`]: () => ok({ statuses: [], countries: [], owners: [], tags: [] }),
  [`GET ${BASE}/contacts`]: () => ok([ANA], { page: 0, size: 20, totalElements: 1, totalPages: 1 }),
  [`GET ${BASE}/exports/columns`]: () => ok(COLUMNS),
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

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
  Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:x'), revokeObjectURL: vi.fn() });
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('exporting contacts', () => {
  it('exports the filtered list as Excel and downloads it at once', async () => {
    signIn(EXPORTER);
    const requests = mockApi({
      ...COMMON,
      [`POST ${BASE}/exports`]: () => ok(DONE),
      [`GET ${BASE}/exports/e1/file`]: () => ({
        body: new Blob(['xlsx'], { type: 'application/zip' }),
      }),
    });
    renderPage(<ContactsPage />, '/contacts?status=SUBSCRIBED', '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getByRole('button', { name: /Export$/ }));
    const dialog = await screen.findByRole('dialog');
    expect(
      within(dialog).getByText(/The contacts matching the filters · 1 contacts/),
    ).toBeInTheDocument();
    await within(dialog).findByRole('checkbox', { name: 'Plan' });
    fireEvent.click(within(dialog).getByRole('radio', { name: 'Excel (.xlsx)' }));
    fireEvent.click(within(dialog).getByRole('checkbox', { name: 'Plan' }));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Export' }));

    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    const post = requests.find((r) => r.method === 'POST');
    expect(post?.url.searchParams.getAll('filter')).toEqual(['status:eq:SUBSCRIBED']);
    expect(post?.body).toEqual({
      format: 'XLSX',
      columns: ['email', 'firstName', 'status', 'custom:plan'],
    });
    expect(await screen.findByText('1 contacts exported.')).toBeInTheDocument();
  });

  it('exports chosen contacts in the background when the server queues it', async () => {
    signIn(EXPORTER);
    const requests = mockApi({
      ...COMMON,
      [`POST ${BASE}/exports`]: () => ok({ ...DONE, status: 'QUEUED', downloadable: false }),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getAllByRole('checkbox')[1] as HTMLElement);
    const exportChosen = await screen.findAllByRole('button', { name: /Export/ });
    fireEvent.click(exportChosen.at(-1) as HTMLElement);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/1 contact chosen/)).toBeInTheDocument();
    await within(dialog).findByRole('checkbox', { name: 'Email' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Export' }));

    expect(await screen.findByText(/Export started/)).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      format: 'CSV',
      columns: ['email', 'firstName', 'status'],
      contactIds: ['c1'],
    });
  });

  it('shows the server’s reason when nothing can be exported', async () => {
    signIn(EXPORTER);
    mockApi({
      ...COMMON,
      [`POST ${BASE}/exports`]: () =>
        fail(422, 'NOTHING_TO_EXPORT', 'No contacts match; there is nothing to export'),
    });
    renderPage(<ContactsPage />, '/contacts');

    await screen.findByRole('link', { name: 'Ana Silva' });
    fireEvent.click(screen.getByRole('button', { name: /Export$/ }));
    const dialog = await screen.findByRole('dialog');
    await within(dialog).findByRole('checkbox', { name: 'Email' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Export' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('nothing to export');
  });
});

describe('past exports', () => {
  it('lists exports with their files for someone who may only export', async () => {
    signIn(EXPORTER);
    const requests = mockApi({
      [`GET ${BASE}/exports`]: () =>
        ok([DONE, { ...DONE, id: 'e2', status: 'EXPIRED', downloadable: false }], {
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
        }),
      [`GET ${BASE}/exports/e1/file`]: () => ({ body: new Blob(['x'], { type: 'text/csv' }) }),
    });
    renderPage(<ImportsPage />, '/contacts/imports?export=e1', '/contacts/imports');

    expect(await screen.findAllByText('contacts-2026-12-15-0900.xlsx')).toHaveLength(2);
    expect(screen.queryByText(/Click or drop a file/)).not.toBeInTheDocument();
    expect(screen.getByText('Expired')).toBeInTheDocument();
    const downloads = screen.getAllByRole('button', { name: /Download contacts/ });
    expect(downloads).toHaveLength(1);
    fireEvent.click(downloads[0] as HTMLElement);
    await waitFor(() =>
      expect(requests.some((r) => r.url.pathname === `${BASE}/exports/e1/file`)).toBe(true),
    );
  });
});
