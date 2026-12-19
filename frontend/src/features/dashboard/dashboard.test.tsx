import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import dayjs from 'dayjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Campaign } from '@/features/campaigns/campaignApi';
import type { Metrics } from '@/features/reports/reportApi';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { AudienceOverview, CampaignOverview, DeliveryOverview } from './dashboardApi';
import { DashboardPage } from './DashboardPage';

const EVERYTHING = {
  ...ADMIN_CLAIMS,
  name: 'Mia Manager',
  perms: [
    'dashboard.overview.view',
    'campaign.campaign.view',
    'campaign.campaign.create',
    'audience.contact.view',
    'audience.contact.import',
    'analytics.report.view',
  ],
};

const METRICS: Metrics = {
  recipients: 40,
  sent: 40,
  delivered: 38,
  bounced: 2,
  complained: 0,
  unsubscribed: 1,
  uniqueOpens: 19,
  opens: 30,
  uniqueClicks: 4,
  clicks: 6,
  deliveryRate: 0.95,
  bounceRate: 0.05,
  openRate: 0.5,
  clickRate: 4 / 38,
  clickToOpenRate: 4 / 19,
  unsubscribeRate: 0.025,
  complaintRate: 0,
};

const FROM = '2026-12-18';
const TO = '2026-12-19';
const DAYS = [FROM, TO];

const DELIVERY: DeliveryOverview = {
  from: FROM,
  to: TO,
  timeZone: 'Asia/Kolkata',
  campaignsSent: 3,
  totals: METRICS,
  days: DAYS.map((date, i) => ({
    date,
    sent: i ? 40 : 0,
    opens: i ? 30 : 0,
    uniqueOpens: i ? 19 : 0,
    clicks: i ? 6 : 0,
    uniqueClicks: i ? 4 : 0,
    bounces: i ? 2 : 0,
    unsubscribes: i,
  })),
  sentThisMonth: 1234,
  monthStart: '2026-12-01',
};

const AUDIENCE: AudienceOverview = {
  from: FROM,
  to: TO,
  timeZone: 'Asia/Kolkata',
  summary: {
    total: 1500,
    byStatus: { SUBSCRIBED: 1400, UNSUBSCRIBED: 100 },
    added: 25,
    deleted: 0,
    unsubscribed: 1,
    bounced: 2,
    complained: 0,
    active: 19,
    activeRate: 0.01,
  },
  days: DAYS.map((date, i) => ({
    date,
    added: i ? 25 : 0,
    deleted: 0,
    unsubscribed: i,
    total: 1500,
  })),
  recent: [
    {
      id: 'a1',
      contactId: 'k1',
      email: 'riya@example.com',
      type: 'EMAIL_OPENED',
      occurredAt: '2026-12-19T06:00:00Z',
      actorName: 'MailPilot',
      details: { campaignName: 'Winter sale' },
    },
  ],
};

function campaign(id: string, name: string, extra: Partial<Campaign> = {}): Campaign {
  return {
    id,
    name,
    description: null,
    type: 'REGULAR',
    status: 'DRAFT',
    archived: false,
    recipients: {
      lists: [],
      groups: [],
      segments: [],
      excludeLists: [],
      excludeGroups: [],
      excludeSegments: [],
    },
    recipientsEstimate: null,
    recipientsSummary: null,
    senderId: null,
    fromName: null,
    fromEmail: null,
    replyTo: null,
    subject: null,
    previewText: null,
    tracking: { opens: true, clicks: true },
    sendMode: 'NOW',
    scheduledAt: null,
    timeZone: null,
    contentId: null,
    ownerId: 'u1',
    ownerName: 'Mia Manager',
    updatedByName: 'Mia Manager',
    createdAt: '2026-12-18T05:00:00Z',
    updatedAt: '2026-12-18T05:00:00Z',
    checklist: { to: true, from: true, subject: false, sendTime: true, content: false },
    done: 3,
    version: 1,
    sending: null,
    ...extra,
  };
}

const CAMPAIGNS: CampaignOverview = {
  total: 7,
  byStatus: {
    DRAFT: 2,
    SCHEDULED: 1,
    PROCESSING: 0,
    SENDING: 0,
    SENT: 3,
    PAUSED: 0,
    CANCELLED: 0,
    FAILED: 1,
  },
  scheduled: [
    campaign('s1', 'New year offer', {
      status: 'SCHEDULED',
      sendMode: 'SCHEDULED',
      scheduledAt: '2026-12-31T04:30:00Z',
    }),
  ],
  drafts: [campaign('d1', 'February news')],
  failed: [
    campaign('f1', 'Broken send', {
      status: 'FAILED',
      sending: {
        requestedAt: '2026-12-17T05:00:00Z',
        startedAt: null,
        finishedAt: null,
        total: null,
        sent: null,
        failed: null,
        failureReason: 'The sender is no longer verified',
      },
    }),
  ],
  recent: [],
};

