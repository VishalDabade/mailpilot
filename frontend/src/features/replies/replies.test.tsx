import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { framedHtml, type ReplyDetail, type ReplyRow } from './replyApi';
import { RepliesPage } from './RepliesPage';

const BASE = '/api/v1/delivery/replies';
const CLAIMS = {
  ...ADMIN_CLAIMS,
  name: 'Ana Owner',
  perms: ['campaign.reply.view', 'campaign.campaign.view', 'audience.contact.view'],
};
const ANN: ReplyRow = {
  id: 'r1',
  fromEmail: 'ann@example.org',
  fromName: 'Ann Example',
  subject: 'Re: Winter sale',
  snippet: 'Yes please, send me the price list.',
  campaignId: 'c1',
  campaignName: 'Winter sale',
  contactId: 'k1',
  mailboxId: 'm1',
  mailboxName: 'Shop inbox',
  autoReply: false,
  hasAttachments: true,
  receivedAt: '2026-12-19T09:00:00Z',
  read: false,
};
const DETAIL: ReplyDetail = {
  reply: ANN,
  text: 'Yes please, send me the price list.',
  html: '<p>Yes please</p><img src="https://track.example/p.gif">',
  attachments: [{ name: 'order.pdf', size: 2048 }],
  tooLarge: false,
  matchedBy: 'HEADER',
  mailboxAddress: 'news@shop.example',
  answeredSubject: 'Winter sale',
  answeredAt: '2026-12-18T09:00:00Z',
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

function api(rows: ReplyRow[] = [ANN]) {
  return mockApi({
    [`GET ${BASE}`]: () => ok(rows, { totalElements: rows.length }),
    [`GET ${BASE}/summary`]: () => ok({ unread: rows.filter((r) => !r.read).length }),
    [`GET ${BASE}/filters`]: () =>
      ok({
        mailboxes: rows.length ? [{ id: 'm1', name: 'Shop inbox', replies: 1 }] : [],
        campaigns: rows.length ? [{ id: 'c1', name: 'Winter sale', replies: 1 }] : [],
      }),
    [`GET ${BASE}/r1`]: () => ok(DETAIL),
    [`PUT ${BASE}/r1/read`]: () => ok({ ...ANN, read: true }),
    [`DELETE ${BASE}/r1/read`]: () => ok({ ...ANN, read: false }),
  });
}

describe('replies page', () => {
  it('lists replies, opens one, marks it read and keeps remote images blocked until asked', async () => {
    signIn(CLAIMS);
    const requests = api();
    renderPage(<RepliesPage />, '/replies');

    const item = await screen.findByRole('button', { name: /Unread\. Reply from Ann Example/ });
    expect(screen.getByText('Yes please, send me the price list.')).toBeInTheDocument();
    // automatic replies are left out unless asked
    const first = requests.find((r) => r.url.pathname === BASE);
    expect(first?.url.searchParams.get('auto')).toBe('false');

    fireEvent.click(item);
    const frame = await screen.findByTitle('Reply from ann@example.org');
    expect(frame.getAttribute('sandbox')).toBe('allow-popups allow-popups-to-escape-sandbox');
    expect(frame.getAttribute('srcdoc')).toContain('img-src data: cid:;');
    await waitFor(() =>
      expect(requests.some((r) => r.method === 'PUT' && r.url.pathname === `${BASE}/r1/read`)).toBe(
        true,
      ),
    );
    expect(screen.getByText('order.pdf')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Reply/ }).getAttribute('href')).toBe(
      'mailto:ann%40example.org?subject=Re%3A%20Winter%20sale',
    );
    expect(screen.getByRole('link', { name: 'Winter sale' }).getAttribute('href')).toBe(
      '/campaigns/c1',
    );

    fireEvent.click(screen.getByRole('button', { name: 'Show images' }));
    expect(screen.getByTitle('Reply from ann@example.org').getAttribute('srcdoc')).toContain(
      'img-src data: cid: https: http:',
    );

    fireEvent.click(screen.getByRole('radio', { name: 'Plain text' }));
    expect(screen.queryByTitle('Reply from ann@example.org')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Mark unread' }));
    await waitFor(() =>
      expect(
        requests.some((r) => r.method === 'DELETE' && r.url.pathname === `${BASE}/r1/read`),
      ).toBe(true),
    );
  });

  it('filters by unread and asks for automatic replies when switched on', async () => {
    signIn(CLAIMS);
    const requests = api();
    renderPage(<RepliesPage />, '/replies?campaignId=c1', '/replies');

    await screen.findByRole('button', { name: /Reply from Ann Example/ });
    const lists = () => requests.filter((r) => r.url.pathname === BASE);
    expect(lists()[0]?.url.searchParams.get('campaignId')).toBe('c1');

    fireEvent.click(screen.getByText(/^Unread/));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.get('unread')).toBe('true'));

    fireEvent.click(screen.getByRole('switch', { name: 'Show automatic replies' }));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.has('auto')).toBe(false));
  });

  it('says where replies come from when there are none', async () => {
    signIn(CLAIMS);
    api([]);
    renderPage(<RepliesPage />, '/replies');

    expect(await screen.findByText('No replies yet.')).toBeInTheDocument();
    expect(screen.getByText('Replies are read from the senders’ mailboxes.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Deliverability → Bounces' })).toBeInTheDocument();
  });
});

describe('framed reply HTML', () => {
  it('allows no scripts or requests, and remote images only when asked', () => {
    const page = framedHtml('<p>Hi</p>', false);
    expect(page).toContain("default-src 'none'");
    expect(page).not.toContain('https:');
    expect(framedHtml('<p>Hi</p>', true)).toContain('img-src data: cid: https: http:');
  });
});
