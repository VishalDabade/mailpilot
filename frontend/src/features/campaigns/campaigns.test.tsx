import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { TemplateSummary } from '@/features/content/templateApi';
import { EMPTY_SELECTION } from '@/features/audience/recipientApi';
import { defaultCampaignName, type Campaign } from './campaignApi';
import { CampaignReplies } from './CampaignReplies';
import { ToForm } from './CampaignSections';

vi.mock('mjml-browser', () => ({
  default: (mjml: string) => ({ html: `<p>Compiled ${mjml.length}</p>`, errors: [] }),
}));

const { CampaignsPage } = await import('./CampaignsPage');
const { CampaignEditorPage } = await import('./CampaignEditorPage');

const BASE = '/api/v1/campaigns';
const TEMPLATES = '/api/v1/content/templates';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: [
    'campaign.campaign.view',
    'campaign.campaign.create',
    'campaign.campaign.update',
    'campaign.campaign.delete',
    'design.template.view',
    'design.template.create',
    'design.template.update',
    'design.template.delete',
  ],
};
const DRAFT: Campaign = {
  id: 'c1',
  name: 'Winter sale',
  description: null,
  type: 'REGULAR',
  status: 'DRAFT',
  archived: false,
  recipients: { ...EMPTY_SELECTION, lists: ['l1'] },
  recipientsEstimate: 120,
  recipientsSummary: '1 list',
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
  createdAt: '2026-12-16T09:00:00Z',
  updatedAt: '2026-12-16T10:00:00Z',
  checklist: { to: true, from: false, subject: false, sendTime: true, content: false },
  done: 2,
  version: 3,
  sending: null,
};
const EMAIL: TemplateSummary = {
  id: 'e1',
  name: 'Winter sale',
  editor: 'BUILDER',
  htmlBytes: 100,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  updatedByName: 'Mia Manager',
  createdAt: '2026-12-16T09:00:00Z',
  updatedAt: '2026-12-16T10:00:00Z',
  version: 0,
  categoryId: null,
  categoryName: null,
  shared: true,
  favorite: false,
  campaignId: 'c1',
};

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
  // these check the step-by-step layout; the compose layout has tests of its own
  localStorage.setItem('mailpilot.campaign.layout', 'steps');
  sessionStorage.clear();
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

