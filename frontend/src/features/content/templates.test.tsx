import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { fail, mockApi, ok, renderPage, renderRoutes } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { EmailEditorOptions } from './emailEditor';
import type { TemplateDetail, TemplateSummary } from './templateApi';

// GrapesJS needs a real browser canvas; the page is tested against a stand-in with the same interface.
const fake = vi.hoisted(() => ({
  options: null as EmailEditorOptions | null,
  content: { project: '{"pages":[]}', mjml: '<mjml></mjml>', html: '<p>Built</p>', problems: [] },
  added: [] as string[],
  loaded: [] as (string | null)[],
  row: { mjml: '<mj-section></mj-section>', rule: null as unknown },
  parts: [] as { cid: string; type: string; attributes: Record<string, string>; inner: string }[],
  shown: [] as string[],
  // what a text box still being edited holds; it reaches the design only when the editing ends
  typing: null as string | null,
  flushes: 0,
}));
vi.mock('./emailEditor', () => ({
  createEmailEditor: (o: EmailEditorOptions) => {
    fake.options = o;
    setTimeout(() => o.onReady?.(), 0);
    return {
      content: () => fake.content,
      flush: async () => {
        fake.flushes += 1;
        if (fake.typing) {
          fake.content = { ...fake.content, html: fake.typing };
          fake.typing = null;
        }
      },
      undo: vi.fn(),
      redo: vi.fn(),
      setDevice: vi.fn(),
      add: (id: string) => fake.added.push(id),
      chooseImage: vi.fn(),
      imageSources: () => [],
      applyColor: vi.fn(),
      addSection: (mjml: string) => fake.added.push(mjml),
      rowMjml: () => fake.row.mjml,
      rowRule: () => fake.row.rule,
      setRowRule: (rule: unknown) => {
        fake.row.rule = rule as typeof fake.row.rule;
      },
      rawHtml: () => null,
      setRawHtml: vi.fn(),
      checkParts: () => fake.parts,
      selectPart: (cid: string) => fake.shown.push(cid),
      load: (p: string | null) => fake.loaded.push(p),
      destroy: vi.fn(),
      raw: {},
    };
  },
}));

vi.mock('mjml-browser', () => ({
  default: (mjml: string) => ({ html: `<p>Compiled ${mjml.length}</p>`, errors: [] }),
}));

const { TemplatesPage } = await import('./TemplatesPage');
const { BuilderPage } = await import('./BuilderPage');
const { CodeEditorPage } = await import('./CodeEditorPage');

const BASE = '/api/v1/content/templates';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: [
    'design.template.view',
    'design.template.create',
    'design.template.update',
    'design.template.delete',
    'design.media.view',
  ],
};
const SUMMARY: TemplateSummary = {
  id: 't1',
  name: 'Winter sale',
  editor: 'BUILDER',
  htmlBytes: 12_000,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  updatedByName: 'Mia Manager',
  createdAt: '2026-12-15T09:00:00Z',
  updatedAt: '2026-12-15T10:00:00Z',
  version: 4,
  categoryId: null,
  categoryName: null,
  shared: true,
  favorite: false,
};
const CATEGORIES_URL = '/api/v1/content/template-categories';
const CATEGORIES = [
  { id: 'c1', name: 'Events', templates: 0, version: 0 },
  { id: 'c2', name: 'Promotional', templates: 1, version: 0 },
];
const categoriesRoute = { [`GET ${CATEGORIES_URL}`]: () => ok(CATEGORIES) };
const CODE: TemplateSummary = { ...SUMMARY, id: 't2', name: 'Receipt', editor: 'CODE' };
const DETAIL: TemplateDetail = { template: SUMMARY, project: null, mjml: null, html: '' };

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
  fake.options = null;
  fake.added = [];
  fake.loaded = [];
  fake.row = { mjml: '<mj-section></mj-section>', rule: null };
  fake.parts = [];
  fake.shown = [];
  fake.typing = null;
  fake.flushes = 0;
  fake.content = {
    project: '{"pages":[]}',
    mjml: '<mjml></mjml>',
    html: '<p>Built</p>',
    problems: [],
  };
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

