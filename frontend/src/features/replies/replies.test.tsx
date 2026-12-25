import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { framedHtml, type ReplyDetail, type ReplyRow } from './replyApi';
import { ContactEmails } from './ContactEmails';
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
  answers: [],
  to: ['news@shop.example', 'kim@example.org'],
  cc: ['pat@example.net'],
  replyAll: { to: ['ann@example.org', 'kim@example.org'], cc: ['pat@example.net'] },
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

function api(rows: ReplyRow[] = [ANN], extra: Parameters<typeof mockApi>[0] = {}) {
  let answered: ReplyDetail | null = null;
  return mockApi({
    ...extra,
    [`GET ${BASE}`]: () => ok(rows, { totalElements: rows.length }),
    [`GET ${BASE}/summary`]: () => ok({ unread: rows.filter((r) => !r.read).length }),
    [`GET ${BASE}/filters`]: () =>
      ok({
        mailboxes: rows.length
          ? [
              {
                id: 'm1',
                name: 'Shop inbox',
                address: 'news@shop.example',
                replies: 1,
                unread: rows.filter((r) => !r.read).length,
              },
              { id: 'm2', name: 'Sales', address: 'sales@shop.example', replies: 0, unread: 0 },
            ]
          : [],
        automatic: rows.length ? 2 : 0,
        campaigns: rows.length ? [{ id: 'c1', name: 'Winter sale', replies: 1 }] : [],
      }),
    [`GET ${BASE}/r1`]: () => ok(answered ?? DETAIL),
    [`PUT ${BASE}/r1/read`]: () => ok({ ...ANN, read: true }),
    [`DELETE ${BASE}/r1/read`]: () => ok({ ...ANN, read: false }),
    [`POST ${BASE}/r1/answer`]: () => {
      answered = {
        ...DETAIL,
        reply: { ...ANN, read: true },
        answers: [
          {
            id: 'a1',
            fromEmail: 'news@shop.example',
            toEmail: 'ann@example.org',
            cc: 'bob@example.net',
            bcc: null,
            subject: 'Re: Winter sale',
            text: 'Here it is!',
            html: '<b>Here it is!</b>',
            status: 'SENT',
            error: null,
            sentByName: 'Ana Owner',
            sentAt: '2026-12-19T10:00:00Z',
          },
        ],
      };
      return ok(answered);
    },
    'GET /api/v1/content/templates': () =>
      ok([{ id: 't1', name: 'Price list', editor: 'CODE', version: 1, htmlBytes: 20 }], {
        totalElements: 1,
      }),
    'GET /api/v1/content/templates/t1/html': () => ok({ html: '<p>Dear {{first_name}}</p>' }),
    [`POST ${BASE}/r1/template`]: () => ok({ css: 'p{margin:0}', html: '<p>Dear Ann</p>' }),
    [`GET ${BASE}/r1/candidates`]: () =>
      ok([
        {
          messageId: 'm-now',
          campaignId: 'c1',
          campaignName: 'Winter sale',
          subject: 'Winter sale',
          sentAt: '2026-12-18T09:00:00Z',
          current: true,
        },
        {
          messageId: 'm-old',
          campaignId: 'c0',
          campaignName: 'Autumn news',
          subject: 'Autumn news',
          sentAt: '2026-10-01T09:00:00Z',
          current: false,
        },
      ]),
    [`PUT ${BASE}/r1/campaign`]: () =>
      ok({
        ...DETAIL,
        matchedBy: 'MANUAL',
        reply: { ...ANN, campaignId: 'c0', campaignName: 'Autumn news' },
      }),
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

  it('answers in the reply editor with To, Cc, Bcc, subject and formatted text', async () => {
    signIn({ ...CLAIMS, perms: [...CLAIMS.perms, 'campaign.reply.send'] });
    const requests = api();
    renderPage(<RepliesPage />, '/replies');

    fireEvent.click(await screen.findByRole('button', { name: /Reply from Ann Example/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reply' }));
    const composer = await screen.findByRole('region', { name: 'Reply' });
    const inComposer = within(composer);
    // To is the person who replied; the subject answers theirs; it goes from the mailbox's address
    expect(inComposer.getByText('ann@example.org')).toBeInTheDocument();
    expect(inComposer.getByRole('textbox', { name: 'Subject' })).toHaveValue('Re: Winter sale');
    expect(inComposer.getByText('From: news@shop.example')).toBeInTheDocument();
    expect(inComposer.getByRole('toolbar', { name: 'Formatting' })).toBeInTheDocument();
    expect(inComposer.getByRole('button', { name: 'Bold' })).toBeInTheDocument();

    fireEvent.click(inComposer.getByRole('button', { name: /Send/ }));
    expect(await inComposer.findByText('Write your answer first.')).toBeInTheDocument();

    fireEvent.click(inComposer.getByRole('button', { name: 'Add Cc' }));
    fireEvent.change(inComposer.getByRole('combobox', { name: 'Cc' }), {
      target: { value: 'bob@example.net,' },
    });
    fireEvent.click(inComposer.getByRole('button', { name: 'Add Bcc' }));
    const bcc = inComposer.getByRole('combobox', { name: 'Bcc' });
    fireEvent.change(bcc, { target: { value: 'boss@shop.example' } });
    fireEvent.blur(bcc);
    const message = inComposer.getByRole('textbox', { name: 'Message' });
    message.innerHTML = '<b>Here it is!</b>';
    fireEvent.input(message);

    // the draft is kept in memory only: contact data never goes into browser storage
    expect(JSON.stringify({ ...localStorage })).not.toContain('Here it is!');
    fireEvent.click(inComposer.getByRole('button', { name: /Send/ }));
    await waitFor(() => {
      const sent = requests.find(
        (r) => r.method === 'POST' && r.url.pathname === `${BASE}/r1/answer`,
      );
      expect(sent?.body).toEqual({
        to: ['ann@example.org'],
        cc: ['bob@example.net'],
        bcc: ['boss@shop.example'],
        subject: 'Re: Winter sale',
        html: '<b>Here it is!</b>',
      });
    });
    await waitFor(() =>
      expect(screen.queryByRole('region', { name: 'Reply' })).not.toBeInTheDocument(),
    );
    expect(localStorage.getItem('mailpilot:reply-draft:r1')).toBeNull();
    expect(screen.getByText('To: ann@example.org · Cc: bob@example.net')).toBeInTheDocument();
    // no mail-app link when answering in MailPilot
    expect(screen.queryByRole('link', { name: /Reply/ })).not.toBeInTheDocument();
  });

  it('replies to all, with a template filled in for the contact', async () => {
    signIn({
      ...CLAIMS,
      perms: [...CLAIMS.perms, 'campaign.reply.send', 'design.template.view'],
    });
    const requests = api();
    renderPage(<RepliesPage />, '/replies');
    fireEvent.click(await screen.findByRole('button', { name: /Reply from Ann Example/ }));

    // what was written stays when switching to Reply all; the addresses follow
    fireEvent.click(await screen.findByRole('button', { name: 'Reply' }));
    const message = await screen.findByRole('textbox', { name: 'Message' });
    message.innerHTML = 'See below';
    fireEvent.input(message);
    fireEvent.click(screen.getByRole('button', { name: 'Reply all' }));
    const composer = within(await screen.findByRole('region', { name: 'Reply' }));
    expect(await composer.findByText('kim@example.org')).toBeInTheDocument();
    expect(composer.getByText('pat@example.net')).toBeInTheDocument();
    expect(composer.getByRole('textbox', { name: 'Message' })).toHaveTextContent('See below');

    fireEvent.click(composer.getByRole('button', { name: 'Use template' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Use Price list' }));
    const frame = await composer.findByTitle('Template Price list');
    expect(frame.getAttribute('sandbox')).toBe('allow-same-origin');
    expect(frame.getAttribute('srcdoc')).toContain('Dear Ann');
    expect(requests.find((r) => r.url.pathname === `${BASE}/r1/template`)?.body).toEqual({
      html: '<p>Dear {{first_name}}</p>',
    });

    fireEvent.click(composer.getByRole('button', { name: /Send/ }));
    await waitFor(() => {
      const sent = requests.find((r) => r.url.pathname === `${BASE}/r1/answer`);
      expect(sent?.body).toMatchObject({
        to: ['ann@example.org', 'kim@example.org'],
        cc: ['pat@example.net'],
        html: 'See below',
        design: { css: 'p{margin:0}' },
      });
      expect(JSON.stringify(sent?.body)).toContain('Dear Ann');
    });
  });

  it('refuses to send to an invalid address or to nobody', async () => {
    signIn({ ...CLAIMS, perms: [...CLAIMS.perms, 'campaign.reply.send'] });
    const requests = api();
    renderPage(<RepliesPage />, '/replies');

    fireEvent.click(await screen.findByRole('button', { name: /Reply from Ann Example/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reply' }));
    const composer = within(await screen.findByRole('region', { name: 'Reply' }));
    const to = composer.getByRole('combobox', { name: 'To' });
    fireEvent.change(to, { target: { value: 'nope' } });
    fireEvent.blur(to);
    const message = composer.getByRole('textbox', { name: 'Message' });
    message.innerHTML = 'Hello';
    fireEvent.input(message);
    fireEvent.click(composer.getByRole('button', { name: /Send/ }));
    expect(await composer.findByText('Not a valid address: nope')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'POST')).toBe(false);

    // discarding asks first when something was written, then forgets the draft
    fireEvent.click(composer.getByRole('button', { name: /Discard/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Discard' }));
    await waitFor(() =>
      expect(screen.queryByRole('region', { name: 'Reply' })).not.toBeInTheDocument(),
    );
    expect(localStorage.getItem('mailpilot:reply-draft:r1')).toBeNull();
  });

  it('moves a reply to the campaign it really answers', async () => {
    signIn(CLAIMS);
    const requests = api();
    renderPage(<RepliesPage />, '/replies');

    fireEvent.click(await screen.findByRole('button', { name: /Reply from Ann Example/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Wrong campaign?' }));
    fireEvent.click(await screen.findByRole('radio', { name: /Autumn news/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => {
      const moved = requests.find(
        (r) => r.method === 'PUT' && r.url.pathname === `${BASE}/r1/campaign`,
      );
      expect(moved?.body).toEqual({ messageId: 'm-old' });
    });
  });

  it('shows the text of a large reply and says its attachments stayed in the mailbox', async () => {
    signIn(CLAIMS);
    const big = { ...DETAIL, tooLarge: true, html: null };
    mockApi({
      [`GET ${BASE}`]: () => ok([ANN], { totalElements: 1 }),
      [`GET ${BASE}/summary`]: () => ok({ unread: 1 }),
      [`GET ${BASE}/filters`]: () => ok({ mailboxes: [], campaigns: [], automatic: 0 }),
      [`GET ${BASE}/r1`]: () => ok(big),
      [`PUT ${BASE}/r1/read`]: () => ok({ ...ANN, read: true }),
    });
    renderPage(<RepliesPage />, '/replies');

    fireEvent.click(await screen.findByRole('button', { name: /Reply from Ann Example/ }));
    expect(await screen.findByText('A large reply (over 2 MB)')).toBeInTheDocument();
    expect(
      screen.getByText(/its attachments stay in the news@shop.example mailbox/),
    ).toBeInTheDocument();
    expect(screen.getAllByText('Yes please, send me the price list.').length).toBeGreaterThan(1);
  });

  it('shows the sender mailboxes as folders, with Focused and Other tabs and a filter', async () => {
    signIn(CLAIMS);
    const requests = api();
    renderPage(<RepliesPage />, '/replies?campaignId=c1', '/replies');

    await screen.findByRole('button', { name: /Reply from Ann Example/ });
    const lists = () => requests.filter((r) => r.url.pathname === BASE);
    expect(lists()[0]?.url.searchParams.get('campaignId')).toBe('c1');
    // Focused: people's replies only
    expect(lists()[0]?.url.searchParams.get('auto')).toBe('false');
    expect(screen.queryByRole('switch', { name: /automatic/ })).not.toBeInTheDocument();

    // each sender mailbox with its address and unread count
    const folders = within(screen.getByRole('navigation', { name: 'Mailboxes' }));
    expect(folders.getByRole('button', { name: 'All mailboxes, 1 unread' })).toHaveAttribute(
      'aria-current',
      'true',
    );
    expect(folders.getByText('news@shop.example')).toBeInTheDocument();
    fireEvent.click(folders.getByRole('button', { name: /Sales \(sales@shop\.example\)/ }));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.get('mailboxId')).toBe('m2'));
    fireEvent.click(folders.getByRole('button', { name: /All mailboxes/ }));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.has('mailboxId')).toBe(false));

    fireEvent.click(screen.getByRole('button', { name: 'Filter' }));
    fireEvent.click(await screen.findByText('Unread (1)'));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.get('unread')).toBe('true'));

    // Other: automatic replies (out of office) only
    fireEvent.click(screen.getByRole('tab', { name: 'Other (2)' }));
    await waitFor(() => expect(lists().at(-1)?.url.searchParams.get('autoOnly')).toBe('true'));
    expect(screen.getByRole('tab', { name: 'Other (2)' })).toHaveAttribute('aria-selected', 'true');
  });

  it('shows what was sent in the Sent folder, each email as the contact got it with its replies', async () => {
    signIn(CLAIMS);
    const sentRow = {
      kind: 'CAMPAIGN',
      id: 'm1',
      replyId: null,
      campaignId: 'c1',
      campaignName: 'Winter sale',
      contactId: 'k1',
      fromEmail: 'news@shop.example',
      toEmail: 'ann@example.org',
      subject: 'Hi Ann',
      status: 'SENT',
      sentAt: '2026-12-01T09:00:00Z',
      openedAt: '2026-12-01T10:00:00Z',
      clickedAt: null,
      replies: 1,
    };
    const answerRow = {
      ...sentRow,
      kind: 'ANSWER',
      id: 'a1',
      replyId: 'r1',
      subject: 'Re: Winter sale',
      openedAt: null,
      replies: 0,
    };
    const copy = {
      ...sentRow,
      fromName: 'Shop',
      html: '<p>Hi Ann</p><a href="#">Unsubscribe</a>',
      replies: [ANN],
    };
    api([ANN], {
      [`GET ${BASE}/sent`]: () => ok([answerRow, sentRow], { totalElements: 2 }),
      [`GET ${BASE}/sent/m1`]: () => ok(copy),
      [`GET ${BASE}/r1/original`]: () => ok(copy),
    });
    renderPage(<RepliesPage />, '/replies');

    const folders = within(await screen.findByRole('navigation', { name: 'Mailboxes' }));
    expect(folders.getByRole('button', { name: 'Inbox, 1 unread' })).toHaveAttribute(
      'aria-current',
      'true',
    );
    fireEvent.click(folders.getByRole('button', { name: 'Sent' }));
    fireEvent.click(await screen.findByLabelText('Email to ann@example.org: Hi Ann'));
    expect(await screen.findByTitle('Email to ann@example.org')).toHaveAttribute(
      'srcdoc',
      expect.stringContaining('<p>Hi Ann</p>'),
    );
    expect(screen.getByText('Replies (1)')).toBeInTheDocument();
    // opened: in the list and in the email
    expect(screen.getAllByText('Opened')).toHaveLength(2);

    // a reply in the conversation opens in the Inbox, with the email it answers folded above
    fireEvent.click(screen.getByLabelText('Open the reply from ann@example.org'));
    expect(await screen.findByText('Mark unread')).toBeInTheDocument();
    expect(folders.getByRole('button', { name: 'Inbox, 1 unread' })).toHaveAttribute(
      'aria-current',
      'true',
    );
    fireEvent.click(screen.getByText('The email they replied to'));
    expect(await screen.findByText(/“Hi Ann” to ann@example.org/)).toBeInTheDocument();

    // an answer in Sent opens the reply it answers
    fireEvent.click(folders.getByRole('button', { name: 'Sent' }));
    fireEvent.click(await screen.findByLabelText('Answer to ann@example.org: Re: Winter sale'));
    expect(await screen.findByText('Mark unread')).toBeInTheDocument();
  }, 60_000);

  it('says where replies come from when there are none', async () => {
    signIn(CLAIMS);
    api([]);
    renderPage(<RepliesPage />, '/replies');

    expect(await screen.findByText('No replies yet.')).toBeInTheDocument();
    expect(screen.getByText('Replies are read from the senders’ mailboxes.')).toBeInTheDocument();
    expect(
      screen.getByRole('link', { name: 'Sending accounts → Bounces and complaints' }),
    ).toBeInTheDocument();
  });
});

describe("a contact's emails", () => {
  it('lists what was sent to the contact and opens an email in the Sent folder', async () => {
    signIn(CLAIMS);
    const requests = mockApi({
      [`GET ${BASE}/sent`]: () =>
        ok(
          [
            {
              kind: 'CAMPAIGN',
              id: 'm1',
              replyId: null,
              campaignId: 'c1',
              campaignName: 'Winter sale',
              contactId: 'k1',
              fromEmail: 'news@shop.example',
              toEmail: 'ann@example.org',
              subject: 'Hi Ann',
              status: 'SENT',
              sentAt: '2026-12-01T09:00:00Z',
              openedAt: null,
              clickedAt: null,
              replies: 2,
            },
          ],
          { totalElements: 1 },
        ),
    });
    const { router } = renderRoutes(
      [
        { path: '/contacts/k1', element: <ContactEmails contactId="k1" /> },
        { path: '/replies', element: <p>Replies page</p> },
      ],
      '/contacts/k1',
    );
    expect(await screen.findByText('2 replies')).toBeInTheDocument();
    expect(requests[0]?.url.searchParams.get('contactId')).toBe('k1');
    fireEvent.click(screen.getByText('Hi Ann'));
    await waitFor(() => expect(router.state.location.search).toBe('?folder=sent&open=m1'));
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