describe('campaigns list', () => {
  it('lists campaigns, shows the draft to finish and creates a campaign', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}`]: () =>
        ok(
          [
            DRAFT,
            {
              ...DRAFT,
              id: 'c2',
              name: 'Autumn news',
              archived: true,
              done: 5,
              subject: 'Fresh news',
              recipientsSummary: null,
              recipientsEstimate: null,
            },
          ],
          { page: 0, size: 25, totalElements: 2, totalPages: 1 },
        ),
      [`POST ${BASE}`]: () => ({ status: 201, body: { data: { ...DRAFT, id: 'c9' } } }),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns', element: <CampaignsPage /> },
        { path: '/campaigns/:id', element: <p>Editor</p> },
      ],
      '/campaigns',
    );

    expect(await screen.findByRole('link', { name: 'Winter sale' })).toHaveAttribute(
      'href',
      '/campaigns/c1',
    );
    expect(screen.getByText('Finish your draft email')).toBeInTheDocument();
    expect(screen.getByText(/3 steps left for “Winter sale”/)).toBeInTheDocument();
    expect(screen.getByText('1 list')).toBeInTheDocument();
    expect(screen.getByText('120 recipients')).toBeInTheDocument();
    expect(screen.getByText('Subject: Fresh news')).toBeInTheDocument();
    expect(screen.getByText('Archived')).toBeInTheDocument();

    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by status' }));
    const option = await waitFor(() => {
      const el = [...document.querySelectorAll('.ant-select-item-option[title="Sent"]')].at(-1);
      if (!el) throw new Error('no option');
      return el as HTMLElement;
    });
    fireEvent.click(option);
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('filter') === 'status:eq:SENT')).toBe(
        true,
      ),
    );

    fireEvent.click(screen.getAllByRole('button', { name: /Create campaign/ })[0]!);
    await waitFor(() => expect(router.state.location.pathname).toBe('/campaigns/c9'));
    expect((requests.find((r) => r.method === 'POST')?.body as { name: string }).name).toMatch(
      /^Email campaign · \d{1,2} [A-Z][a-z]{2} \d{4}, \d{2}:\d{2}$/,
    );
  });

  it('opens the caller’s empty draft on Create campaign instead of making another', async () => {
    signIn(ALL);
    const empty: Campaign = {
      ...DRAFT,
      id: 'c5',
      name: 'Email campaign · Dec 20, 2026, 9:00 AM',
      description: null,
      recipients: EMPTY_SELECTION,
      recipientsSummary: null,
      recipientsEstimate: null,
      senderId: null,
      subject: null,
      contentId: null,
      done: 0,
      ownerId: ADMIN_CLAIMS.sub,
    };
    const requests = mockApi({
      [`GET ${BASE}`]: () => ok([empty], { page: 0, size: 25, totalElements: 1, totalPages: 1 }),
      [`POST ${BASE}`]: () => ({ status: 201, body: { data: { ...DRAFT, id: 'c9' } } }),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns', element: <CampaignsPage /> },
        { path: '/campaigns/:id', element: <p>Editor</p> },
      ],
      '/campaigns',
    );
    fireEvent.click((await screen.findAllByRole('button', { name: /Create campaign/ }))[0]!);
    await waitFor(() => expect(router.state.location.pathname).toBe('/campaigns/c5'));
    expect(requests.some((r) => r.method === 'POST')).toBe(false);
  });

  it('offers a sent campaign’s report and replies from the list', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'analytics.report.view', 'campaign.reply.view'] });
    mockApi({
      [`GET ${BASE}`]: () =>
        ok([{ ...DRAFT, status: 'SENT' }], { page: 0, size: 25, totalElements: 1, totalPages: 1 }),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns', element: <CampaignsPage /> },
        { path: '/campaigns/:id', element: <p>Editor</p> },
        { path: '/reports/campaigns/:id', element: <p>Report</p> },
      ],
      '/campaigns',
    );
    fireEvent.click(await screen.findByRole('button', { name: 'More for Winter sale' }));
    expect(await screen.findByText('Replies')).toBeInTheDocument();
    fireEvent.click(screen.getByText('Report'));
    await waitFor(() => expect(router.state.location.pathname).toBe('/reports/campaigns/c1'));
  });

  it('lists a sent campaign’s replies on its page, each opening on the Replies page', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'campaign.reply.view'] });
    const requests = mockApi({
      ['GET /api/v1/delivery/replies']: () =>
        ok(
          [
            {
              id: 'r1',
              fromEmail: 'ann@example.org',
              fromName: 'Ann Example',
              subject: 'Re: Winter sale',
              snippet: 'Yes please',
              campaignId: 'c1',
              campaignName: 'Winter sale',
              contactId: 'k1',
              mailboxId: 'm1',
              mailboxName: 'Shop inbox',
              autoReply: false,
              hasAttachments: false,
              receivedAt: '2026-12-16T12:00:00Z',
              read: false,
            },
          ],
          { page: 0, size: 10, totalElements: 1, totalPages: 1 },
        ),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns/c1', element: <CampaignReplies campaignId="c1" /> },
        { path: '/replies', element: <p>Replies page</p> },
      ],
      '/campaigns/c1',
    );
    fireEvent.click(await screen.findByText('Yes please'));
    expect(requests[0]?.url.searchParams.get('campaignId')).toBe('c1');
    await waitFor(() => expect(router.state.location.search).toBe('?campaignId=c1&open=r1'));
  });

  it('duplicates a campaign with its own copy of the email', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}`]: () =>
        ok([{ ...DRAFT, contentId: 'e1' }], { page: 0, size: 25, totalElements: 1, totalPages: 1 }),
      [`GET ${TEMPLATES}/e1/html`]: () => ok({ html: '<p>Hi</p>' }),
      [`POST ${BASE}/c1/copy`]: () => ({
        status: 201,
        body: { data: { ...DRAFT, id: 'c2', name: 'Copy of Winter sale', version: 0 } },
      }),
      [`POST ${TEMPLATES}/e1/copy`]: () => ({
        status: 201,
        body: {
          data: {
            template: { ...EMAIL, id: 'e2', campaignId: 'c2' },
            project: null,
            mjml: null,
            html: '',
          },
        },
      }),
      [`PUT ${BASE}/c2`]: () => ok({ ...DRAFT, id: 'c2', contentId: 'e2' }),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns', element: <CampaignsPage /> },
        { path: '/campaigns/:id', element: <p>Editor</p> },
      ],
      '/campaigns',
    );
    fireEvent.click(await screen.findByRole('button', { name: 'More for Winter sale' }));
    fireEvent.click(await screen.findByRole('menuitem', { name: /Duplicate/ }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/campaigns/c2'));
    expect(requests.find((r) => r.url.pathname === `${TEMPLATES}/e1/copy`)?.body).toEqual({
      campaignId: 'c2',
      name: 'Copy of Winter sale',
    });
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 0,
      content: { contentId: 'e2' },
    });
  });
});