function option(title: string): HTMLElement {
  const el = [...document.querySelectorAll(`.ant-select-item-option[title="${title}"]`)].at(-1);
  if (!el) throw new Error(`${title} not shown`);
  return el as HTMLElement;
}

async function dialogTitled(title: string): Promise<HTMLElement> {
  return waitFor(() => {
    const d = screen.getAllByRole('dialog').find((el) => within(el).queryAllByText(title).length);
    if (!d) throw new Error(`No dialog titled ${title}`);
    return d;
  });
}

describe('templates page', () => {
  it('lists templates, filters by kind and previews one in a sandboxed frame', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...categoriesRoute,
      [`GET ${BASE}`]: () =>
        ok([SUMMARY, CODE], { page: 0, size: 20, totalElements: 2, totalPages: 1 }),
      [`GET ${BASE}/t1/html`]: () => ok({ html: '<p>Hello there</p>' }),
    });
    renderPage(<TemplatesPage />, '/templates');

    expect(await screen.findByRole('link', { name: 'Winter sale' })).toHaveAttribute(
      'href',
      '/builder/t1',
    );
    expect(screen.getByRole('link', { name: 'Receipt' })).toHaveAttribute(
      'href',
      '/builder/t2/code',
    );
    expect(screen.getByText('Own HTML')).toBeInTheDocument();
    expect(screen.getByText('2 templates')).toBeInTheDocument();

    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by kind' }));
    await waitFor(() => option('Own HTML'));
    fireEvent.click(option('Own HTML'));
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('filter') === 'editor:eq:CODE')).toBe(
        true,
      ),
    );

    fireEvent.click(screen.getByRole('button', { name: 'More for Winter sale' }));
    fireEvent.click(await screen.findByRole('menuitem', { name: /Preview/ }));
    const frame = await screen.findByTitle('Preview of Winter sale');
    expect(frame).toHaveAttribute('sandbox', '');
    await waitFor(() => expect(frame).toHaveAttribute('srcdoc', '<p>Hello there</p>'));
  });

  it('creates from scratch, and from own HTML after the warning', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...categoriesRoute,
      [`GET ${BASE}`]: () => ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      [`POST ${BASE}`]: (r) => {
        const body = r.body as { editor: string };
        return {
          status: 201,
          body: {
            data: {
              ...DETAIL,
              template: {
                ...SUMMARY,
                id: body.editor === 'CODE' ? 't2' : 't1',
                editor: body.editor,
              },
            },
          },
        };
      },
    });
    const { router } = renderRoutes(
      [
        { path: '/templates', element: <TemplatesPage /> },
        { path: '*', element: <p>Other page</p> },
      ],
      '/templates',
    );

    fireEvent.click((await screen.findAllByRole('button', { name: /Create from scratch/ }))[0]!);
    const named = await dialogTitled('Create from scratch');
    const nameBox = within(named).getByRole('textbox', { name: 'Template name' });
    expect(nameBox).toHaveValue('Untitled template');
    fireEvent.change(nameBox, { target: { value: '   ' } });
    fireEvent.click(within(named).getByRole('button', { name: 'Create' }));
    expect(await within(named).findByText('Give the template a name.')).toBeInTheDocument();
    fireEvent.change(nameBox, { target: { value: 'Spring launch' } });
    fireEvent.click(within(named).getByRole('button', { name: 'Create' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/builder/t1'));
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
      editor: 'BUILDER',
      name: 'Spring launch',
      categoryId: null,
    });

    await router.navigate('/templates');
    fireEvent.click((await screen.findAllByRole('button', { name: /Code your own/ }))[0]!);
    const dialog = await dialogTitled('Code your own');
    expect(
      within(dialog).getByText(/cannot be opened in the drag-and-drop builder later/),
    ).toBeInTheDocument();
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Template name' }), {
      target: { value: 'Receipt' },
    });
    fireEvent.click(within(dialog).getByRole('radio', { name: 'Paste HTML' }));
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'HTML' }), {
      target: { value: '<p>Mine</p>' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Continue' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/builder/t2/code'));
    expect(requests.filter((r) => r.method === 'POST').at(-1)?.body).toEqual({
      editor: 'CODE',
      name: 'Receipt',
      html: '<p>Mine</p>',
    });
  });

  it('renames from the row menu, and shows cards in the grid view', async () => {
    signIn(ALL);
    let name = 'Winter sale';
    const requests = mockApi({
      ...categoriesRoute,
      [`GET ${BASE}`]: () =>
        ok([{ ...SUMMARY, name }, CODE], { page: 0, size: 20, totalElements: 2, totalPages: 1 }),
      [`PUT ${BASE}/t1`]: (r) => {
        name = (r.body as { name: string }).name;
        return ok({ ...SUMMARY, name, version: 5 });
      },
    });
    renderPage(<TemplatesPage />, '/templates');

    expect(await screen.findByRole('button', { name: 'Preview Winter sale' })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'More for Winter sale' }));
    const items = await screen.findAllByRole('menuitem');
    expect(items.map((i) => i.textContent)).toEqual([
      'Edit',
      'Rename',
      'Move to category',
      'Make private (only me)',
      'Duplicate',
      'Preview',
      'Delete',
    ]);
    fireEvent.click(screen.getByRole('menuitem', { name: /Rename/ }));
    const dialog = await dialogTitled('Rename template');
    const box = within(dialog).getByRole('textbox', { name: 'Template name' });
    expect(box).toHaveValue('Winter sale');
    fireEvent.change(box, { target: { value: 'Winter sale 2027' } });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Rename' }));
    expect(await screen.findByRole('link', { name: 'Winter sale 2027' })).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 4,
      name: 'Winter sale 2027',
    });

    fireEvent.click(screen.getByTitle('Grid'));
    expect(await screen.findByRole('list', { name: 'Templates' })).toBeInTheDocument();
    expect(screen.getAllByRole('listitem')).toHaveLength(2);
    expect(localStorage.getItem('mailpilot.templates.view')).toBe('grid');
  });

  it('files templates: quick filters, categories, stars, sharing and badges', async () => {
    // a designer (not a Super Admin) who made the first template but not the second
    signIn({ ...ALL, roles: ['DESIGNER'], sub: 'u1' });
    let current: TemplateSummary[] = [
      { ...SUMMARY, shared: false, categoryId: 'c2', categoryName: 'Promotional' },
      { ...CODE, ownerId: 'u2', ownerName: 'Oli Other' },
    ];
    let categories = [...CATEGORIES];
    const requests = mockApi({
      [`GET ${CATEGORIES_URL}`]: () => ok(categories),
      [`POST ${CATEGORIES_URL}`]: (r) => {
        const c = { id: 'c3', name: (r.body as { name: string }).name, templates: 0, version: 0 };
        categories = [...categories, c];
        return { status: 201, body: { data: c } };
      },
      [`GET ${BASE}`]: () =>
        ok(current, { page: 0, size: 20, totalElements: current.length, totalPages: 1 }),
      [`PUT ${BASE}/t1/favorite`]: () => {
        current = current.map((t) => (t.id === 't1' ? { ...t, favorite: true } : t));
        return ok(current[0]);
      },
      [`PUT ${BASE}/t2/category`]: (r) => {
        const id = (r.body as { categoryId: string | null }).categoryId;
        current = current.map((t) =>
          t.id === 't2' ? { ...t, categoryId: id, categoryName: 'Events' } : t,
        );
        return ok(current[1]);
      },
      [`PUT ${BASE}/t1/sharing`]: (r) => {
        current = current.map((t) =>
          t.id === 't1' ? { ...t, shared: (r.body as { shared: boolean }).shared } : t,
        );
        return ok(current[0]);
      },
    });
    renderPage(<TemplatesPage />, '/templates');

    // badges: its category, and "only me" for the private one
    expect(await screen.findByRole('link', { name: 'Winter sale' })).toBeInTheDocument();
    expect(screen.getByText('Promotional')).toBeInTheDocument();
    expect(screen.getByText('Only me')).toBeInTheDocument();

    // quick filters and the category filter go to the server
    fireEvent.click(screen.getByText('Favorites'));
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('filter') === 'scope:eq:favorites')).toBe(
        true,
      ),
    );
    fireEvent.click(screen.getByText('All'));
    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by category' }));
    await waitFor(() => option('No category'));
    fireEvent.click(option('No category'));
    await waitFor(() =>
      expect(requests.some((r) => r.url.searchParams.get('filter') === 'category:eq:none')).toBe(
        true,
      ),
    );

    // a personal star
    fireEvent.click(screen.getByRole('button', { name: 'Add Winter sale to favorites' }));
    expect(
      await screen.findByRole('button', { name: 'Remove Winter sale from favorites' }),
    ).toHaveAttribute('aria-pressed', 'true');

    // someone else's template: may move it, may not change who sees it
    fireEvent.click(screen.getByRole('button', { name: 'More for Receipt' }));
    const items = await screen.findAllByRole('menuitem');
    expect(items.map((i) => i.textContent)).not.toContain('Make private (only me)');
    fireEvent.click(screen.getByRole('menuitem', { name: /Move to category/ }));
    const move = await dialogTitled('Move Receipt');
    fireEvent.mouseDown(within(move).getByRole('combobox'));
    await waitFor(() => option('Events'));
    fireEvent.click(option('Events'));
    fireEvent.click(within(move).getByRole('button', { name: 'Move' }));
    await waitFor(() =>
      expect(
        requests.find((r) => r.method === 'PUT' && r.url.pathname.endsWith('/category'))?.body,
      ).toEqual({
        categoryId: 'c1',
      }),
    );
    await waitFor(() =>
      expect(screen.getAllByText('Events').some((e) => e.closest('.ant-tag'))).toBe(true),
    );

    // its maker shares the private one with the team
    fireEvent.click(screen.getByRole('button', { name: 'More for Winter sale' }));
    fireEvent.click(await screen.findByRole('menuitem', { name: /Share with team/ }));
    await waitFor(() => expect(screen.queryByText('Only me')).not.toBeInTheDocument());

    // categories are managed in one place
    fireEvent.click(screen.getByRole('button', { name: 'Manage categories' }));
    const manage = await dialogTitled('Categories');
    fireEvent.change(within(manage).getByRole('textbox', { name: 'New category name' }), {
      target: { value: 'Holidays' },
    });
    fireEvent.click(within(manage).getByRole('button', { name: /Add/ }));
    expect(await within(manage).findByText('Holidays')).toBeInTheDocument();
  });

  it('makes an editable copy of a starter design, filed in its category', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...categoriesRoute,
      [`POST ${BASE}`]: () => ({
        status: 201,
        body: { data: { ...DETAIL, template: { ...SUMMARY, id: 't9' } } },
      }),
    });
    const { router } = renderRoutes(
      [
        { path: '/templates', element: <TemplatesPage /> },
        { path: '*', element: <p>Other page</p> },
      ],
      '/templates?tab=starters',
    );

    const list = await screen.findByRole('list', { name: 'Starter designs' });
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((i) => i.querySelector('strong')?.textContent),
    ).toEqual(['Blank', 'Promotional', 'Newsletter', 'Welcome', 'Transactional']);
    const use = await screen.findByRole('button', { name: 'Use the Promotional design' });
    await waitFor(() => expect(use).toBeEnabled());
    fireEvent.click(use);
    const dialog = await dialogTitled('Use the Promotional design');
    expect(within(dialog).getByRole('textbox', { name: 'Template name' })).toHaveValue(
      'Promotional email',
    );
    expect(within(dialog).getByText(/goes in the Promotional category/)).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/builder/t9'));
    const body = requests.find((r) => r.method === 'POST')?.body as Record<string, string>;
    expect(body.editor).toBe('BUILDER');
    expect(body.name).toBe('Promotional email');
    expect(body.categoryId).toBe('c2');
    expect(body.mjml).toContain('25% off everything');
    expect(body.html).toMatch(/^<p>Compiled \d+<\/p>$/);
    // only the templates of the "Your templates" tab are listed: none were asked for here
    expect(requests.some((r) => r.method === 'GET' && r.url.pathname === BASE)).toBe(false);
  });
});

