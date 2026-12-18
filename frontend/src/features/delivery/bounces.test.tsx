import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { Bounce, BounceMailbox, DomainRates } from './bounceApi';
import { BouncesPage } from './BouncesPage';

const MAILBOXES = '/api/v1/delivery/bounce-mailboxes';
const BOUNCES = '/api/v1/delivery/bounces';
const ALL = {
  ...ADMIN_CLAIMS,
  name: 'Ada Admin',
  perms: [
    'deliverability.domain.view',
    'deliverability.provider.view',
    'deliverability.provider.create',
    'deliverability.provider.update',
    'deliverability.provider.delete',
  ],
};
const RETURNS: BounceMailbox = {
  id: 'm1',
  name: 'Returns',
  host: 'imap.example.com',
  port: 993,
  security: 'SSL',
  username: 'news@example.com',
  folder: 'INBOX',
  enabled: true,
  hasPassword: true,
  checkedAt: null,
  checkOk: null,
  checkMessage: null,
  reportsFound: 0,
  version: 0,
};
const HARD: Bounce = {
  id: 'b1',
  kind: 'HARD',
  email: 'gone@example.org',
  campaignId: 'c1',
  fromDomain: 'example.com',
  statusCode: '5.1.1',
  diagnostic: 'User unknown',
  source: 'MAILBOX',
  suppressed: true,
  occurredAt: '2026-12-17T10:00:00Z',
};
const RATES: DomainRates = {
  domain: 'example.com',
  days: 30,
  sent: 1000,
  hard: 30,
  soft: 10,
  blocked: 0,
  complaints: 4,
  bounceRate: 0.04,
  blockedRate: 0,
  complaintRate: 0.004,
  level: 'FAIL',
  advice: 'Spam complaints are above 0.3%.',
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

function type(el: HTMLElement, value: string) {
  fireEvent.change(el, { target: { value } });
}

describe('bounces page', () => {
  it('adds a bounce mailbox and reads it straight away', async () => {
    signIn(ALL);
    let mailboxes: BounceMailbox[] = [];
    const requests = mockApi({
      [`GET ${MAILBOXES}`]: () => ok(mailboxes),
      [`POST ${MAILBOXES}`]: (r) => {
        const m = { ...RETURNS, ...(r.body as object) };
        mailboxes = [m];
        return { status: 201, body: { data: m } };
      },
      [`POST ${MAILBOXES}/m1/read`]: () => {
        mailboxes = [
          {
            ...RETURNS,
            checkOk: true,
            checkedAt: '2026-12-18T09:00:00Z',
            checkMessage: '12 emails read, 2 bounces found',
            reportsFound: 2,
          },
        ];
        return ok({
          ok: true,
          emailsRead: 12,
          reportsFound: 2,
          message: '12 emails read, 2 bounces found',
          mailbox: mailboxes[0],
        });
      },
      [`GET ${BOUNCES}/rates`]: () => ok([]),
      [`GET ${BOUNCES}`]: () => ok([], { totalElements: 0 }),
    });
    renderPage(<BouncesPage />, '/deliverability/bounces');

    expect(await screen.findByText('No bounce mailboxes yet.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Add mailbox/ }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Add a bounce mailbox')).toBeInTheDocument();
    type(within(dialog).getByLabelText('Name'), 'Returns');
    type(within(dialog).getByLabelText('IMAP server'), 'imap.example.com');
    type(within(dialog).getByLabelText('Sign-in name'), 'news@example.com');
    type(within(dialog).getByLabelText('Password'), 'secret');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add and read' }));

    expect(await screen.findByText('Read')).toBeInTheDocument();
    expect(screen.getAllByText('12 emails read, 2 bounces found').length).toBeGreaterThan(0);
    const body = requests.find((r) => r.method === 'POST' && r.url.pathname === MAILBOXES)
      ?.body as Record<string, unknown>;
    expect(body).toMatchObject({
      name: 'Returns',
      host: 'imap.example.com',
      port: 993,
      security: 'SSL',
      username: 'news@example.com',
      password: 'secret',
      folder: 'INBOX',
      enabled: true,
    });
  });

  it('shows domain rates and bounces, and filters by kind', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${MAILBOXES}`]: () => ok([]),
      [`GET ${BOUNCES}/rates`]: () => ok([RATES]),
      [`GET ${BOUNCES}`]: () => ok([HARD], { totalElements: 1 }),
    });
    renderPage(<BouncesPage />, '/deliverability/bounces');

    expect(await screen.findByText('gone@example.org')).toBeInTheDocument();
    expect(screen.getByText('Hard bounce')).toBeInTheDocument();
    expect(screen.getByText('Suppressed', { selector: '.ant-tag' })).toBeInTheDocument();
    expect(screen.getByText('5.1.1 · User unknown')).toBeInTheDocument();
    expect(screen.getByText('Too high')).toBeInTheDocument();
    expect(screen.getByText('4% (40)')).toBeInTheDocument();
    expect(screen.getByText('0.4% (4)')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Complaints', { selector: '.ant-segmented-item-label' }));
    await waitFor(() =>
      expect(
        requests.some(
          (r) => r.url.pathname === BOUNCES && r.url.searchParams.get('kind') === 'COMPLAINT',
        ),
      ).toBe(true),
    );
  });

  it('hides the mailboxes from people who cannot see providers', async () => {
    signIn({ ...ALL, perms: ['deliverability.domain.view'] });
    const requests = mockApi({
      [`GET ${BOUNCES}/rates`]: () => ok([]),
      [`GET ${BOUNCES}`]: () => ok([], { totalElements: 0 }),
    });
    renderPage(<BouncesPage />, '/deliverability/bounces');

    expect(await screen.findByText('No bounces or complaints.')).toBeInTheDocument();
    expect(screen.queryByText('Bounce mailboxes')).not.toBeInTheDocument();
    expect(requests.some((r) => r.url.pathname === MAILBOXES)).toBe(false);
  });
});
