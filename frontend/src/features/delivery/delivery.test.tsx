import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { EmailProvidersPage } from './EmailProvidersPage';
import type { EmailProvider } from './providerApi';

const BASE = '/api/v1/delivery/providers';
const ALL = {
  ...ADMIN_CLAIMS,
  name: 'Ada Admin',
  perms: [
    'deliverability.provider.view',
    'deliverability.provider.create',
    'deliverability.provider.update',
    'deliverability.provider.delete',
    'design.template.test',
  ],
};
const OFFICE: EmailProvider = {
  id: 'p1',
  name: 'Office SMTP',
  kind: 'SMTP',
  host: 'smtp.example.com',
  port: 587,
  security: 'STARTTLS',
  region: null,
  username: 'mailer',
  hasPassword: true,
  perSecond: 5,
  perHour: null,
  perDay: null,
  enabled: true,
  isDefault: true,
  lastTestAt: '2026-12-15T10:00:00Z',
  lastTestOk: false,
  lastTestMessage: 'The server refused the user name or password.',
  version: 2,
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

function type(el: HTMLElement, value: string) {
  fireEvent.change(el, { target: { value } });
}

describe('email providers page', () => {
  it('adds an SMTP provider and tests it straight away', async () => {
    signIn(ALL);
    let providers: EmailProvider[] = [];
    const requests = mockApi({
      [`GET ${BASE}`]: () => ok(providers),
      [`POST ${BASE}`]: (r) => {
        const body = r.body as Partial<EmailProvider>;
        const p = { ...OFFICE, ...body, id: 'p2', lastTestOk: null, lastTestAt: null };
        providers = [p as EmailProvider];
        return { status: 201, body: { data: p } };
      },
      [`POST ${BASE}/p2/test`]: () => {
        providers = providers.map((p) => ({
          ...p,
          lastTestOk: true,
          lastTestAt: '2026-12-15T11:00:00Z',
          lastTestMessage: 'Connected and signed in',
        }));
        return ok({
          ok: true,
          message: 'Connected and signed in',
          testedAt: '2026-12-15T11:00:00Z',
        });
      },
    });
    renderPage(<EmailProvidersPage />, '/deliverability/providers');

    expect(await screen.findByText('No email providers yet.')).toBeInTheDocument();
    fireEvent.click(screen.getAllByRole('button', { name: /Add provider/ })[0]!);
    const dialog = await dialogTitled('Add an email provider');
    type(within(dialog).getByLabelText('Name'), 'Mail catcher');
    type(within(dialog).getByLabelText('Server'), 'localhost');
    type(within(dialog).getByLabelText('Port'), '1025');
    type(within(dialog).getByLabelText('User name'), 'mailer');
    type(within(dialog).getByLabelText('Password'), 'secret');
    type(within(dialog).getByLabelText('Per second'), '10');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add and test' }));

    expect(await screen.findByText('Connected')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'POST' && r.url.pathname === BASE)?.body).toEqual({
      name: 'Mail catcher',
      kind: 'SMTP',
      host: 'localhost',
      port: 1025,
      security: 'STARTTLS',
      region: null,
      username: 'mailer',
      password: 'secret',
      clearPassword: false,
      perSecond: 10,
      perHour: null,
      perDay: null,
    });
    expect(requests.some((r) => r.url.pathname === `${BASE}/p2/test`)).toBe(true);
  });

  it('shows a failed test, keeps the saved password when editing, and sends a test email', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}`]: () => ok([OFFICE]),
      [`PUT ${BASE}/p1`]: () => ok(OFFICE),
      [`POST ${BASE}/p1/test`]: () =>
        ok({ ok: false, message: 'Bad password', testedAt: '2026-12-15T11:00:00Z' }),
      ['GET /api/v1/delivery/senders']: () => ok([]),
      [`POST /api/v1/delivery/test-emails`]: (r) =>
        ok({ id: 't1', providerName: 'Office SMTP', to: (r.body as { to: string[] }).to }),
    });
    renderPage(<EmailProvidersPage />, '/deliverability/providers');

    expect(await screen.findByText('Failed')).toBeInTheDocument();
    expect(screen.getByText('The server refused the user name or password.')).toBeInTheDocument();
    expect(screen.getByText('Default')).toBeInTheDocument();
    expect(screen.getByText('5 a second')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'More for Office SMTP' }));
    const items = await screen.findAllByRole('menuitem');
    // the default can be neither made default nor turned off
    expect(items.map((i) => i.textContent)).toEqual(['Edit', 'Send a test email', 'Delete']);
    fireEvent.click(screen.getByRole('menuitem', { name: /Edit/ }));
    const dialog = await dialogTitled('Edit Office SMTP');
    expect(within(dialog).getByText('Saved. Leave empty to keep it.')).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save and test' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toMatchObject({
        version: 2,
        provider: { name: 'Office SMTP', host: 'smtp.example.com' },
      }),
    );
    // an empty password box keeps the saved one: no password is sent
    expect(
      (requests.find((r) => r.method === 'PUT')?.body as { provider: object }).provider,
    ).not.toHaveProperty('password');
    await waitFor(() =>
      expect(requests.some((r) => r.url.pathname === `${BASE}/p1/test`)).toBe(true),
    );

    fireEvent.click(screen.getByRole('button', { name: 'More for Office SMTP' }));
    fireEvent.click(await screen.findByRole('menuitem', { name: /Send a test email/ }));
    const send = await dialogTitled('Send a test email');
    expect(within(send).getByLabelText('From address')).toHaveValue('admin@mailpilot.local');
    fireEvent.click(within(send).getByRole('button', { name: /Send/ }));
    await waitFor(() =>
      expect(
        requests.find((r) => r.url.pathname === '/api/v1/delivery/test-emails')?.body,
      ).toMatchObject({
        providerId: null,
        fromEmail: 'admin@mailpilot.local',
        fromName: 'Ada Admin',
        to: ['admin@mailpilot.local'],
        subject: 'MailPilot test through Office SMTP',
      }),
    );
    expect(JSON.parse(localStorage.getItem('mailpilot.testEmail.from') ?? '{}')).toEqual({
      fromEmail: 'admin@mailpilot.local',
      fromName: 'Ada Admin',
    });
  });

  it('lets viewers look but not change anything', async () => {
    signIn({ ...ALL, perms: ['deliverability.provider.view'] });
    mockApi({ [`GET ${BASE}`]: () => ok([{ ...OFFICE, isDefault: false }]) });
    renderPage(<EmailProvidersPage />, '/deliverability/providers');
    expect(await screen.findByText('Office SMTP')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Add provider/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Test/ })).not.toBeInTheDocument();
  });
});
