import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { CustomField } from './api';
import type { ContactImport } from './importApi';
import { ImportPage } from './ImportPage';
import { ImportsPage } from './ImportsPage';

const BASE = '/api/v1/audience';
const IMPORTER = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.contact.view',
    'audience.contact.import',
    'audience.contact.update',
    'audience.field.view',
    'audience.list.update',
  ],
};

const UPLOADED: ContactImport = {
  id: 'i1',
  fileName: 'fair.csv',
  fileType: 'CSV',
  fileSize: 2048,
  status: 'UPLOADED',
  columns: ['E-mail', 'Plan', 'Notes'],
  sample: [
    ['ann@example.com', 'Gold', 'met at the fair'],
    ['bo@example.com', 'Silver', ''],
  ],
  mapping: { '0': 'email' },
  duplicates: null,
  contactStatus: null,
  list: null,
  group: null,
  tagIds: [],
  totalRows: null,
  processedRows: 0,
  created: 0,
  updated: 0,
  skipped: 0,
  failed: 0,
  cancelRequested: false,
  message: null,
  createdBy: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-14T08:00:00Z',
  startedAt: null,
  finishedAt: null,
};
const DONE: ContactImport = {
  ...UPLOADED,
  status: 'DONE',
  mapping: { '0': 'email', '1': 'custom:plan' },
  duplicates: 'SKIP',
  contactStatus: 'SUBSCRIBED',
  list: { id: 'l1', name: 'Leads' },
  totalRows: 120,
  processedRows: 120,
  created: 110,
  updated: 0,
  skipped: 7,
  failed: 3,
  startedAt: '2026-12-14T08:01:00Z',
  finishedAt: '2026-12-14T08:02:00Z',
};
const PLAN: CustomField = {
  id: 'f1',
  key: 'plan',
  label: 'Plan',
  type: 'TEXT',
  choices: [],
  required: true,
  position: 0,
  version: 0,
} as unknown as CustomField;
const PAGE = { page: 0, size: 20, totalElements: 1, totalPages: 1 };
const FORM_FIELD = { id: null, choices: [], shown: true, locked: false, type: 'TEXT' };
/** The contact form settings: here only the custom field Plan is required. */
const FORM = [
  { ...FORM_FIELD, kind: 'STANDARD', key: 'email', label: 'Email', required: true, locked: true },
  { ...FORM_FIELD, kind: 'STANDARD', key: 'firstName', label: 'First name', required: false },
  { ...FORM_FIELD, kind: 'CUSTOM', key: 'plan', id: 'f1', label: 'Plan', required: true },
];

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

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('imports', () => {
  it('lists past imports and opens an uploaded file', async () => {
    signIn(IMPORTER);
    const requests = mockApi({
      [`GET ${BASE}/imports`]: () => ok([DONE], PAGE),
      [`POST ${BASE}/imports`]: () => ok(UPLOADED),
    });
    renderPage(<ImportsPage />, '/contacts/imports');

    const row = (await screen.findByText('fair.csv')).closest('tr') as HTMLElement;
    expect(within(row).getByText('Done')).toBeInTheDocument();
    expect(within(row).getByText('110')).toBeInTheDocument();

    const input = document.querySelector<HTMLInputElement>('input[type=file]');
    if (!input) throw new Error('no file input');
    const file = new File(['email\nann@example.com\n'], 'people.csv', { type: 'text/csv' });
    fireEvent.change(input, { target: { files: [file] } });

    expect(await screen.findByText('Other page')).toBeInTheDocument();
    const upload = requests.find((r) => r.method === 'POST');
    expect(upload?.body).toBeInstanceOf(FormData);
    expect((upload?.body as FormData).get('file')).toBeInstanceOf(File);
  });

  it('downloads a sample file to fill in', async () => {
    signIn(IMPORTER);
    Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:x'), revokeObjectURL: vi.fn() });
    const requests = mockApi({
      [`GET ${BASE}/imports`]: () => ok([], PAGE),
      [`GET ${BASE}/imports/sample`]: () => ({
        body: new Blob(['x'], { type: 'application/zip' }),
      }),
    });
    renderPage(<ImportsPage />, '/contacts/imports');

    expect(await screen.findByText(/Dates: YYYY-MM-DD/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Download sample Excel' }));
    await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    expect(
      requests.find((r) => r.url.pathname.endsWith('/sample'))?.url.searchParams.get('format'),
    ).toBe('XLSX');
  });

  it('refuses files that are not CSV or Excel before uploading', async () => {
    signIn(IMPORTER);
    const requests = mockApi({ [`GET ${BASE}/imports`]: () => ok([], PAGE) });
    renderPage(<ImportsPage />, '/contacts/imports');

    const input = await waitFor(() => {
      const el = document.querySelector<HTMLInputElement>('input[type=file]');
      if (!el) throw new Error('no file input');
      return el;
    });
    fireEvent.change(input, { target: { files: [new File(['x'], 'people.pdf')] } });
    expect(await screen.findByText('Choose a .csv or .xlsx file.')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST')).toBe(false);
  });
});

describe('an import', () => {
  it('matches columns, asks for consent and starts', async () => {
    signIn(IMPORTER);
    const requests = mockApi({
      [`GET ${BASE}/imports/i1`]: () => ok(UPLOADED),
      [`GET ${BASE}/fields`]: () => ok([PLAN]),
      [`GET ${BASE}/fields/form`]: () => ok(FORM),
      [`GET ${BASE}/lists/all`]: () => ok([{ id: 'l1', name: 'Leads' }]),
      [`POST ${BASE}/imports/i1/start`]: () => ok({ ...UPLOADED, status: 'QUEUED' }),
    });
    renderPage(<ImportPage />, '/contacts/imports/i1', '/contacts/imports/:id');

    expect(await screen.findByText(/Every contact needs Plan/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    expect(screen.getByText('Gold · Silver')).toBeInTheDocument();

    await pick('Import Plan into', 'Plan');
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));

    const start = await screen.findByRole('button', { name: 'Start import' });
    expect(start).toBeDisabled();
    fireEvent.click(screen.getByText(/Update them/));
    fireEvent.click(screen.getByRole('checkbox', { name: /agreed to receive email/ }));
    await pick('List', 'Leads');
    await waitFor(() => expect(start).toBeEnabled());
    fireEvent.click(start);

    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
        mapping: { '0': 'email', '1': 'custom:plan' },
        duplicates: 'UPDATE',
        status: 'SUBSCRIBED',
        consent: true,
        listId: 'l1',
        tagIds: [],
      }),
    );
  });

  it('shows the result and offers the rejected rows', async () => {
    signIn(IMPORTER);
    mockApi({ [`GET ${BASE}/imports/i1`]: () => ok(DONE) });
    renderPage(<ImportPage />, '/contacts/imports/i1', '/contacts/imports/:id');

    expect(
      await screen.findByText('110 added, 0 updated, 7 skipped, 3 rejected'),
    ).toBeInTheDocument();
    expect(screen.getByText('120 of 120 rows')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Download rejected rows/ })).toBeInTheDocument();
    expect(screen.getByText('Leads')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Stop import/ })).not.toBeInTheDocument();
  });

  it('shows why rows were rejected, corrects them and imports them again', async () => {
    signIn(IMPORTER);
    const requests = mockApi({
      [`GET ${BASE}/imports/i1`]: () => ok(DONE),
      [`GET ${BASE}/fields`]: () => ok([{ ...PLAN, key: 'plan', label: 'Plan' }]),
      [`GET ${BASE}/imports/i1/rejected`]: () =>
        ok([
          {
            row: 4,
            email: 'ann@example',
            problem: 'Not a valid email address',
            values: { email: 'ann@example', 'custom:plan': 'Gold' },
          },
          { row: 9, email: 'old@example.com', problem: 'Too long', values: {} },
        ]),
      [`POST ${BASE}/imports`]: () => ({ status: 201, body: { data: { ...UPLOADED, id: 'i2' } } }),
    });
    const { router } = renderPage(<ImportPage />, '/contacts/imports/i1', '/contacts/imports/:id');

    expect(
      await screen.findByText(/Skipped rows are addresses already in your contacts/),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Correct rejected rows/ }));
    expect(await screen.findByText('Not a valid email address')).toBeInTheDocument();
    // a row whose values were not kept cannot be corrected here
    expect(screen.getByText('Some rows cannot be corrected here')).toBeInTheDocument();
    fireEvent.change(screen.getByRole('textbox', { name: 'Email, row 4' }), {
      target: { value: 'ann@example.com' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Import corrected rows \(1\)/ }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/contacts/imports/i2'));
    const sent = requests.find((r) => r.method === 'POST')?.body as FormData;
    const file = sent.get('file') as File;
    expect(file.name).toBe('fair - corrected.csv');
    expect(
      (
        await new Promise<string>((done) => {
          const reader = new FileReader();
          reader.onload = () => done(String(reader.result));
          reader.readAsText(file);
        })
      ).replace('\uFEFF', ''),
    ).toBe('Email,Plan\r\nann@example.com,Gold\r\n');
  });

  it('shows Import and Export as two tabs, with Export all contacts', async () => {
    signIn({ ...IMPORTER, perms: [...IMPORTER.perms, 'audience.contact.export'] });
    mockApi({
      [`GET ${BASE}/imports`]: () => ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      [`GET ${BASE}/exports`]: () => ok([], { page: 0, size: 10, totalElements: 0, totalPages: 0 }),
      [`GET ${BASE}/exports/columns`]: () => ok([{ key: 'email', label: 'Email' }]),
    });
    const { router } = renderPage(<ImportsPage />, '/contacts/imports');

    expect(await screen.findByRole('tab', { name: /Import contacts/ })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    fireEvent.click(screen.getByRole('tab', { name: /Export contacts/ }));
    await waitFor(() => expect(router.state.location.search).toBe('?tab=export'));
    fireEvent.click(await screen.findByRole('button', { name: /Export all contacts/ }));
    expect(await screen.findByText('All contacts')).toBeInTheDocument();
  });

  it('stops a running import', async () => {
    signIn(IMPORTER);
    const running = { ...DONE, status: 'RUNNING' as const, processedRows: 40, failed: 0 };
    const requests = mockApi({
      [`GET ${BASE}/imports/i1`]: () => ok(running),
      [`POST ${BASE}/imports/i1/cancel`]: () => ok({ ...running, cancelRequested: true }),
    });
    renderPage(<ImportPage />, '/contacts/imports/i1', '/contacts/imports/:id');

    expect(await screen.findByText('40 of 120 rows')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Stop import/ }));
    const confirm = await screen.findByRole('button', { name: 'Stop import' });
    fireEvent.click(confirm);
    await waitFor(() =>
      expect(requests.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/cancel'))).toBe(
        true,
      ),
    );
  });
});
