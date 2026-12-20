import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { DomainDetailPage } from './DomainDetailPage';
import type { Sender, SendingDomain } from './domainApi';
import { DomainsPage } from './DomainsPage';
import { SendersTab } from './SendersTab';
import { SendTestDialog } from './SendTestDialog';

const DOMAINS = '/api/v1/delivery/domains';
const SENDERS = '/api/v1/delivery/senders';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: [
    'deliverability.domain.view',
    'deliverability.domain.create',
    'deliverability.domain.delete',
    'deliverability.sender.view',
    'deliverability.sender.create',
    'deliverability.sender.update',
    'deliverability.sender.delete',
    'deliverability.settings.update',
    'design.template.test',
  ],
};
const RULES = '/api/v1/delivery/sending-rules';
const required = (on: boolean, affected = 0) => ({
  [`GET ${RULES}`]: () => ok({ requireVerifiedDomain: on, sendersAffected: affected, version: 1 }),
});
const PENDING: SendingDomain = {
  id: 'd1',
  name: 'news.acme.com',
  status: 'PENDING',
  records: [
    {
      key: 'OWNERSHIP',
      type: 'TXT',
      host: '_mailpilot.news.acme.com',
      value: 'mailpilot-verification=abc',
      required: true,
      ok: true,
      found: null,
      advice: null,
    },
    {
      key: 'DKIM',
      type: 'TXT',
      host: 'mailpilot._domainkey.news.acme.com',
      value: 'v=DKIM1; k=rsa; p=MIIB',
      required: true,
      ok: false,
      found: null,
      advice: 'Add this TXT record.',
    },
    {
      key: 'SPF',
      type: 'TXT',
      host: 'news.acme.com',
      value: 'v=spf1 include:amazonses.com ~all',
      required: false,
      ok: false,
      found: null,
      advice: 'Add an SPF record that lets your email provider send for this domain.',
    },
    {
      key: 'DMARC',
      type: 'TXT',
      host: '_dmarc.news.acme.com',
      value: 'v=DMARC1; p=none;',
      required: false,
      ok: null,
      found: null,
      advice: null,
    },
  ],
  checkProblem: 'MailPilot could not find the DKIM record',
  lastCheckedAt: '2026-12-16T09:00:00Z',
  verifiedAt: null,
  addedByName: 'Super Admin',
  createdAt: '2026-12-16T08:00:00Z',
  senders: 0,
  health: {
    verdict: 'NOT_CHECKED',
    summary: 'Not checked yet: click Check now',
    providerName: 'Amazon SES',
    providerHost: 'email-smtp.eu-west-1.amazonaws.com',
    providerChosen: false,
    items: [],
  },
  dkimSelector: null,
  providerId: null,
  tracking: { host: null, ok: null, target: 'track.mailpilot.example' },
  version: 0,
};
const VERIFIED: SendingDomain = {
  ...PENDING,
  status: 'VERIFIED',
  checkProblem: null,
  verifiedAt: '2026-12-16T09:05:00Z',
  records: PENDING.records.map((r) => ({ ...r, ok: true, advice: null })),
};
const NEWS: Sender = {
  id: 's1',
  email: 'news@news.acme.com',
  name: 'Acme News',
  replyTo: null,
  domainId: 'd1',
  domainName: 'news.acme.com',
  domainStatus: 'VERIFIED',
  canSend: true,
  isDefault: true,
  warning: null,
  version: 0,
};