describe('builder page', () => {
  it('sends a test email of what is in the builder, filled in as for the sender', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'design.template.test'] });
    fake.content = {
      ...fake.content,
      html: '<p>Hi {{first_name | "there"}}</p><a href="{{unsubscribe_url}}">Unsubscribe</a>',
    };
    const requests = mockApi({
      [`GET ${BASE}/t1`]: () => ok(DETAIL),
      ['GET /api/v1/delivery/senders']: () => ok([]),
      ['POST /api/v1/delivery/test-emails']: () =>
        ok({ id: 'e1', providerName: 'Office SMTP', to: ['admin@mailpilot.local'] }),
    });
    renderRoutes([{ path: '/builder/:id', element: <BuilderPage /> }], '/builder/t1');
    await waitFor(() => expect(fake.options).not.toBeNull());
    fireEvent.click(await screen.findByRole('button', { name: /Send test/ }));
    const dialog = await dialogTitled('Send a test email');
    fireEvent.click(within(dialog).getByRole('button', { name: /Send/ }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toMatchObject({
        providerId: null,
        to: ['admin@mailpilot.local'],
        subject: 'Winter sale',
        html: '<p>Hi Super</p><a href="#">Unsubscribe</a>',
      }),
    );
    expect(await screen.findByText(/Test email sent to admin@mailpilot.local/)).toBeInTheDocument();
    fake.content = { ...fake.content, html: '<p>Built</p>' };
  });

  it('saves on its own after a change, then keeps a version on "Save and exit"', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/t1`]: () => ok(DETAIL),
      [`PUT ${BASE}/t1/content`]: (r) =>
        ok({
          version: (r.body as { version: number }).version + 1,
          updatedAt: '2026-12-15T10:05:00Z',
          htmlBytes: 11,
          revision: (r.body as { checkpoint: boolean }).checkpoint ? 2 : null,
        }),
    });
    const { router } = renderRoutes(
      [
        { path: '/builder/:id', element: <BuilderPage /> },
        { path: '*', element: <p>Other page</p> },
      ],
      '/builder/t1',
    );

    await waitFor(() => expect(fake.options).not.toBeNull());
    expect(screen.getByRole('heading', { name: /^Winter sale/ })).toBeInTheDocument();
    expect(screen.getByText('All changes saved')).toBeInTheDocument();

    fake.options?.onChange();
    expect(await screen.findByText('Unsaved changes')).toBeInTheDocument();
    await waitFor(() => expect(requests.filter((r) => r.method === 'PUT')).toHaveLength(1), {
      timeout: 3000,
    });
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 4,
      project: '{"pages":[]}',
      mjml: '<mjml></mjml>',
      html: '<p>Built</p>',
      checkpoint: false,
    });
    expect(await screen.findByText('All changes saved')).toBeInTheDocument();
    // saving on its own never ends the editing of a text (it would take the cursor away while typing)
    expect(fake.flushes).toBe(0);

    // GrapesJS hands the block list to the page through its custom blocks event
    act(() =>
      fake.options?.onBlocks({
        blocks: [{ getId: () => 'mp-heading' }],
        container: undefined,
        dragStart: vi.fn(),
        drag: vi.fn(),
        dragStop: vi.fn(),
      } as unknown as Parameters<EmailEditorOptions['onBlocks']>[0]),
    );
    fireEvent.click(screen.getByRole('button', { name: 'Add Heading' }));
    expect(fake.added).toEqual(['mp-heading']);

    // a variable just inserted, its text box still open: "Save and exit" takes it in first
    fake.typing = '<p>Hello {{first_name | "Team"}}</p>';
    fireEvent.click(screen.getByRole('button', { name: 'Save and exit' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/templates'));
    expect(requests.filter((r) => r.method === 'PUT').at(-1)?.body).toMatchObject({
      version: 5,
      html: '<p>Hello {{first_name | "Team"}}</p>',
      checkpoint: true,
    });
  });

  it('stops saving and says so when someone else changed the template', async () => {
    signIn(ALL);
    mockApi({
      [`GET ${BASE}/t1`]: () => ok(DETAIL),
      [`PUT ${BASE}/t1/content`]: () =>
        fail(409, 'VERSION_CONFLICT', 'Someone else changed this template; reload it'),
    });
    renderPage(<BuilderPage />, '/builder/t1', '/builder/:id');

    await waitFor(() => expect(fake.options).not.toBeNull());
    fake.options?.onChange();
    expect(
      await screen.findByText(
        /Someone else changed this template, so your changes/,
        {},
        { timeout: 3000 },
      ),
    ).toBeInTheDocument();
    expect(screen.getByText('Changed elsewhere')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reload' })).toBeInTheDocument();
  });

  it('sends code templates to the code editor', async () => {
    signIn(ALL);
    mockApi({ [`GET ${BASE}/t2`]: () => ok({ ...DETAIL, template: CODE }) });
    renderPage(<BuilderPage />, '/builder/t2', '/builder/:id');
    expect(await screen.findByText(/This template is written in HTML/)).toBeInTheDocument();
    expect(fake.options).toBeNull();
  });
});

describe('builder personalization', () => {
  it('inserts variables, sets who sees a row, saves and adds sections, and checks the email', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'audience.tag.view'] });
    let sections = [
      {
        id: 's1',
        name: 'Our footer',
        mjml: '<mj-section>footer</mj-section>',
        mjmlBytes: 30,
        ownerName: 'Dee',
        version: 0,
      },
    ];
    const requests = mockApi({
      [`GET ${BASE}/t1`]: () => ok(DETAIL),
      [`PUT ${BASE}/t1/content`]: (r) =>
        ok({
          version: (r.body as { version: number }).version + 1,
          updatedAt: '2026-12-15T10:05:00Z',
          htmlBytes: 11,
        }),
      ['GET /api/v1/content/sections']: () => ok(sections),
      ['POST /api/v1/content/sections']: (r) => {
        const b = r.body as { name: string; mjml: string };
        sections = [
          ...sections,
          { id: 's2', name: b.name, mjml: b.mjml, mjmlBytes: 9, ownerName: 'Me', version: 0 },
        ];
        return { status: 201, body: { data: sections.at(-1) } };
      },
      ['GET /api/v1/audience/tags']: () =>
        ok([{ id: 'vip', name: 'VIP', color: 'gold', contacts: 3, version: 0, createdAt: '' }]),
    });
    fake.parts = [{ cid: 'c7', type: 'mj-button', attributes: { href: '' }, inner: 'Shop' }];
    renderPage(<BuilderPage />, '/builder/t1', '/builder/:id');
    await waitFor(() => expect(fake.options).not.toBeNull());

    // the text toolbar asks for a variable; the dialog gives back {{key | "fallback"}}
    let inserted = '';
    act(() => fake.options?.onVariable((token) => (inserted = token)));
    const vars = await dialogTitled('Insert variable');
    fireEvent.change(within(vars).getByRole('textbox', { name: /When a contact has none/ }), {
      target: { value: 'there' },
    });
    fireEvent.click(within(vars).getByRole('button', { name: 'Insert' }));
    expect(inserted).toBe('{{first_name | "there"}}');

    // a row is selected: choose who sees it
    act(() => fake.options?.onSelect('Section', 'mj-section'));
    fireEvent.click(screen.getByRole('button', { name: /Style/ }));
    fireEvent.click(await screen.findByRole('button', { name: /Show or hide this row/ }));
    const ruleDialog = await dialogTitled('Who sees this row');
    fireEvent.click(within(ruleDialog).getByRole('radio', { name: 'Only contacts who…' }));
    fireEvent.mouseDown(within(ruleDialog).getByRole('combobox', { name: 'Tag' }));
    await waitFor(() => option('VIP'));
    fireEvent.click(option('VIP'));
    expect(within(ruleDialog).getByText(/Only for contacts tagged VIP/)).toBeInTheDocument();
    fireEvent.click(within(ruleDialog).getByRole('button', { name: 'Save' }));
    expect(fake.row.rule).toEqual({ mode: 'show', subject: 'tag', id: 'vip', name: 'VIP' });
    expect(await screen.findByText('Only for contacts tagged VIP')).toBeInTheDocument();

    // save the row as a section; it shows under Saved sections and adds a copy when clicked
    fireEvent.click(screen.getByRole('button', { name: /Save row as section/ }));
    const named = await dialogTitled('Save row as section');
    fireEvent.change(within(named).getByRole('textbox', { name: 'Section name' }), {
      target: { value: 'Promo row' },
    });
    fireEvent.click(within(named).getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'POST')?.body).toEqual({
        name: 'Promo row',
        mjml: '<mj-section></mj-section>',
      }),
    );
    fireEvent.click(screen.getByRole('button', { name: /Blocks/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Add section Promo row' }));
    expect(fake.added).toEqual(['<mj-section></mj-section>']);

    // the check finds the button without a link and the missing unsubscribe link
    fireEvent.click(screen.getByRole('button', { name: /Check/ }));
    expect(await screen.findByText('The "Shop" button has no link.')).toBeInTheDocument();
    expect(screen.getByText(/There is no unsubscribe link/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Show' }));
    expect(fake.shown).toEqual(['c7']);
  });
});

describe('code editor', () => {
  it('shows the email beside the code and saves what is typed', async () => {
    signIn(ALL);
    const requests = mockApi({
      [`GET ${BASE}/t2`]: () => ok({ ...DETAIL, template: CODE, html: '<p>Old</p>' }),
      [`PUT ${BASE}/t2/content`]: () =>
        ok({ version: 5, updatedAt: '2026-12-15T10:05:00Z', htmlBytes: 10, revision: null }),
    });
    renderPage(<CodeEditorPage />, '/builder/t2/code', '/builder/:id/code');

    const code = await screen.findByRole('textbox', { name: 'HTML code' });
    expect(code).toHaveValue('<p>Old</p>');
    const frame = screen.getByTitle('Preview of Receipt');
    expect(frame).toHaveAttribute('sandbox', '');
    fireEvent.change(code, { target: { value: '<p>New</p>' } });
    await waitFor(() => expect(frame).toHaveAttribute('srcdoc', '<p>New</p>'));
    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true), {
      timeout: 3000,
    });
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 4,
      project: null,
      mjml: null,
      html: '<p>New</p>',
      checkpoint: false,
    });
  });

  it('inserts a variable at the cursor in the code and previews the email as a contact', async () => {
    signIn({ ...ALL, perms: [...ALL.perms, 'audience.contact.view'] });
    const contact = (id: string, firstName: string | null) => ({
      id,
      email: `${id}@example.com`,
      firstName,
      lastName: null,
      phone: null,
      company: null,
      city: null,
      country: null,
      custom: {},
      tags: [],
      lists: [],
    });
    mockApi({
      [`GET ${BASE}/t2`]: () => ok({ ...DETAIL, template: CODE, html: '<p>Hello </p>' }),
      [`PUT ${BASE}/t2/content`]: () =>
        ok({ version: 5, updatedAt: '2026-12-15T10:05:00Z', htmlBytes: 10, revision: null }),
      ['GET /api/v1/audience/contacts']: () =>
        ok([contact('nobody', null), contact('ravi', 'Ravi')]),
      ['GET /api/v1/audience/contacts/nobody']: () => ok(contact('nobody', null)),
      ['GET /api/v1/audience/contacts/ravi']: () => ok(contact('ravi', 'Ravi')),
    });
    renderPage(<CodeEditorPage />, '/builder/t2/code', '/builder/:id/code');

    const code = await screen.findByRole<HTMLTextAreaElement>('textbox', { name: 'HTML code' });
    code.setSelectionRange(9, 9); // after "<p>Hello "
    fireEvent.click(screen.getByRole('button', { name: 'Insert variable' }));
    const dialog = await dialogTitled('Insert variable');
    fireEvent.change(within(dialog).getByRole('textbox', { name: /When a contact has none/ }), {
      target: { value: 'Team' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Insert' }));
    await waitFor(() => expect(code).toHaveValue('<p>Hello {{first_name | "Team"}}</p>'));

    // a contact without a first name gets the fallback; one with a name gets it
    const frame = screen.getByTitle('Preview of Receipt');
    const pick = async (label: RegExp) => {
      fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Preview as' }));
      fireEvent.click(await screen.findByText(label));
    };
    await pick(/nobody@example.com/);
    await waitFor(() => expect(frame).toHaveAttribute('srcdoc', '<p>Hello Team</p>'));
    await pick(/Ravi/);
    await waitFor(() => expect(frame).toHaveAttribute('srcdoc', '<p>Hello Ravi</p>'));
  });
});
