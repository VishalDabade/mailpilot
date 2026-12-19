import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { CampaignRecipientsPage } from './CampaignRecipientsPage';
import type { RecipientOverview, RecipientRow } from './reportApi';

const BASE = '/api/v1/delivery/reports/campaigns/c1/recipients';
const VIEWER = {
  ...ADMIN_CLAIMS,
  name: 'Ada Admin',
  perms: ['analytics.report.view', 'analytics.report.export', 'audience.contact.view'],
};
const OVERVIEW: RecipientOverview = {
  campaignId: 'c1',
  name: 'Spring sale',
  recipients: 2,
  links: [
    { url: 'https://shop.example/sale', people: 1, clicks: 3 },
    { url: 'https://shop.example/new', people: 0, clicks: 0 },
  ],
};
const ANA: RecipientRow = {
  messageId: 'm1',
  contactId: 'k1',
  email: 'ana@example.com',
  status: 'SENT',
  sentAt: '2026-12-19T05:00:00Z',
  bounce: null,
  openedAt: '2026-12-19T05:05:00Z',
  opens: 2,
  clickedAt: '2026-12-19T05:06:00Z',
  clicks: 3,
  unsubscribedAt: '2026-12-19T06:00:00Z',
  links: [
    {
      url: 'https://shop.example/sale',
      clicks: 3,
      firstAt: '2026-12-19T05:06:00Z',
      lastAt: '2026-12-19T05:30:00Z',
    },
  ],
};
const BO: RecipientRow = {
  ...ANA,
  messageId: 'm2',
  contactId: 'k2',
  email: 'bo@example.com',
  openedAt: null,
  opens: 0,
  clickedAt: null,
  clicks: 0,
  unsubscribedAt: null,
  links: [],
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

describe('campaign recipients', () => {
  it('lists each recipient with opens, clicks and the links clicked, filtered and searched', async () => {
    signIn(VIEWER);
    const requests = mockApi({
      [`GET ${BASE}/overview`]: () => ok(OVERVIEW),
      [`GET ${BASE}`]: (r) =>
        r.url.searchParams.get('show') === 'NOT_OPENED'
          ? ok([BO], { page: 0, size: 20, totalElements: 1, totalPages: 1 })
          : ok([ANA, BO], { page: 0, size: 20, totalElements: 2, totalPages: 1 }),
      [`GET ${BASE}/export`]: () => ({ body: new Blob(['Email'], { type: 'text/csv' }) }),
    });
    renderPage(
      <CampaignRecipientsPage />,
      '/reports/campaigns/c1',
      '/reports/campaigns/:campaignId',
    );

    expect(await screen.findByRole('link', { name: 'ana@example.com' })).toHaveAttribute(
      'href',
      '/contacts/k1',
    );
    expect(screen.getByRole('heading', { name: 'Spring sale' })).toBeInTheDocument();
    expect(screen.getByText('2×')).toBeInTheDocument();
    expect(screen.getAllByText('3×').length).toBeGreaterThan(0);
    expect(screen.getByText('Unsubscribed', { selector: '.ant-tag' })).toBeInTheDocument();
    expect(screen.getByText('(3×)')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Did not open'));
    await waitFor(() => expect(requests.at(-1)!.url.searchParams.get('show')).toBe('NOT_OPENED'));
    expect(await screen.findByText('bo@example.com')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('ana@example.com')).not.toBeInTheDocument());

    fireEvent.click(screen.getByRole('button', { name: 'Who clicked' }));
    await waitFor(() => {
      const last = requests.at(-1)!.url.searchParams;
      expect(last.get('link')).toBe('https://shop.example/sale');
      expect(last.get('show')).toBe('ALL');
    });

    fireEvent.change(screen.getByLabelText('Search by email'), { target: { value: 'ana' } });
    await waitFor(() => expect(requests.at(-1)!.url.searchParams.get('q')).toBe('ana'));
  });

  it('says so when the campaign was never sent', async () => {
    signIn(VIEWER);
    mockApi({
      [`GET ${BASE}/overview`]: () => ({
        status: 404,
        body: { error: { code: 'CAMPAIGN_NOT_SENT', message: 'This campaign has not been sent.' } },
      }),
      [`GET ${BASE}`]: () => ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
    });
    renderPage(
      <CampaignRecipientsPage />,
      '/reports/campaigns/c1',
      '/reports/campaigns/:campaignId',
    );
    expect(await screen.findByText(/This campaign has not been sent/)).toBeInTheDocument();
  });
});
