import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { CampaignReportsPage } from './CampaignReportsPage';
import { ContactReportsPage } from './ContactReportsPage';
import type { AudienceRow, CampaignReport, ContactReport, Metrics } from './reportApi';
import { presetPeriod } from './reportPeriods';
import dayjs from 'dayjs';

const CAMPAIGNS = '/api/v1/delivery/reports/campaigns';
const AUDIENCE = '/api/v1/audience/reports';
const VIEWER = { ...ADMIN_CLAIMS, name: 'Vik Viewer', perms: ['analytics.report.view'] };
const EXPORTER = {
  ...ADMIN_CLAIMS,
  name: 'Ada Admin',
  perms: ['analytics.report.view', 'analytics.report.export'],
};

const METRICS: Metrics = {
  recipients: 4,
  sent: 4,
  delivered: 3,
  bounced: 1,
  complained: 0,
  unsubscribed: 1,
  uniqueOpens: 2,
  opens: 3,
  uniqueClicks: 1,
  clicks: 1,
  deliveryRate: 0.75,
  bounceRate: 0.25,
  openRate: 2 / 3,
  clickRate: 1 / 3,
  clickToOpenRate: 0.5,
  unsubscribeRate: 1 / 3,
  complaintRate: 0,
  replied: 0,
  replyRate: 0,
};
const REPORT: CampaignReport = {
  from: '2026-12-13',
  to: '2026-12-19',
  timeZone: 'Asia/Kolkata',
  totals: METRICS,
  days: ['2026-12-18', '2026-12-19'].map((date, i) => ({
    date,
    sent: i ? 4 : 0,
    opens: i ? 3 : 0,
    uniqueOpens: i ? 2 : 0,
    clicks: i,
    uniqueClicks: i,
    bounces: i,
    unsubscribes: i,
  })),
  campaigns: [
    {
      campaignId: 'c1',
      name: 'Spring sale',
      sentAt: '2026-12-19T05:00:00Z',
      status: 'SENT',
      trackOpens: true,
      trackClicks: false,
      metrics: METRICS,
    },
  ],
  options: [
    { campaignId: 'c1', name: 'Spring sale' },
    { campaignId: 'c2', name: 'Winter news' },
  ],
};

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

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

describe('report periods', () => {
  it('end today and cover the days chosen', () => {
    const today = dayjs('2026-12-19');
    expect(presetPeriod('7', today)).toEqual({ from: '2026-12-13', to: '2026-12-19' });
    expect(presetPeriod('30', today)).toEqual({ from: '2026-11-20', to: '2026-12-19' });
    expect(presetPeriod('month', today)).toEqual({ from: '2026-12-01', to: '2026-12-19' });
  });
});

describe('campaign reports', () => {
  it('shows totals, a daily chart with a table view and the campaigns, filtered by period and campaign', async () => {
    signIn(VIEWER);
    const requests = mockApi({ [`GET ${CAMPAIGNS}`]: () => ok(REPORT) });
    renderPage(<CampaignReportsPage />, '/reports/campaigns');

    expect(await screen.findByText('Spring sale')).toBeInTheDocument();
    expect(screen.getAllByText('75%', { selector: 'div' })).toHaveLength(1);
    expect(screen.getByText('66.67%', { selector: 'div' })).toBeInTheDocument();
    expect(screen.getByText('Clicks off')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Export CSV/ })).not.toBeInTheDocument();
    const first = requests[0]!.url.searchParams;
    expect(first.get('to')).toBe(dayjs().format('YYYY-MM-DD'));
    expect(first.get('from')).toBe(dayjs().subtract(29, 'day').format('YYYY-MM-DD'));
    expect(first.get('tz')).toBeTruthy();

    // hover a day: a tooltip with each series; the table view lists the same numbers
    fireEvent.mouseEnter(screen.getAllByTestId('chart-day')[1]!);
    const tip = screen.getByRole('tooltip');
    expect(within(tip).getByText('Opened')).toBeInTheDocument();
    expect(within(tip).getByText('4')).toBeInTheDocument();
    fireEvent.click(screen.getByText('Table'));
    expect(screen.getByRole('columnheader', { name: 'Day' })).toBeInTheDocument();

    fireEvent.click(screen.getByText('Last 7 days'));
    await waitFor(() =>
      expect(requests.at(-1)!.url.searchParams.get('from')).toBe(
        dayjs().subtract(6, 'day').format('YYYY-MM-DD'),
      ),
    );
    await pick('Campaign', 'Winter news');
    await waitFor(() => expect(requests.at(-1)!.url.searchParams.get('campaignId')).toBe('c2'));
  });

  it('exports the report as CSV for someone who may export', async () => {
    signIn(EXPORTER);
    Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:csv'), revokeObjectURL: vi.fn() });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    const requests = mockApi({
      [`GET ${CAMPAIGNS}`]: () => ok(REPORT),
      [`GET ${CAMPAIGNS}/export`]: () => ({ body: new Blob(['Campaign'], { type: 'text/csv' }) }),
    });
    renderPage(<CampaignReportsPage />, '/reports/campaigns?period=7', '/reports/campaigns');

    const button = await screen.findByRole('button', { name: /Export CSV/ });
    await waitFor(() => expect(button).toBeEnabled());
    fireEvent.click(button);
    await waitFor(() => expect(click).toHaveBeenCalled());
    const sent = requests.find((r) => r.url.pathname.endsWith('/export'))!.url.searchParams;
    expect(sent.get('from')).toBe(dayjs().subtract(6, 'day').format('YYYY-MM-DD'));
  });

  it('says so when no campaign was sent', async () => {
    signIn(VIEWER);
    mockApi({
      [`GET ${CAMPAIGNS}`]: () =>
        ok({
          ...REPORT,
          campaigns: [],
          totals: { ...METRICS, sent: 0, openRate: null },
        }),
    });
    renderPage(<CampaignReportsPage />, '/reports/campaigns');
    expect(await screen.findByText('No campaigns were sent in this period.')).toBeInTheDocument();
  });
});

