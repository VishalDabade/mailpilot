import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { Bounce, BounceMailbox, DomainRates } from './bounceApi';
import { BouncesTab } from './BouncesTab';
import type { EmailProvider } from './providerApi';
import { ProvidersTab } from './ProvidersTab';

const MAILBOXES = '/api/v1/delivery/bounce-mailboxes';
const BOUNCES = '/api/v1/delivery/bounces';
const PROVIDERS = '/api/v1/delivery/providers';
const SHOP: EmailProvider = {
  id: 'p1',
  name: 'Shop SMTP',
  kind: 'SMTP',
  host: 'smtp.example.com',
  port: 587,
  security: 'STARTTLS',
  region: null,
  username: 'news@example.com',
  hasPassword: true,
  perSecond: null,
  perHour: null,
  perDay: null,
  enabled: true,
  isDefault: true,
  lastTestAt: null,
  lastTestOk: null,
  lastTestMessage: null,
  version: 0,
};

/** A mailbox is added from its account's row on the Accounts tab. */
async function openInboxDialog(): Promise<HTMLElement> {
  renderPage(<ProvidersTab />, '/deliverability/accounts');
  fireEvent.click(await screen.findByRole('button', { name: 'More for Shop SMTP' }));
  fireEvent.click(await screen.findByRole('menuitem', { name: /Read its inbox/ }));
  return waitFor(() => {
    const d = screen
      .getAllByRole('dialog')
      .find((el) => within(el).queryAllByText('Add a mailbox').length);
    if (!d) throw new Error('No mailbox dialog');
    return d;
  });
}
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
  authMethod: 'PASSWORD',
  tenantId: null,
  clientId: null,
  hasPassword: true,
  checkedAt: null,
  checkOk: null,
  checkMessage: null,
  reportsFound: 0,
  repliesFound: 0,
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
  it('adds an account’s inbox from its row and reads it straight away', async () => {
    signIn(ALL);
    let mailboxes: BounceMailbox[] = [];
    const requests = mockApi({
      [`GET ${PROVIDERS}`]: () => ok([SHOP]),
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
          repliesFound: 0,
          message: '12 emails read, 2 bounces found',
          mailbox: mailboxes[0],
        });
      },
      [`GET ${BOUNCES}/rates`]: () => ok([]),
      [`GET ${BOUNCES}`]: () => ok([], { totalElements: 0 }),
    });
    const dialog = await openInboxDialog();
    type(within(dialog).getByLabelText('Name'), 'Returns');
    type(within(dialog).getByLabelText('IMAP server'), 'imap.example.com');
    type(within(dialog).getByLabelText('Sign-in name'), 'news@example.com');
    type(
      within(dialog).getByLabelText('Password', { selector: 'input[type="password"]' }),
      'secret',
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add and read' }));

    expect(
      await screen.findByText('Returns: 12 emails read, 2 bounces found.'),
    ).toBeInTheDocument();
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
      authMethod: 'PASSWORD',
    });
  });

  it.each([
    ['Microsoft 365', 'GRAPH'],
    ['Microsoft 365 over IMAP', 'MICROSOFT'],
  ])('adds a %s inbox that signs in with an app (%s)', async (label, auth) => {
    signIn(ALL);
    let mailboxes: BounceMailbox[] = [];
    const requests = mockApi({
      [`GET ${PROVIDERS}`]: () => ok([SHOP]),
      [`GET ${MAILBOXES}`]: () => ok(mailboxes),
      [`POST ${MAILBOXES}`]: (r) => {
        mailboxes = [
          {
            ...RETURNS,
            ...(r.body as object),
            id: 'm2',
            host: 'outlook.office365.com',
            hasPassword: true,
          } as BounceMailbox,
        ];
        return { status: 201, body: { data: mailboxes[0], traceId: 't' } };
      },
      [`POST ${MAILBOXES}/m2/read`]: () =>
        ok({
          ok: false,
          emailsRead: 0,
          reportsFound: 0,
          repliesFound: 0,
          message: 'Microsoft refused the client secret',
          mailbox: { ...mailboxes[0], checkOk: false, checkedAt: '2026-12-19T09:00:00Z' },
        }),
      [`GET ${BOUNCES}/rates`]: () => ok([]),
      [`GET ${BOUNCES}`]: () => ok([], { totalElements: 0 }),
    });
    const dialog = await openInboxDialog();
    fireEvent.click(within(dialog).getByText(label));
    expect(await within(dialog).findByLabelText('Directory (tenant) ID')).toBeInTheDocument();
    expect(within(dialog).queryByLabelText('IMAP server')).not.toBeInTheDocument();
    expect(within(dialog).getByText(/How to set up Microsoft 365/)).toBeInTheDocument();
    type(within(dialog).getByLabelText('Name'), 'HNT');
    type(within(dialog).getByLabelText('Directory (tenant) ID'), 'hareandturtle.onmicrosoft.com');
    type(within(dialog).getByLabelText('Application (client) ID'), 'not-a-guid');
    type(within(dialog).getByLabelText('Mailbox address'), 'hntapps@hareandturtle.ai');
    type(within(dialog).getByLabelText('Client secret'), 'app-secret');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add and read' }));
    expect(await within(dialog).findByText(/It looks like/)).toBeInTheDocument();
    type(
      within(dialog).getByLabelText('Application (client) ID'),
      '11111111-2222-3333-4444-555555555555',
    );
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add and read' }));

    await waitFor(() =>
      expect(requests.some((r) => r.method === 'POST' && r.url.pathname === MAILBOXES)).toBe(true),
    );
    const body = requests.find((r) => r.method === 'POST' && r.url.pathname === MAILBOXES)
      ?.body as Record<string, unknown>;
    expect(body).toMatchObject({
      authMethod: auth,
      host: 'outlook.office365.com',
      port: 993,
      security: 'SSL',
      tenantId: 'hareandturtle.onmicrosoft.com',
      clientId: '11111111-2222-3333-4444-555555555555',
      username: 'hntapps@hareandturtle.ai',
      password: 'app-secret',
    });
    expect(await screen.findByText('HNT: Microsoft refused the client secret')).toBeInTheDocument();
  });

  it('shows domain rates and bounces, and filters by kind', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${MAILBOXES}`]: () => ok([]),
      [`GET ${BOUNCES}/rates`]: () => ok([RATES]),
      [`GET ${BOUNCES}`]: () => ok([HARD], { totalElements: 1 }),
    });
    renderPage(<BouncesTab />, '/deliverability/accounts?tab=bounces', '/deliverability/accounts');

    expect(await screen.findByText('gone@example.org')).toBeInTheDocument();
    expect(screen.getByText('Hard bounce')).toBeInTheDocument();
    expect(
      screen.getByText('Suppressed', { selector: '.ant-tag, .ant-tag *' }),
    ).toBeInTheDocument();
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
    renderPage(<BouncesTab />, '/deliverability/accounts?tab=bounces', '/deliverability/accounts');

    expect(await screen.findByText('No bounces or complaints.')).toBeInTheDocument();
    expect(screen.queryByText('Mailboxes (bounces and replies)')).not.toBeInTheDocument();
    expect(requests.some((r) => r.url.pathname === MAILBOXES)).toBe(false);
  });
});
