import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { startOfDayIn } from '@/shared/ui/format';
import { fail, mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { AuditEntry, AuditFilterOptions } from './api';
import { AuditLogPage } from './AuditLogPage';

const MEERA = '0193f2c4-0000-7000-8000-0000000000aa';

const ENTRY: AuditEntry = {
  id: '0193f2c4-0000-7000-8000-00000000e001',
  occurredAt: '2026-12-14T08:00:00Z',
  actorId: MEERA,
  actorName: 'Meera Iyer',
  action: 'UPDATE',
  entityType: 'UserAccount',
  entityId: '0193f2c4-0000-7000-8000-0000000000bb',
  source: 'identity-service',
  traceId: 'trace-1',
  changes: [
    { field: 'name', before: 'Asha', after: 'Asha Rao' },
    { field: 'passwordHash', before: '***', after: '***' },
  ],
};

const OPTIONS: AuditFilterOptions = {
  actions: ['CREATE', 'EXPORT', 'UPDATE'],
  entityTypes: ['CompanySettings', 'UserAccount'],
  actors: [{ id: MEERA, name: 'Meera Iyer' }],
};

const PAGE = { page: 0, size: 25, totalElements: 1, totalPages: 1 };

const VIEWER = { ...ADMIN_CLAIMS, perms: ['audit.log.view'] };
const EXPORTER = { ...ADMIN_CLAIMS, perms: ['audit.log.view', 'audit.log.export'] };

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

const filtersOf = (url: URL) => url.searchParams.getAll('filter');

beforeEach(() => {
  desktopScreen();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('audit log', () => {
  it('lists entries and sends each filter to the server', async () => {
    signIn(VIEWER);
    const requests = mockApi({
      'GET /api/v1/platform/audit-log': () => ok([ENTRY], PAGE),
      'GET /api/v1/platform/audit-log/filters': () => ok(OPTIONS),
    });
    renderPage(<AuditLogPage />, '/audit');

    expect(await screen.findByText('Meera Iyer')).toBeInTheDocument();
    expect(screen.getByText('Changed')).toBeInTheDocument();
    expect(screen.getByText('name, passwordHash')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Export CSV/ })).not.toBeInTheDocument();

    await pick('Action', 'Exported');
    await pick('Person', 'Meera Iyer');
    await pick('Record type', 'User');
    fireEvent.change(screen.getByLabelText('Search the audit log'), { target: { value: 'asha ' } });
    fireEvent.keyDown(screen.getByLabelText('Search the audit log'), { key: 'Enter' });

    await waitFor(() => {
      const last = requests.filter((r) => r.url.pathname === '/api/v1/platform/audit-log').at(-1);
      expect(last?.url.searchParams.get('q')).toBe('asha');
      expect(filtersOf(last!.url)).toEqual([
        `actorId:eq:${MEERA}`,
        'action:eq:EXPORT',
        'entityType:eq:UserAccount',
      ]);
    });
    expect(screen.getByRole('button', { name: 'Clear filters' })).toBeInTheDocument();
  });

  it('shows every changed field, with sensitive values hidden, and opens a record’s history', async () => {
    signIn(VIEWER);
    const requests = mockApi({
      'GET /api/v1/platform/audit-log': () => ok([ENTRY], PAGE),
      'GET /api/v1/platform/audit-log/filters': () => ok(OPTIONS),
    });
    renderPage(<AuditLogPage />, '/audit');

    fireEvent.click(await screen.findByRole('button', { name: /^Details of changed user/ }));
    const drawer = await screen.findByRole('dialog');
    expect(within(drawer).getByText('Asha Rao')).toBeInTheDocument();
    expect(within(drawer).getAllByText('Hidden')).toHaveLength(2);
    expect(within(drawer).getByText('identity-service')).toBeInTheDocument();

    fireEvent.click(within(drawer).getByRole('button', { name: 'History of this record' }));
    await waitFor(() => {
      const last = requests.filter((r) => r.url.pathname === '/api/v1/platform/audit-log').at(-1);
      expect(filtersOf(last!.url)).toEqual([
        'entityType:eq:UserAccount',
        `entityId:eq:${ENTRY.entityId}`,
      ]);
    });
    expect(await screen.findByText(/Showing the history of one record/)).toBeInTheDocument();
  });

  it('exports with the same filters, and explains when the export is too large', async () => {
    signIn(EXPORTER);
    Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:csv'), revokeObjectURL: vi.fn() });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    let exports = 0;
    const requests = mockApi({
      'GET /api/v1/platform/audit-log': () => ok([ENTRY], PAGE),
      'GET /api/v1/platform/audit-log/filters': () => ok(OPTIONS),
      'GET /api/v1/platform/audit-log/export': () =>
        ++exports === 1
          ? { body: new Blob(['Time (UTC)'], { type: 'text/csv' }) }
          : fail(422, 'EXPORT_TOO_LARGE', 'The filters match 60000 entries; narrow them.'),
    });
    renderPage(<AuditLogPage />, '/audit?entityType=UserAccount', '/audit');

    const button = await screen.findByRole('button', { name: /Export CSV/ });
    await waitFor(() => expect(button).toBeEnabled());
    fireEvent.click(button);
    expect(await screen.findByText(/Export ready/)).toBeInTheDocument();
    expect(click).toHaveBeenCalled();
    const sent = requests.find((r) => r.url.pathname.endsWith('/export'));
    expect(filtersOf(sent!.url)).toEqual(['entityType:eq:UserAccount']);

    fireEvent.click(button);
    expect(await screen.findByText(/The filters match 60000 entries/)).toBeInTheDocument();
  });

  it('says so when nothing matches', async () => {
    signIn(VIEWER);
    mockApi({
      'GET /api/v1/platform/audit-log': () =>
        ok([], { page: 0, size: 25, totalElements: 0, totalPages: 0 }),
      'GET /api/v1/platform/audit-log/filters': () => ok(OPTIONS),
    });
    renderPage(<AuditLogPage />, '/audit?action=DELETE', '/audit');
    expect(await screen.findByText('Nothing matches these filters.')).toBeInTheDocument();
  });
});

describe('startOfDayIn', () => {
  it('finds midnight in the given time zone, also on a daylight-saving day', () => {
    expect(startOfDayIn('2026-12-14', 'Asia/Kolkata')).toBe('2026-12-13T18:30:00.000Z');
    expect(startOfDayIn('2026-12-14', 'UTC')).toBe('2026-12-14T00:00:00.000Z');
    expect(startOfDayIn('2026-03-08', 'America/New_York')).toBe('2026-03-08T05:00:00.000Z');
    expect(startOfDayIn('2026-03-09', 'America/New_York')).toBe('2026-03-09T04:00:00.000Z');
  });
});