describe('campaign editor', () => {
  it('shows the five sections and saves the subject', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(DRAFT),
      [`PUT ${BASE}/c1`]: (r) => {
        const body = r.body as { subject: { subject: string; previewText: string } };
        return ok({
          ...DRAFT,
          subject: body.subject.subject,
          previewText: body.subject.previewText,
          checklist: { ...DRAFT.checklist, subject: true },
          done: 3,
          version: 4,
        });
      },
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');

    expect(await screen.findByText('2/5 items complete')).toBeInTheDocument();
    for (const title of ['To', 'From', 'Subject', 'Send time', 'Content']) {
      expect(screen.getByRole('region', { name: title })).toBeInTheDocument();
    }
    expect(screen.getByText('Send now')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Review and send$/ })).toBeDisabled();

    fireEvent.click(screen.getByRole('button', { name: 'Edit Subject' }));
    fireEvent.change(screen.getByLabelText('Subject line'), {
      target: { value: 'Winter is here' },
    });
    fireEvent.change(screen.getByLabelText('Preview text'), { target: { value: '25% off' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('3/5 items complete')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 3,
      subject: { subject: 'Winter is here', previewText: '25% off' },
    });
    // the inbox preview shows it
    expect(
      within(screen.getByLabelText('In the inbox')).getByText('Winter is here'),
    ).toBeInTheDocument();
  });

  it('gives the campaign its own copy of a starter design and opens the builder', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(DRAFT),
      [`GET ${TEMPLATES}`]: () => ok([], { page: 0, size: 24, totalElements: 0, totalPages: 0 }),
      [`POST ${TEMPLATES}`]: () => ({
        status: 201,
        body: { data: { template: EMAIL, project: null, mjml: '<mjml/>', html: '<p>x</p>' } },
      }),
      [`PUT ${BASE}/c1`]: () => ok({ ...DRAFT, contentId: 'e1', version: 4 }),
      [`GET ${TEMPLATES}/e1`]: () =>
        ok({ template: EMAIL, project: null, mjml: null, html: '<p>x</p>' }),
    });
    const { router } = renderRoutes(
      [
        { path: '/campaigns/:id', element: <CampaignEditorPage /> },
        { path: '/builder/:id', element: <p>Builder</p> },
      ],
      '/campaigns/c1',
    );
    fireEvent.click(await screen.findByRole('button', { name: /Choose a design/ }));
    const dialog = await dialogTitled('Choose a design');
    fireEvent.click(within(dialog).getByRole('tab', { name: 'Starter designs' }));
    const use = await within(dialog).findByRole('button', { name: 'Use Newsletter' });
    await waitFor(() => expect(use).toBeEnabled());
    fireEvent.click(use);
    await waitFor(() => expect(router.state.location.pathname).toBe('/builder/e1'));
    const created = requests.find((r) => r.method === 'POST')?.body as Record<string, string>;
    expect(created.campaignId).toBe('c1');
    expect(created.editor).toBe('BUILDER');
    expect(created.name).toBe('Winter sale');
    expect(created.html).toMatch(/^<p>Compiled \d+<\/p>$/);
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 3,
      content: { contentId: 'e1' },
    });
  });

  it('checks the email and keeps archived campaigns read-only', async () => {
    signIn(ALL);
    mockApi({
      [`GET ${BASE}/c1`]: () => ok({ ...DRAFT, contentId: 'e1', archived: true }),
      [`GET ${TEMPLATES}/e1`]: () =>
        ok({
          template: EMAIL,
          project: null,
          mjml: null,
          html: '<p>Hello {{first_name | "there"}}</p>',
        }),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    expect(await screen.findByText('This campaign is archived.')).toBeInTheDocument();
    expect(
      await screen.findByText('Add an unsubscribe link (the Footer block has one).'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Edit Subject' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Edit design/ })).not.toBeInTheDocument();
    // the preview is filled in as for the person looking
    const frame = await screen.findByTitle('Email of Winter sale');
    expect(frame.getAttribute('srcdoc')).toContain('Hello Super');
  });
});

describe('sending', () => {
  const READY: Campaign = {
    ...DRAFT,
    senderId: 's1',
    fromName: 'Shop',
    fromEmail: 'news@shop.example',
    subject: 'Winter is here',
    contentId: 'e1',
    checklist: { to: true, from: true, subject: true, sendTime: true, content: true },
    done: 5,
  };
  const HTML = '<p>Hi</p><a href="{{unsubscribe_url}}">Unsubscribe</a>';

  it('sends a finished draft after confirming, then shows the sending panel', async () => {
    signIn(ALL);
    let current: Campaign = READY;
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(current),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      [`POST ${BASE}/c1/send`]: () => {
        current = {
          ...READY,
          status: 'PROCESSING',
          version: 4,
          sending: {
            requestedAt: '2026-12-16T11:00:00Z',
            startedAt: null,
            finishedAt: null,
            total: null,
            sent: null,
            failed: null,
            failureReason: null,
          },
        };
        return ok(current);
      },
      ['GET /api/v1/delivery/campaigns/c1/send']: () => ({
        status: 404,
        body: { error: { code: 'SEND_NOT_FOUND', message: 'Send not found' } },
      }),
      ['GET /api/v1/delivery/campaigns/c1/messages']: () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    const send = await screen.findByRole('button', { name: /Review and send$/ });
    await waitFor(() => expect(send).toBeEnabled());
    fireEvent.click(send);
    const confirm = await dialogTitled('Review and send Winter sale');
    expect(within(confirm).getByText('Winter is here')).toBeInTheDocument();
    // sending waits for the tick that it was checked
    const sendNow = within(confirm).getByRole('button', { name: /Send now/ });
    expect(sendNow).toBeDisabled();
    fireEvent.click(within(confirm).getByRole('checkbox', { name: /I checked who receives it/ }));
    fireEvent.click(sendNow);
    expect(await screen.findByText('Getting ready')).toBeInTheDocument();
    expect(requests.find((r) => r.url.pathname === `${BASE}/c1/send`)?.body).toEqual({
      version: 3,
    });
    expect(screen.queryByRole('button', { name: /Review and send$/ })).not.toBeInTheDocument();
  });

  it('checks the email before sending: problems block it, warnings are shown on confirming', async () => {
    signIn(ALL);
    const CHECKS = '/api/v1/delivery/pre-send-checks';
    let report = {
      verdict: 'BLOCKED',
      failures: 1,
      warnings: 1,
      linksChecked: 2,
      checkedAt: '2026-12-18T10:00:00Z',
      items: [
        {
          group: 'LINKS',
          level: 'FAIL',
          title: 'The link \u201cOld offer\u201d is broken (404)',
          detail: 'https://shop.example/gone does not exist. Fix the link.',
        },
        {
          group: 'SUBJECT',
          level: 'WARN',
          title: 'There is no preview text',
          detail: 'Inboxes show the first words of the email instead.',
        },
        {
          group: 'SENDER',
          level: 'OK',
          title: 'news@shop.example is ready for the inbox',
          detail: null,
        },
      ],
    };
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(READY),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      [`POST ${CHECKS}`]: () => ok(report),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    expect(await screen.findByText('One problem to fix before sending')).toBeInTheDocument();
    expect(screen.getByText('The link \u201cOld offer\u201d is broken (404)')).toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'Sender' })).toHaveTextContent(
      'news@shop.example is ready for the inbox',
    );
    expect(requests.find((r) => r.url.pathname === CHECKS)?.body).toEqual({
      html: HTML,
      subject: 'Winter is here',
      previewText: null,
      senderId: 's1',
    });
    const send = screen.getByRole('button', { name: /Review and send$/ });
    expect(send).toBeDisabled();

    // the link is fixed: checking again lets it be sent, and the warning is shown on confirming
    report = { ...report, verdict: 'WARNINGS', failures: 0, items: report.items.slice(1) };
    fireEvent.click(screen.getByRole('button', { name: /Check again/ }));
    expect(
      await screen.findByText('Ready to send, with one thing worth a look'),
    ).toBeInTheDocument();
    expect(requests.filter((r) => r.url.pathname === CHECKS)).toHaveLength(2);
    await waitFor(() => expect(send).toBeEnabled());
    fireEvent.click(send);
    const confirm = await dialogTitled('Review and send Winter sale');
    expect(
      within(confirm).getByText('One thing under Before you send is worth a look.'),
    ).toBeInTheDocument();
  });

  it('previews the email at phone width', async () => {
    signIn(ALL);
    mockApi({
      [`GET ${BASE}/c1`]: () => ok({ ...READY, archived: true }),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    const frame = await screen.findByTitle('Email of Winter sale');
    expect(frame.style.width).toBe('640px');
    fireEvent.click(screen.getByText('Mobile'));
    await waitFor(() =>
      expect(screen.getByTitle('Email of Winter sale').style.width).toBe('375px'),
    );
  });

  it('schedules a finished draft, then unschedules it', async () => {
    signIn(ALL);
    const timed: Campaign = {
      ...READY,
      sendMode: 'SCHEDULED',
      scheduledAt: '2026-12-24T04:00:00Z',
      timeZone: 'Asia/Kolkata',
    };
    let current: Campaign = timed;
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(current),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      [`POST ${BASE}/c1/schedule`]: () => {
        current = { ...timed, status: 'SCHEDULED', version: 4 };
        return ok(current);
      },
      [`DELETE ${BASE}/c1/schedule`]: () => {
        current = { ...timed, status: 'DRAFT', version: 5 };
        return ok(current);
      },
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    const schedule = await screen.findByRole('button', { name: /Review and schedule$/ });
    await waitFor(() => expect(schedule).toBeEnabled());
    fireEvent.click(schedule);
    const confirm = await dialogTitled('Review and schedule Winter sale');
    expect(within(confirm).getByText(/Asia\/Kolkata/)).toBeInTheDocument();
    fireEvent.click(within(confirm).getByRole('checkbox', { name: /I checked who receives it/ }));
    fireEvent.click(within(confirm).getByRole('button', { name: /Schedule/ }));
    expect(await screen.findByText(/^Scheduled for .*Asia\/Kolkata/)).toBeInTheDocument();
    expect(requests.find((r) => r.url.pathname === `${BASE}/c1/schedule`)?.body).toEqual({
      version: 3,
    });
    // a scheduled campaign is not changed: unschedule first
    expect(screen.queryByRole('button', { name: 'Edit Subject' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Unschedule/ }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'DELETE')?.url.searchParams.get('version')).toBe(
        '4',
      ),
    );
    expect(await screen.findByRole('button', { name: 'Edit Subject' })).toBeInTheDocument();
  });

  it('pauses, resumes and cancels a send', async () => {
    signIn(ALL);
    const going: Campaign = {
      ...READY,
      status: 'SENDING',
      sending: {
        requestedAt: '2026-12-16T11:00:00Z',
        startedAt: '2026-12-16T11:00:05Z',
        finishedAt: null,
        total: 10,
        sent: 4,
        failed: 0,
        failureReason: null,
      },
    };
    let current: Campaign = going;
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(current),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      ['GET /api/v1/delivery/campaigns/c1/send']: () => ({
        status: 404,
        body: { error: { code: 'X', message: 'x' } },
      }),
      ['GET /api/v1/delivery/campaigns/c1/messages']: () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      [`POST ${BASE}/c1/pause`]: () => {
        current = { ...going, status: 'PAUSED' };
        return ok(current);
      },
      [`POST ${BASE}/c1/resume`]: () => {
        current = going;
        return ok(current);
      },
      [`POST ${BASE}/c1/cancel`]: () => {
        current = { ...going, status: 'CANCELLED' };
        return ok(current);
      },
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    fireEvent.click(await screen.findByRole('button', { name: /Pause/ }));
    expect(await screen.findByText('Sending is paused')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Resume/ }));
    expect(await screen.findByRole('button', { name: /Pause/ })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Cancel sending/ }));
    const confirm = await dialogTitled('Cancel sending Winter sale?');
    fireEvent.click(within(confirm).getByRole('button', { name: 'Cancel sending' }));
    await waitFor(() =>
      expect(requests.some((r) => r.url.pathname === `${BASE}/c1/cancel`)).toBe(true),
    );
    expect((await screen.findAllByText('Cancelled')).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: /Pause/ })).not.toBeInTheDocument();
  });

  it('shows how a sent campaign went, with its sending log', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () =>
        ok({
          ...READY,
          status: 'SENT',
          sending: {
            requestedAt: '2026-12-16T11:00:00Z',
            startedAt: '2026-12-16T11:00:05Z',
            finishedAt: '2026-12-16T11:01:00Z',
            total: 3,
            sent: 2,
            failed: 1,
            failureReason: null,
          },
        }),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      ['GET /api/v1/delivery/campaigns/c1/send']: () =>
        ok({
          sendId: 'x',
          campaignId: 'c1',
          status: 'SENT',
          fromEmail: 'news@shop.example',
          fromName: 'Shop',
          providerName: 'Office SMTP',
          total: 3,
          queued: 0,
          sent: 2,
          deferred: 0,
          failed: 0,
          bounced: 1,
          complained: 0,
          createdAt: '2026-12-16T11:00:00Z',
          startedAt: '2026-12-16T11:00:05Z',
          finishedAt: '2026-12-16T11:01:00Z',
          failureReason: null,
        }),
      ['GET /api/v1/delivery/campaigns/c1/messages']: () =>
        ok(
          [
            {
              id: 'm1',
              email: 'ghost@example.com',
              status: 'BOUNCED',
              attempts: 1,
              sentAt: null,
              nextAttemptAt: null,
              lastError: '550 No such user here',
              reply: null,
              updatedAt: '2026-12-16T11:00:06Z',
            },
          ],
          { page: 0, size: 20, totalElements: 1, totalPages: 1 },
        ),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    expect(await screen.findByText('3 of 3 handled', { exact: false })).toBeInTheDocument();
    expect(screen.getByText(/through Office SMTP/)).toBeInTheDocument();
    expect(await screen.findByText('ghost@example.com')).toBeInTheDocument();
    expect(screen.getByText('550 No such user here')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Review and send$/ })).not.toBeInTheDocument();
    fireEvent.click(screen.getByText('Bounced', { selector: '.ant-segmented-item-label' }));
    await waitFor(() =>
      expect(
        requests.some(
          (r) =>
            r.url.pathname.endsWith('/messages') && r.url.searchParams.get('status') === 'BOUNCED',
        ),
      ).toBe(true),
    );

    // The numbers and the email are on tabs of their own; the email's sections show only on its tab.
    expect(screen.getByRole('tab', { name: 'Metrics', selected: true })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'To' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('tab', { name: 'Email' }));
    expect(await screen.findByRole('region', { name: 'To' })).toBeVisible();
  });

  it('switches click tracking off for one campaign', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/c1`]: () => ok(DRAFT),
      [`PUT ${BASE}/c1`]: () =>
        ok({ ...DRAFT, tracking: { opens: true, clicks: false }, version: DRAFT.version + 1 }),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    const clicks = await screen.findByRole('switch', { name: 'Track clicks' });
    expect(clicks).toBeChecked();
    expect(screen.getByRole('switch', { name: 'Track opens' })).toBeChecked();
    fireEvent.click(clicks);
    await waitFor(() =>
      expect(screen.getByRole('switch', { name: 'Track clicks' })).not.toBeChecked(),
    );
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: DRAFT.version,
      tracking: { clicks: false },
    });
  });

  it('shows opens and clicks of a sent campaign, with machines apart', async () => {
    signIn(ALL);
    mockApi({
      [`GET ${BASE}/c1`]: () =>
        ok({
          ...READY,
          status: 'SENT',
          sending: {
            requestedAt: '2026-12-16T11:00:00Z',
            startedAt: '2026-12-16T11:00:05Z',
            finishedAt: '2026-12-16T11:01:00Z',
            total: 200,
            sent: 200,
            failed: 0,
            failureReason: null,
          },
        }),
      [`GET ${TEMPLATES}/e1`]: () => ok({ template: EMAIL, project: null, mjml: null, html: HTML }),
      ['GET /api/v1/delivery/campaigns/c1/send']: () =>
        ok({
          sendId: 'x',
          campaignId: 'c1',
          status: 'SENT',
          fromEmail: 'news@shop.example',
          fromName: 'Shop',
          providerName: 'Office SMTP',
          total: 200,
          queued: 0,
          sent: 200,
          deferred: 0,
          failed: 0,
          bounced: 0,
          complained: 0,
          cancelled: 0,
          createdAt: '2026-12-16T11:00:00Z',
          startedAt: '2026-12-16T11:00:05Z',
          finishedAt: '2026-12-16T11:01:00Z',
          failureReason: null,
        }),
      ['GET /api/v1/delivery/campaigns/c1/engagement']: () =>
        ok({
          trackOpens: true,
          trackClicks: true,
          sent: 200,
          opened: 50,
          opens: 80,
          clicked: 10,
          clicks: 14,
          machineOpens: 30,
          machineClicks: 2,
          links: [{ number: 0, url: 'https://shop.example/sale', people: 10, clicks: 14 }],
          devices: [
            { name: 'Mobile', people: 30 },
            { name: 'Desktop', people: 20 },
          ],
          browsers: [{ name: 'Gmail', people: 25 }],
          countries: [{ name: 'IN', people: 40 }],
        }),
      ['GET /api/v1/delivery/campaigns/c1/messages']: () =>
        ok(
          [
            {
              id: 'm1',
              email: 'ana@example.com',
              status: 'SENT',
              attempts: 1,
              sentAt: '2026-12-16T11:00:06Z',
              nextAttemptAt: null,
              lastError: null,
              reply: '250 OK',
              updatedAt: '2026-12-16T11:00:06Z',
              openedAt: '2026-12-16T12:00:00Z',
              opens: 3,
              clickedAt: '2026-12-16T12:01:00Z',
              clicks: 2,
            },
          ],
          { page: 0, size: 20, totalElements: 1, totalPages: 1 },
        ),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');
    const section = await screen.findByRole('region', { name: 'Opens and clicks' });
    expect(within(section).getByText('25%')).toBeInTheDocument();
    expect(within(section).getByText('50 people · 80 opens')).toBeInTheDocument();
    expect(within(section).getByText('5%')).toBeInTheDocument();
    expect(within(section).getByText('20%')).toBeInTheDocument();
    expect(
      within(section).getByText(
        'Not counted: 30 image loads by Apple Mail Privacy Protection and other programs; 2 link checks by security scanners.',
      ),
    ).toBeInTheDocument();
    expect(within(section).getByText('https://shop.example/sale')).toBeInTheDocument();
    expect(within(section).getByText('Mobile: 30')).toBeInTheDocument();
    expect(within(section).getByText('IN: 40')).toBeInTheDocument();
    expect(await screen.findByText('ana@example.com')).toBeInTheDocument();
    expect(screen.getByText('3×')).toBeInTheDocument();
    expect(screen.getByText('2×')).toBeInTheDocument();
  });
});

describe('the To step', () => {
  it('shows the final count and who is left out beside the lists, groups and segments', async () => {
    signIn({
      ...ALL,
      perms: [...ALL.perms, 'audience.contact.view', 'audience.list.view', 'audience.group.view'],
    });
    const requests = mockApi({
      'GET /api/v1/audience/lists/all': () => ok([{ id: 'l1', name: 'Newsletter' }]),
      'GET /api/v1/audience/groups/all': () => ok([]),
      'POST /api/v1/audience/recipients/count': () =>
        ok({
          chosen: [{ id: 'l1', kind: 'LIST', name: 'Newsletter', contacts: 130 }],
          excludedFrom: [],
          memberships: 130,
          duplicates: 0,
          unique: 130,
          excluded: 4,
          notSubscribed: { UNSUBSCRIBED: 5, PENDING: 0, BOUNCED: 1, COMPLAINED: 0, SUPPRESSED: 0 },
          eligible: 120,
        }),
      'POST /api/v1/audience/recipients/preview': () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
    });
    renderRoutes(
      [{ path: '/', element: <ToForm c={DRAFT} save={vi.fn()} close={vi.fn()} /> }],
      '/',
    );

    const tally = within(await screen.findByLabelText('Recipients'));
    expect(await tally.findByText('120')).toBeInTheDocument();
    expect(tally.getByText(/of 130 in the chosen ones/)).toBeInTheDocument();
    expect(tally.getByText('Left out by the ones to leave out')).toBeInTheDocument();
    expect(tally.getByText('Unsubscribed')).toBeInTheDocument();
    expect(tally.getByText('5')).toBeInTheDocument();
    // who will receive stays below; the count is asked for once, for both
    expect(screen.getByText('Who will receive')).toBeInTheDocument();
    await waitFor(() =>
      expect(requests.filter((r) => r.url.pathname.endsWith('/recipients/count'))).toHaveLength(1),
    );
  });
});

describe('the compose layout', () => {
  beforeEach(() => localStorage.removeItem('mailpilot.campaign.layout'));

  it('shows a draft like a new email: its lines, the first unfilled one open, and no empty preview', async () => {
    signIn(ALL);
    mockApi({
      [`GET ${BASE}/c1`]: () => ok(DRAFT),
      ['GET /api/v1/delivery/senders']: () => ok([]),
    });
    renderRoutes([{ path: '/campaigns/:id', element: <CampaignEditorPage /> }], '/campaigns/c1');

    const email = await screen.findByLabelText('New email');
    // To is filled in: shown as it is; From is not: open to fill in
    expect(within(email).getByText('1 list')).toBeInTheDocument();
    expect(within(email).queryByRole('button', { name: 'Edit From' })).not.toBeInTheDocument();
    expect(within(email).getByRole('button', { name: 'Edit Subject' })).toBeInTheDocument();
    // no email yet: a line to choose one, not a large empty preview
    expect(within(email).getByText(/No email yet: choose a design/)).toBeInTheDocument();
    expect(screen.queryByLabelText('In the inbox')).not.toBeInTheDocument();

    // one line open at a time
    fireEvent.click(within(email).getByRole('button', { name: 'Edit Subject' }));
    expect(await within(email).findByLabelText('Subject line')).toBeInTheDocument();
    expect(within(email).getByRole('button', { name: 'Edit From' })).toBeInTheDocument();

    // the step-by-step layout, remembered
    fireEvent.click(screen.getByText('Step by step'));
    expect(await screen.findByText('2/5 items complete')).toBeInTheDocument();
    expect(localStorage.getItem('mailpilot.campaign.layout')).toBe('steps');
  });
});

describe('a new campaign’s name', () => {
  it('is the same for everyone, whatever the browser’s language', () => {
    expect(defaultCampaignName(new Date(2026, 11, 25, 10, 40))).toBe(
      'Email campaign · 25 Dec 2026, 10:40',
    );
    expect(defaultCampaignName(new Date(2026, 0, 5, 9, 3))).toBe(
      'Email campaign · 5 Jan 2026, 09:03',
    );
  });
});
