import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { SendingAccountsPage } from './SendingAccountsPage';

const ACCOUNTS = '/api/v1/delivery/sending-accounts';
const PROVIDERS = '/api/v1/delivery/providers';
const claims = (...perms: string[]) => ({ ...ADMIN_CLAIMS, name: 'Ada Admin', perms });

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

async function accountDialog(): Promise<HTMLElement> {
  return waitFor(() => {
    const d = screen
      .getAllByRole('dialog')
      .find((el) => within(el).queryAllByText('Add sending account').length);
    if (!d) throw new Error('No sending account dialog');
    return d;
  });
}

describe('sending accounts page', () => {
  it('shows the tabs a person may see and keeps the tab in the address', async () => {
    signIn(claims('deliverability.provider.view', 'deliverability.sender.view'));
    mockApi({
      [`GET ${PROVIDERS}`]: () => ok([]),
      ['GET /api/v1/delivery/senders']: () => ok([]),
      ['GET /api/v1/delivery/sending-rules']: () =>
        ok({ requireVerifiedDomain: false, sendersAffected: 0, version: 1 }),
    });
    renderPage(
      <SendingAccountsPage />,
      '/deliverability/accounts?tab=senders',
      '/deliverability/accounts',
    );
    expect(await screen.findByRole('tab', { name: 'Senders', selected: true })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: 'Accounts' })).toBeInTheDocument();
    expect(screen.queryByRole('tab', { name: 'Bounces and complaints' })).not.toBeInTheDocument();
    expect(await screen.findByText('No senders yet.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('tab', { name: 'Accounts' }));
    expect(await screen.findByText('No email providers yet.')).toBeInTheDocument();
  });
});

describe('add sending account', () => {
  it('fills the servers from the host, tests the connection, and saves everything at once', async () => {
    signIn(
      claims(
        'deliverability.provider.view',
        'deliverability.provider.create',
        'deliverability.sender.create',
      ),
    );
    const requests = mockApi({
      [`GET ${PROVIDERS}`]: () => ok([]),
      [`POST ${ACCOUNTS}/test`]: () =>
        ok([
          { part: 'SENDING', status: 'OK', detail: 'Signed in to smtp.gmail.com:465' },
          { part: 'DOMAIN', status: 'WARN', detail: 'shop.example is not added yet' },
          { part: 'MAILBOX', status: 'FAIL', detail: 'The server refused the password' },
        ]),
      [`POST ${ACCOUNTS}`]: () => ({
        status: 201,
        body: {
          data: {
            provider: { id: 'p1', name: 'news@shop.example' },
            sender: { id: 's1', email: 'news@shop.example' },
            mailbox: { id: 'm1', name: 'Shop News inbox' },
            domainStatus: null,
          },
        },
      }),
    });
    renderPage(<SendingAccountsPage />, '/deliverability/accounts');

    fireEvent.click(await screen.findByRole('button', { name: /Add sending account/ }));
    const dialog = await accountDialog();
    fireEvent.click(within(dialog).getByRole('radio', { name: 'Google Workspace' }));
    expect(within(dialog).getByLabelText('SMTP server')).toHaveValue('smtp.gmail.com');
    expect(within(dialog).getByLabelText('IMAP server')).toHaveValue('imap.gmail.com');
    type(within(dialog).getByLabelText('Email address'), 'news@shop.example');
    type(within(dialog).getByLabelText(/^Display name/), 'Shop News');
    type(within(dialog).getByLabelText('App password'), 'abcd efgh ijkl mnop');
    expect(await within(dialog).findByText('Shop News inbox')).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Test connection' }));
    expect(await within(dialog).findByText('Signed in to smtp.gmail.com:465')).toBeInTheDocument();
    expect(within(dialog).getByText('The server refused the password')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST' && r.url.pathname === ACCOUNTS)).toBe(false);

    fireEvent.click(within(dialog).getByRole('button', { name: 'Save account' }));
    await waitFor(() =>
      expect(
        requests.find((r) => r.method === 'POST' && r.url.pathname === ACCOUNTS)?.body,
      ).toEqual(
        expect.objectContaining({
          email: 'news@shop.example',
          name: 'Shop News',
          kind: 'SMTP',
          smtpHost: 'smtp.gmail.com',
          smtpPort: 465,
          smtpSecurity: 'SSL',
          smtpUsername: 'news@shop.example',
          smtpPassword: 'abcd efgh ijkl mnop',
          readInbox: true,
          imapHost: 'imap.gmail.com',
          imapPort: 993,
          imapUsername: 'news@shop.example',
          imapPassword: 'abcd efgh ijkl mnop',
          imapAuth: 'PASSWORD',
          folder: 'INBOX',
          makeDefault: false,
        }),
      ),
    );
    expect(await screen.findByText('news@shop.example is set up.')).toBeInTheDocument();
  });

  it('asks Microsoft 365 for the app sign-in, and is hidden without the sender permission', async () => {
    signIn(
      claims(
        'deliverability.provider.view',
        'deliverability.provider.create',
        'deliverability.sender.create',
      ),
    );
    mockApi({ [`GET ${PROVIDERS}`]: () => ok([]) });
    renderPage(<SendingAccountsPage />, '/deliverability/accounts');
    fireEvent.click(await screen.findByRole('button', { name: /Add sending account/ }));
    const dialog = await accountDialog();
    expect(within(dialog).getByLabelText('SMTP server')).toHaveValue('smtp.office365.com');
    expect(within(dialog).getByLabelText('Directory (tenant) ID')).toBeInTheDocument();
    expect(within(dialog).getByLabelText('Client secret')).toBeInTheDocument();
    // through Microsoft Graph there is no mail server to enter; over IMAP there is
    expect(within(dialog).queryByLabelText('IMAP server')).not.toBeInTheDocument();
    fireEvent.click(within(dialog).getByText('IMAP'));
    expect(await within(dialog).findByLabelText('IMAP server')).toHaveValue(
      'outlook.office365.com',
    );
    fireEvent.click(within(dialog).getByRole('switch'));
    await waitFor(() =>
      expect(within(dialog).queryByLabelText('Directory (tenant) ID')).not.toBeInTheDocument(),
    );
    cleanup();

    signIn(claims('deliverability.provider.view', 'deliverability.provider.create'));
    mockApi({ [`GET ${PROVIDERS}`]: () => ok([]) });
    renderPage(<SendingAccountsPage />, '/deliverability/accounts');
    expect(await screen.findByText('No email providers yet.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Add sending account/ })).not.toBeInTheDocument();
  });
});