describe('dashboard', () => {
  beforeEach(() => desktopScreen());
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    setSession(null);
  });

  it('shows the figures, charts, campaigns, recent activity, usage and quick actions', async () => {
    signIn(EVERYTHING);
    const requests = mockApi({
      'GET /api/v1/delivery/dashboard': () => ok(DELIVERY),
      'GET /api/v1/audience/dashboard': () => ok(AUDIENCE),
      'GET /api/v1/campaigns/overview': () => ok(CAMPAIGNS),
    });
    renderPage(<DashboardPage />);

    expect(
      await screen.findByRole('heading', { name: 'Welcome, Mia Manager' }),
    ).toBeInTheDocument();
    const overview = await screen.findByRole('region', { name: 'Overview' });
    await within(overview).findByText('1,500');
    expect(within(overview).getByText('25 added in the last 30 days')).toBeInTheDocument();
    expect(within(overview).getByText('7')).toBeInTheDocument();
    expect(within(overview).getByText('2 drafts')).toBeInTheDocument();
    expect(within(overview).getByText('38')).toBeInTheDocument();
    expect(within(overview).getByText('50%')).toBeInTheDocument();
    expect(within(overview).getByText('19 people opened')).toBeInTheDocument();
    expect(within(overview).getByText('5%')).toBeInTheDocument();
    expect(within(overview).getByText('2.5%')).toBeInTheDocument();

    expect(screen.getByText('Campaign performance')).toBeInTheDocument();
    expect(screen.getByText('Contact growth')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Campaign reports' })).toHaveAttribute(
      'href',
      '/reports/campaigns',
    );

    // campaigns: what is coming up, then the drafts and failed ones
    expect(screen.getByRole('tab', { name: 'Coming up (1)' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'New year offer' })).toHaveAttribute(
      'href',
      '/campaigns/s1',
    );
    fireEvent.click(screen.getByRole('tab', { name: 'Failed (1)' }));
    expect(await screen.findByText('The sender is no longer verified')).toBeInTheDocument();

    // recent contact activity opens the contact
    expect(screen.getByRole('link', { name: 'riya@example.com' })).toHaveAttribute(
      'href',
      '/contacts/k1',
    );
    expect(screen.getByText('Opened the campaign Winter sale')).toBeInTheDocument();
    expect(screen.getByText('1,234')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /New campaign/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Import contacts/ })).toBeInTheDocument();

    // another number of days loads the figures for it
    const first = requests.find((r) => r.url.pathname === '/api/v1/delivery/dashboard');
    expect(first?.url.searchParams.get('from')).toBe(
      dayjs().subtract(29, 'day').format('YYYY-MM-DD'),
    );
    fireEvent.click(screen.getByText('7 days'));
    await waitFor(() =>
      expect(
        requests.some(
          (r) =>
            r.url.pathname === '/api/v1/audience/dashboard' &&
            r.url.searchParams.get('from') === dayjs().subtract(6, 'day').format('YYYY-MM-DD'),
        ),
      ).toBe(true),
    );
  });

  it('shows only the campaigns to someone without the dashboard figures', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['campaign.campaign.view'] });
    const requests = mockApi({
      'GET /api/v1/campaigns/overview': () => ok(CAMPAIGNS),
    });
    renderPage(<DashboardPage />);
    expect(await screen.findByRole('link', { name: 'New year offer' })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Overview' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /New campaign/ })).not.toBeInTheDocument();
    expect(requests.map((r) => r.url.pathname)).toEqual(['/api/v1/campaigns/overview']);
  });

  it('leaves out contact activity for someone who may not see contacts', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['dashboard.overview.view'] });
    mockApi({
      'GET /api/v1/delivery/dashboard': () => ok(DELIVERY),
      'GET /api/v1/audience/dashboard': () => ok({ ...AUDIENCE, recent: null }),
    });
    renderPage(<DashboardPage />);
    expect(await screen.findByText('Account usage')).toBeInTheDocument();
    expect(screen.queryByText('Recent contact activity')).not.toBeInTheDocument();
    expect(screen.queryByText('Campaigns')).not.toBeInTheDocument();
  });

  it('points to the menu when there is nothing to show', () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['access.user.view'] });
    mockApi({});
    renderPage(<DashboardPage />);
    expect(screen.getByText(/Use the menu to open the parts of MailPilot/)).toBeInTheDocument();
  });
});