const CONTACTS: ContactReport = {
  from: '2026-12-18',
  to: '2026-12-19',
  timeZone: 'Asia/Kolkata',
  summary: {
    total: 120,
    byStatus: { SUBSCRIBED: 110, UNSUBSCRIBED: 10 },
    added: 20,
    deleted: 2,
    unsubscribed: 3,
    bounced: 1,
    complained: 0,
    active: 30,
    activeRate: 0.25,
  },
  days: [
    { date: '2026-12-18', added: 5, deleted: 0, unsubscribed: 1, total: 105 },
    { date: '2026-12-19', added: 15, deleted: 2, unsubscribed: 2, total: 118 },
  ],
  sources: [
    { source: 'IMPORT', contacts: 15 },
    { source: 'FORM', contacts: 5 },
  ],
};
const LIST: AudienceRow = {
  id: 'l1',
  name: 'Newsletter',
  status: null,
  members: 80,
  added: 10,
  active: 20,
  opened: 25,
  clicked: 7,
  activeRate: 0.25,
};
const GROUP: AudienceRow = { ...LIST, id: 'g1', name: 'VIP', status: 'INACTIVE', members: 5 };

describe('contact reports', () => {
  it('shows growth and sources, filters by list, and lists engagement per list and group', async () => {
    signIn(VIEWER);
    const requests = mockApi({
      [`GET ${AUDIENCE}/contacts`]: () => ok(CONTACTS),
      [`GET ${AUDIENCE}/lists`]: () => ok([LIST]),
      [`GET ${AUDIENCE}/groups`]: () => ok([GROUP]),
    });
    renderPage(<ContactReportsPage />, '/reports/contacts');

    expect(await screen.findByText('Imported')).toBeInTheDocument();
    expect(screen.getByText('15 (75%)')).toBeInTheDocument();
    expect(screen.getByText('30 opened or clicked')).toBeInTheDocument();
    await pick('List', 'Newsletter');
    await waitFor(() => {
      const last = requests.filter((r) => r.url.pathname === `${AUDIENCE}/contacts`).at(-1);
      expect(last!.url.searchParams.get('listId')).toBe('l1');
    });
    await pick('Source', 'Sign-up form');
    await waitFor(() => {
      const last = requests.filter((r) => r.url.pathname === `${AUDIENCE}/contacts`).at(-1);
      expect(last!.url.searchParams.get('source')).toBe('FORM');
    });

    fireEvent.click(screen.getByRole('tab', { name: 'Lists' }));
    expect(await screen.findByText('20 (25%)')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('tab', { name: 'Groups' }));
    expect(await screen.findByText('Inactive')).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'VIP Inactive' })).toBeInTheDocument();
  });

  it('exports the tab shown', async () => {
    signIn(EXPORTER);
    Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:csv'), revokeObjectURL: vi.fn() });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    const requests = mockApi({
      [`GET ${AUDIENCE}/contacts`]: () => ok(CONTACTS),
      [`GET ${AUDIENCE}/lists`]: () => ok([LIST]),
      [`GET ${AUDIENCE}/groups`]: () => ok([GROUP]),
      [`GET ${AUDIENCE}/groups/export`]: () => ({
        body: new Blob(['Group'], { type: 'text/csv' }),
      }),
    });
    renderPage(<ContactReportsPage />, '/reports/contacts?tab=groups', '/reports/contacts');

    expect(await screen.findByText('VIP')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Export CSV/ }));
    await waitFor(() => expect(click).toHaveBeenCalled());
    expect(requests.some((r) => r.url.pathname === `${AUDIENCE}/groups/export`)).toBe(true);
  });
});