const AT_RISK: SendingDomain = {
  ...PENDING,
  health: {
    verdict: 'SPAM',
    summary: 'Emails will go to spam: neither SPF nor DKIM passes and your DMARC says quarantine',
    providerName: 'Microsoft 365',
    providerHost: 'smtp.office365.com',
    providerChosen: false,
    items: [
      {
        key: 'SPF',
        level: 'FAIL',
        title: 'SPF does not allow Microsoft 365',
        detail: 'Your SPF record lets other servers send, but not Microsoft 365.',
        record: {
          type: 'TXT',
          host: 'news.acme.com',
          value: 'v=spf1 include:_spf.mail.hostinger.com include:spf.protection.outlook.com ~all',
        },
        steps: null,
      },
      {
        key: 'DKIM',
        level: 'FAIL',
        title: 'No DKIM signature for Microsoft 365',
        detail: 'No DKIM record of Microsoft 365 was found.',
        record: null,
        steps: 'Open the Microsoft Defender portal, Email authentication settings, DKIM.',
      },
      {
        key: 'DMARC',
        level: 'WARN',
        title: 'DMARC p=none: reports only',
        detail: 'Emails still arrive.',
        record: null,
        steps: null,
      },
    ],
  },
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

async function dialogTitled(title: string): Promise<HTMLElement> {
  return waitFor(() => {
    const d = screen.getAllByRole('dialog').find((el) => within(el).queryAllByText(title).length);
    if (!d) throw new Error(`No dialog titled ${title}`);
    return d;
  });
}

describe('sending domains', () => {
  it('adds a domain and opens it to show the records to add', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${DOMAINS}`]: () => ok([]),
      [`POST ${DOMAINS}`]: () => ({ status: 201, body: { data: PENDING } }),
      [`GET ${DOMAINS}/d1`]: () => ok(PENDING),
    });
    const { router } = renderRoutes(
      [
        { path: '/deliverability/domains', element: <DomainsPage /> },
        { path: '/deliverability/domains/:id', element: <DomainDetailPage /> },
      ],
      '/deliverability/domains',
    );
    expect(await screen.findByText('No sending domains yet.')).toBeInTheDocument();
    fireEvent.click(screen.getAllByRole('button', { name: /Add domain/ })[0]!);
    const dialog = await dialogTitled('Add a sending domain');
    fireEvent.change(within(dialog).getByLabelText('Domain'), {
      target: { value: 'news.acme.com' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add domain' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/deliverability/domains/d1'));
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ name: 'news.acme.com' });

    // the records, with the short host most DNS hosts want
    expect(await screen.findByText('_mailpilot')).toBeInTheDocument();
    expect(screen.getByText('mailpilot._domainkey')).toBeInTheDocument();
    expect(screen.getByText('@')).toBeInTheDocument();
    expect(screen.getByText('v=DKIM1; k=rsa; p=MIIB')).toBeInTheDocument();
    expect(screen.getByLabelText('Ownership: found')).toBeInTheDocument();
    expect(screen.getByLabelText('DKIM: missing or wrong')).toBeInTheDocument();
    expect(screen.getByLabelText('DMARC: not checked')).toBeInTheDocument();
    expect(
      screen.getByText('Add these DNS records at your DNS host, then press Check now.'),
    ).toBeInTheDocument();
    expect(screen.getByText('Cloudflare')).toBeInTheDocument();
  });

  it('checks a domain again and shows it verified', async () => {
    signIn(ALL);
    let current = PENDING;
    mockApi({
      [`GET ${DOMAINS}/d1`]: () => ok(current),
      [`POST ${DOMAINS}/d1/check`]: () => {
        current = VERIFIED;
        return ok(VERIFIED);
      },
    });
    renderRoutes(
      [{ path: '/deliverability/domains/:id', element: <DomainDetailPage /> }],
      '/deliverability/domains/d1',
    );
    fireEvent.click(await screen.findByRole('button', { name: /Check now/ }));
    expect(await screen.findByText('news.acme.com is verified.')).toBeInTheDocument();
    expect(screen.getByLabelText('DKIM: found')).toBeInTheDocument();
  });

  it('lists domains with their record checks; a domain with senders cannot be deleted', async () => {
    signIn(ALL);
    mockApi({ [`GET ${DOMAINS}`]: () => ok([{ ...VERIFIED, senders: 2 }]) });
    renderRoutes(
      [{ path: '/deliverability/domains', element: <DomainsPage /> }],
      '/deliverability/domains',
    );
    expect(await screen.findByRole('link', { name: 'news.acme.com' })).toBeInTheDocument();
    expect(screen.getByText('Verified')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Delete news.acme.com' })).toBeDisabled();
  });
});

describe('what to fix', () => {
  it('shows the verdict, the records to change and the provider steps', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${DOMAINS}/d1`]: () => ok(AT_RISK),
      [`PUT ${DOMAINS}/d1/dkim-selector`]: () => ok({ ...AT_RISK, dkimSelector: 'custom7' }),
    });
    renderRoutes(
      [{ path: '/deliverability/domains/:id', element: <DomainDetailPage /> }],
      '/deliverability/domains/d1',
    );

    expect(await screen.findByText(/Emails will go to spam/)).toBeInTheDocument();
    expect(screen.getByText('Microsoft 365')).toBeInTheDocument();
    expect(screen.getByText('SPF does not allow Microsoft 365')).toBeInTheDocument();
    expect(
      screen.getByText(
        'v=spf1 include:_spf.mail.hostinger.com include:spf.protection.outlook.com ~all',
      ),
    ).toBeInTheDocument();
    expect(screen.getByText(/Microsoft Defender portal/)).toBeInTheDocument();
    expect(screen.getAllByRole('img', { name: 'Needs a fix' })).toHaveLength(2);
    expect(screen.getByRole('img', { name: 'Could be better' })).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('DKIM selector'), { target: { value: 'custom7' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save and check' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({ selector: 'custom7' }),
    );
  });

  it('sends a domain through its own provider', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'deliverability.provider.view'] });
    const provider = (id: string, name: string, host: string, isDefault: boolean) => ({
      id,
      name,
      kind: 'SMTP',
      host,
      port: 587,
      security: 'STARTTLS',
      region: null,
      username: 'news@news.acme.com',
      hasPassword: true,
      perSecond: null,
      perHour: null,
      perDay: null,
      enabled: true,
      isDefault,
      lastTestAt: null,
      lastTestOk: null,
      lastTestMessage: null,
      version: 0,
    });
    const requests = mockApi({
      [`GET ${DOMAINS}/d1`]: () => ok(AT_RISK),
      'GET /api/v1/delivery/providers': () =>
        ok([
          provider('p1', 'Office', 'smtp.office365.com', true),
          provider('p2', 'Hostinger', 'smtp.hostinger.com', false),
        ]),
      [`PUT ${DOMAINS}/d1/provider`]: () => ok({ ...AT_RISK, providerId: 'p2' }),
    });
    renderRoutes(
      [{ path: '/deliverability/domains/:id', element: <DomainDetailPage /> }],
      '/deliverability/domains/d1',
    );

    const select = await screen.findByRole('combobox', { name: 'Email provider for this domain' });
    await waitFor(() => expect(screen.getByText('Default provider (Office)')).toBeInTheDocument());
    fireEvent.mouseDown(select);
    fireEvent.click(
      await waitFor(() => {
        const el = document.querySelector<HTMLElement>(
          '.ant-select-item-option[title="Hostinger (smtp.hostinger.com)"]',
        );
        if (!el) throw new Error('option not shown');
        return el;
      }),
    );
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({ providerId: 'p2' }),
    );
  });

  it('gives a domain its own tracking host and shows the CNAME to add', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${DOMAINS}/d1`]: () => ok(AT_RISK),
      [`PUT ${DOMAINS}/d1/tracking-host`]: (r) =>
        ok({
          ...AT_RISK,
          tracking: {
            host: (r.body as { host: string }).host,
            ok: false,
            target: 'track.mailpilot.example',
          },
        }),
    });
    renderRoutes(
      [{ path: '/deliverability/domains/:id', element: <DomainDetailPage /> }],
      '/deliverability/domains/d1',
    );
    const input = await screen.findByLabelText('Tracking host');
    expect(input).toHaveValue(`track.${AT_RISK.name}`);
    fireEvent.click(screen.getByRole('button', { name: 'Use this host' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
        host: `track.${AT_RISK.name}`,
      }),
    );
  });

  it('switches open tracking off for the company', async () => {
    signIn(ALL);
    let opens = true;
    const requests = mockApi({
      [`GET ${RULES}`]: () =>
        ok({
          requireVerifiedDomain: false,
          sendersAffected: 0,
          trackOpens: opens,
          trackClicks: true,
          version: 1,
        }),
      [`PUT ${RULES}`]: (r) => {
        opens = (r.body as { trackOpens: boolean }).trackOpens;
        return ok({
          requireVerifiedDomain: false,
          sendersAffected: 0,
          trackOpens: opens,
          trackClicks: true,
          version: 2,
        });
      },
      [`GET ${SENDERS}`]: () => ok([]),
      [`GET ${DOMAINS}`]: () => ok([]),
    });
    renderRoutes(
      [{ path: '/deliverability/accounts', element: <SendersTab /> }],
      '/deliverability/accounts?tab=senders',
    );
    const sw = await screen.findByRole('switch', { name: 'Track opens' });
    await waitFor(() => expect(sw).toBeChecked());
    fireEvent.click(sw);
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({ trackOpens: false }),
    );
    await waitFor(() =>
      expect(screen.getByRole('switch', { name: 'Track opens' })).not.toBeChecked(),
    );
  });

  it('shows the verdict on the domain list', async () => {
    signIn(ALL);
    mockApi({ [`GET ${DOMAINS}`]: () => ok([AT_RISK]) });
    renderRoutes(
      [{ path: '/deliverability/domains', element: <DomainsPage /> }],
      '/deliverability/domains',
    );
    expect(await screen.findByText('Will go to spam')).toBeInTheDocument();
  });

  it('warns about a sender that does not fit the provider', async () => {
    signIn(ALL);
    mockApi({
      ...required(false),
      [`GET ${SENDERS}`]: () =>
        ok([{ ...NEWS, warning: 'Microsoft 365 signs in as team@other.example.' }]),
      [`GET ${DOMAINS}`]: () => ok([VERIFIED]),
    });
    renderRoutes(
      [{ path: '/deliverability/accounts', element: <SendersTab /> }],
      '/deliverability/accounts?tab=senders',
    );
    expect(
      await screen.findByLabelText(
        'Delivery warning: Microsoft 365 signs in as team@other.example.',
      ),
    ).toBeInTheDocument();
  });
});

describe('senders', () => {
  it('adds a sender on a verified domain', async () => {
    signIn(ALL);
    let senders: Sender[] = [];
    const requests = mockApi({
      ...required(true),
      [`GET ${SENDERS}`]: () => ok(senders),
      [`GET ${DOMAINS}`]: () => ok([VERIFIED]),
      [`POST ${SENDERS}`]: () => {
        senders = [NEWS];
        return { status: 201, body: { data: NEWS } };
      },
    });
    renderRoutes(
      [{ path: '/deliverability/accounts', element: <SendersTab /> }],
      '/deliverability/accounts?tab=senders',
    );
    expect(await screen.findByText('No senders yet.')).toBeInTheDocument();
    fireEvent.click(screen.getAllByRole('button', { name: /Add sender/ })[0]!);
    const dialog = await dialogTitled('Add a sender');
    expect(
      await within(dialog).findByText('On a verified domain: news.acme.com'),
    ).toBeInTheDocument();
    fireEvent.change(within(dialog).getByLabelText('From address'), {
      target: { value: 'news@news.acme.com' },
    });
    fireEvent.change(within(dialog).getByLabelText('From name'), {
      target: { value: 'Acme News' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add sender' }));
    expect(await screen.findByText('Default')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      email: 'news@news.acme.com',
      name: 'Acme News',
      replyTo: null,
    });
  });

  it('marks senders whose domain is not verified as unable to send', async () => {
    signIn(ALL);
    mockApi({
      ...required(true),
      [`GET ${SENDERS}`]: () => ok([{ ...NEWS, canSend: false, domainStatus: 'NEEDS_ATTENTION' }]),
      [`GET ${DOMAINS}`]: () => ok([]),
    });
    renderRoutes(
      [{ path: '/deliverability/accounts', element: <SendersTab /> }],
      '/deliverability/accounts?tab=senders',
    );
    expect(await screen.findByText("Can't send")).toBeInTheDocument();
  });

  it('lets any address be a sender while domain verification is optional, and makes it required', async () => {
    signIn(ALL);
    let on = false;
    let senders: Sender[] = [];
    const requests = mockApi({
      [`GET ${RULES}`]: () =>
        ok({ requireVerifiedDomain: on, sendersAffected: senders.length, version: 1 }),
      [`PUT ${RULES}`]: (r) => {
        on = (r.body as { requireVerifiedDomain: boolean }).requireVerifiedDomain;
        return ok({ requireVerifiedDomain: on, sendersAffected: senders.length, version: 2 });
      },
      [`GET ${SENDERS}`]: () => ok(senders),
      [`GET ${DOMAINS}`]: () => ok([]),
      [`POST ${SENDERS}`]: () => {
        senders = [
          {
            ...NEWS,
            email: 'info@shop.example',
            domainId: null,
            domainName: 'shop.example',
            domainStatus: 'NOT_ADDED',
          },
        ];
        return { status: 201, body: { data: senders[0] } };
      },
    });
    renderRoutes(
      [{ path: '/deliverability/accounts', element: <SendersTab /> }],
      '/deliverability/accounts?tab=senders',
    );
    expect(await screen.findByText('Optional')).toBeInTheDocument();

    // no verified domain needed
    fireEvent.click(screen.getAllByRole('button', { name: /Add sender/ })[0]!);
    const dialog = await dialogTitled('Add a sender');
    expect(within(dialog).queryByText('No verified domain yet.')).not.toBeInTheDocument();
    expect(within(dialog).getByText(/Verifying its domain is recommended/)).toBeInTheDocument();
    fireEvent.change(within(dialog).getByLabelText('From address'), {
      target: { value: 'info@shop.example' },
    });
    fireEvent.change(within(dialog).getByLabelText('From name'), { target: { value: 'Shop' } });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add sender' }));
    expect(await screen.findByText('Not verified')).toBeInTheDocument();
    expect(screen.queryByText("Can't send")).not.toBeInTheDocument();

    // made required: it asks first, because one sender would stop
    fireEvent.click(screen.getByRole('switch', { name: 'Require a verified domain' }));
    const confirm = await dialogTitled('Require verified domains?');
    expect(within(confirm).getByText(/1 sender is not on a verified domain/)).toBeInTheDocument();
    fireEvent.click(within(confirm).getByRole('button', { name: 'Require' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
        requireVerifiedDomain: true,
      }),
    );
    expect(await screen.findByText('Required')).toBeInTheDocument();
  });

  it('sends a test email from the default sender', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${SENDERS}`]: () => ok([NEWS]),
      ['POST /api/v1/delivery/test-emails']: () =>
        ok({ id: 'e1', providerName: 'Office', to: ['admin@mailpilot.local'] }),
    });
    const onClose = vi.fn();
    renderRoutes(
      [
        {
          path: '/',
          element: <SendTestDialog subject="Hello" html={() => '<p>Hi</p>'} onClose={onClose} />,
        },
      ],
      '/',
    );
    const dialog = await dialogTitled('Send a test email');
    await waitFor(() =>
      expect(
        within(dialog).getByText('Acme News <news@news.acme.com> · default'),
      ).toBeInTheDocument(),
    );
    expect(within(dialog).queryByLabelText('From address')).not.toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: /Send/ }));
    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(requests.find((r) => r.method === 'POST')?.body).toMatchObject({
      providerId: null,
      senderId: 's1',
      to: ['admin@mailpilot.local'],
      subject: 'Hello',
    });
  });
});
