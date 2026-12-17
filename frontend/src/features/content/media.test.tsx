import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage, type RecordedRequest } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import { DeletedMediaPage } from './DeletedMediaPage';
import type { MediaAsset, MediaFolder } from './mediaApi';
import { MediaLibraryPage } from './MediaLibraryPage';

const BASE = '/api/v1/content/media';
const ALL = {
  ...ADMIN_CLAIMS,
  perms: ['design.media.view', 'design.media.create', 'design.media.update', 'design.media.delete'],
};
const ASSET: MediaAsset = {
  id: 'm1',
  name: 'hero.png',
  altText: null,
  contentType: 'image/png',
  sizeBytes: 250_000,
  width: 1200,
  height: 600,
  animated: false,
  resizable: true,
  url: 'https://mail.example.com/media/m1/o/abc/hero.png',
  thumbUrl: 'https://mail.example.com/media/m1/t/def/hero.png',
  resizedFrom: null,
  folderId: null,
  pinned: false,
  ownerId: 'u1',
  ownerName: 'Mia Manager',
  createdAt: '2026-12-15T09:00:00Z',
  updatedAt: '2026-12-15T09:00:00Z',
  version: 0,
};
const LOGO: MediaAsset = { ...ASSET, id: 'm2', name: 'logo.png', pinned: true, folderId: 'f1' };
const FOLDERS: MediaFolder[] = [
  {
    id: 'f1',
    name: 'Campaigns',
    parentId: null,
    depth: 1,
    images: 1,
    pinned: true,
    version: 0,
  },
  { id: 'f2', name: 'Diwali', parentId: 'f1', depth: 2, images: 0, pinned: false, version: 0 },
];
const PAGE = { page: 0, size: 24, totalElements: 1, totalPages: 1 };

function filters(r: RecordedRequest): string[] {
  return r.url.searchParams.getAll('filter');
}

/** The pinned row asks with pinned:eq:true, the main list with pinned:eq:false. */
const LIBRARY = {
  [`GET ${BASE}`]: (r: RecordedRequest) =>
    filters(r).includes('pinned:eq:true') ? ok([LOGO], PAGE) : ok([ASSET], PAGE),
  [`GET ${BASE}/usage`]: () => ok({ images: 2, bytes: 500_000 }),
  [`GET ${BASE}/folders`]: () => ok({ folders: FOLDERS, unfiled: 1 }),
};

function option(title: string): HTMLElement {
  const el = [...document.querySelectorAll(`.ant-select-item-option[title="${title}"]`)].at(-1);
  if (!el) throw new Error(`${title} not shown`);
  return el as HTMLElement;
}

/** The open dialog whose title is `title`. */
async function dialogTitled(title: string): Promise<HTMLElement> {
  return waitFor(() => {
    const d = screen
      .getAllByRole('dialog')
      .find((el) => within(el).queryAllByText(title).length > 0);
    if (!d) throw new Error(`No dialog titled ${title}`);
    return d;
  });
}

async function menuItem(name: RegExp | string): Promise<HTMLElement> {
  return screen.findByRole('menuitem', { name });
}

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('media library', () => {
  it('shows folders, pinned images and the rest, and filters by folder and type', async () => {
    signIn(ALL);
    const requests = mockApi(LIBRARY);
    renderPage(<MediaLibraryPage />, '/media');

    const pinned = await screen.findByRole('list', { name: 'Pinned images' });
    expect(within(pinned).getByRole('button', { name: 'Open logo.png' })).toBeInTheDocument();
    const rest = screen.getByRole('list', { name: 'Images' });
    expect(within(rest).getByText(/PNG · 1200×600 · 244 KB/)).toBeInTheDocument();
    expect(screen.getByText(/2 images ·/)).toBeInTheDocument();
    const pinnedFolders = screen.getByRole('list', { name: 'Pinned folders' });
    expect(within(pinnedFolders).getByText('Campaigns')).toBeInTheDocument();
    const tree = screen.getByRole('list', { name: 'All folders' });
    expect(within(tree).getByText('Diwali')).toBeInTheDocument();
    expect(within(tree).getByText('Not in a folder')).toBeInTheDocument();

    fireEvent.click(within(tree).getByText('Diwali'));
    await waitFor(() =>
      expect(requests.some((r) => filters(r).includes('folder:eq:f2'))).toBe(true),
    );
    expect(await screen.findByRole('navigation', { name: 'Folders' })).toBeInTheDocument();

    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Filter by type' }));
    await waitFor(() => option('GIF'));
    fireEvent.click(option('GIF'));
    await waitFor(() =>
      expect(
        requests.some(
          (r) => filters(r).includes('type:eq:gif') && filters(r).includes('folder:eq:f2'),
        ),
      ).toBe(true),
    );
  });

  it('searches every folder and says where each image is', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIBRARY,
      [`GET ${BASE}`]: () => ok([LOGO], PAGE),
    });
    renderPage(<MediaLibraryPage />, '/media?folder=f2&q=logo', '/media');

    const results = await screen.findByRole('list', { name: 'Search results' });
    expect(within(results).getByText('Campaigns')).toBeInTheDocument();
    expect(screen.queryByRole('list', { name: 'Pinned images' })).not.toBeInTheDocument();
    const search = requests.find((r) => r.url.searchParams.get('q') === 'logo');
    expect(search && filters(search)).toEqual([]);
  });

  it('edits alt text and makes a smaller copy', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIBRARY,
      [`PUT ${BASE}/m1`]: () => ok({ ...ASSET, altText: 'Winter sale banner', version: 1 }),
      [`POST ${BASE}/m1/resize`]: () => ({
        status: 201,
        body: { data: { ...ASSET, id: 'm3', name: 'hero-600px.png', width: 600, height: 300 } },
      }),
    });
    renderPage(<MediaLibraryPage />, '/media');

    fireEvent.click(await screen.findByRole('button', { name: 'Open hero.png' }));
    const alt = await screen.findByRole('textbox', { name: 'Alt text' });
    fireEvent.change(alt, { target: { value: 'Winter sale banner' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
        version: 0,
        name: 'hero.png',
        altText: 'Winter sale banner',
      }),
    );
    expect(screen.getByRole('textbox', { name: 'Image link' })).toHaveValue(ASSET.url);
    expect(screen.getByRole('link', { name: /Download original/ })).toHaveAttribute(
      'href',
      `${ASSET.url}?download=true`,
    );

    expect(screen.getByText('× 300 px high')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Make copy' }));
    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/resize'))?.body).toEqual({
        width: 600,
      }),
    );
    expect(await screen.findByText('hero-600px.png made.')).toBeInTheDocument();
  });

  it('pins an image, then selects images to move and delete them', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIBRARY,
      [`POST ${BASE}/pin`]: () => ok({ changed: 1 }),
      [`POST ${BASE}/move`]: () => ok({ changed: 2 }),
      [`POST ${BASE}/delete`]: () => ok({ changed: 2 }),
    });
    renderPage(<MediaLibraryPage />, '/media');

    fireEvent.click(await screen.findByRole('button', { name: 'Pin hero.png' }));
    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/pin'))?.body).toEqual({
        ids: ['m1'],
        pinned: true,
      }),
    );

    fireEvent.click(screen.getByRole('checkbox', { name: 'Select hero.png' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Select logo.png' }));
    const bar = screen.getByRole('toolbar', { name: 'Selected images' });
    expect(within(bar).getByText('2 selected')).toBeInTheDocument();

    fireEvent.click(within(bar).getByRole('button', { name: /Move to folder/ }));
    const dialog = await dialogTitled('Move 2 images');
    fireEvent.mouseDown(within(dialog).getByRole('combobox', { name: 'Folder' }));
    await waitFor(() => option('Campaigns › Diwali'));
    fireEvent.click(option('Campaigns › Diwali'));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Move' }));
    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/move'))?.body).toEqual({
        ids: ['m1', 'm2'],
        folderId: 'f2',
      }),
    );
    expect(await screen.findByText('2 images moved to Campaigns › Diwali.')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('checkbox', { name: 'Select hero.png' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Select logo.png' }));
    fireEvent.click(
      within(screen.getByRole('toolbar', { name: 'Selected images' })).getByRole('button', {
        name: /Delete/,
      }),
    );
    const confirm = await dialogTitled('Delete 2 images?');
    fireEvent.click(within(confirm).getByRole('button', { name: 'Delete' }));
    await waitFor(() =>
      expect(requests.find((r) => r.url.pathname.endsWith('/delete'))?.body).toEqual({
        ids: ['m1', 'm2'],
      }),
    );
  });

  it('creates, pins and deletes folders, saying where the contents go', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIBRARY,
      [`POST ${BASE}/folders`]: () => ({
        status: 201,
        body: { data: { ...FOLDERS[1], id: 'f3', name: 'Logos', parentId: null, depth: 1 } },
      }),
      [`PUT ${BASE}/folders/f2/pin`]: () => ({ status: 204 }),
      [`DELETE ${BASE}/folders/f1`]: () => ok({ images: 1, folders: 1 }),
    });
    renderPage(<MediaLibraryPage />, '/media');

    fireEvent.click(await screen.findByRole('button', { name: 'New folder' }));
    const dialog = await dialogTitled('New folder');
    expect(within(dialog).getByText('Inside the top level.')).toBeInTheDocument();
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Folder name' }), {
      target: { value: 'Logos' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create' }));
    await waitFor(() =>
      expect(
        requests.find((r) => r.method === 'POST' && r.url.pathname.endsWith('/folders'))?.body,
      ).toEqual({
        name: 'Logos',
        parentId: null,
      }),
    );

    const tree = screen.getByRole('list', { name: 'All folders' });
    fireEvent.click(within(tree).getByRole('button', { name: 'Actions for folder Diwali' }));
    fireEvent.click(await menuItem(/Pin to top/));
    await waitFor(() =>
      expect(requests.some((r) => r.method === 'PUT' && r.url.pathname.endsWith('/f2/pin'))).toBe(
        true,
      ),
    );

    fireEvent.click(within(tree).getByRole('button', { name: 'Actions for folder Campaigns' }));
    fireEvent.click(await menuItem(/Delete folder/));
    const confirm = await dialogTitled('Delete the folder Campaigns?');
    expect(
      within(confirm).getByText(
        'Its 1 image and 1 folder move to the top level. No image is deleted.',
      ),
    ).toBeInTheDocument();
    fireEvent.click(within(confirm).getByRole('button', { name: 'Delete folder' }));
    await waitFor(() =>
      expect(
        requests.some((r) => r.method === 'DELETE' && r.url.pathname.endsWith('/folders/f1')),
      ).toBe(true),
    );
  });

  it('uploads into the open folder; files are checked first and refusals listed', async () => {
    signIn(ALL);
    const requests = mockApi({
      ...LIBRARY,
      [`POST ${BASE}`]: () =>
        ok({
          uploaded: [{ ...ASSET, id: 'm3', name: 'logo.png' }],
          rejected: [
            {
              fileName: 'broken.jpg',
              code: 'UNREADABLE_IMAGE',
              message: 'The image could not be read',
            },
          ],
        }),
    });
    renderPage(<MediaLibraryPage />, '/media?folder=f2', '/media');

    fireEvent.click(await screen.findByRole('button', { name: /Upload$/ }));
    const dialog = await dialogTitled('Upload images to Campaigns › Diwali');
    const input = dialog.querySelector('input[type="file"]') as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [
          new File(['png'], 'logo.png', { type: 'image/png' }),
          new File(['jpg'], 'broken.jpg', { type: 'image/jpeg' }),
          new File(['<svg/>'], 'icon.svg', { type: 'image/svg+xml' }),
        ],
      },
    });
    expect(
      await within(dialog).findByText(/icon.svg: Only JPG, PNG, GIF and WebP/),
    ).toBeInTheDocument();
    fireEvent.click(await within(dialog).findByRole('button', { name: 'Upload 2 images' }));

    expect(
      await within(dialog).findByText('broken.jpg: The image could not be read'),
    ).toBeInTheDocument();
    const sent = requests.find((r) => r.method === 'POST');
    expect(sent?.url.searchParams.get('folderId')).toBe('f2');
    expect(((sent?.body as FormData).getAll('files') as File[]).map((f) => f.name)).toEqual([
      'logo.png',
      'broken.jpg',
    ]);
    expect(await screen.findByText('1 image uploaded.')).toBeInTheDocument();
  });

  it('lets viewers look, pin and open, but not change', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['design.media.view'] });
    mockApi(LIBRARY);
    renderPage(<MediaLibraryPage />, '/media');

    fireEvent.click(await screen.findByRole('button', { name: 'Open hero.png' }));
    expect(await screen.findByRole('textbox', { name: 'Alt text' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Make copy' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Move to folder/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Deleted/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Upload/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'New folder' })).not.toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: /^Pin |^Unpin / }).length).toBeGreaterThan(0);
  });

  it('switches to the list view and remembers it', async () => {
    signIn(ALL);
    mockApi(LIBRARY);
    renderPage(<MediaLibraryPage />, '/media');

    await screen.findByRole('button', { name: 'Open hero.png' });
    fireEvent.click(screen.getByTitle('List'));
    expect((await screen.findAllByRole('columnheader', { name: 'Folder' })).length).toBeGreaterThan(
      0,
    );
    expect(screen.getAllByText('Campaigns').length).toBeGreaterThan(0);
    expect(localStorage.getItem('mailpilot.media.view')).toBe('list');
  });

  it('restores a deleted image', async () => {
    signIn(ALL);
    let restored = false;
    const requests = mockApi({
      [`GET ${BASE}/deleted`]: () =>
        ok(
          restored
            ? []
            : [
                {
                  id: 'm1',
                  name: 'hero.png',
                  thumbUrl: ASSET.thumbUrl,
                  deletedAt: '2026-12-14T09:00:00Z',
                  removedForGoodAt: '2027-01-13T09:00:00Z',
                },
              ],
          { page: 0, size: 20, totalElements: restored ? 0 : 1, totalPages: 1 },
        ),
      [`POST ${BASE}/m1/restore`]: () => {
        restored = true;
        return ok(ASSET);
      },
    });
    renderPage(<DeletedMediaPage />, '/media/deleted');

    fireEvent.click(await screen.findByRole('button', { name: 'Restore hero.png' }));
    expect(await screen.findByText('hero.png is back in the library.')).toBeInTheDocument();
    expect(requests.some((r) => r.url.pathname.endsWith('/restore'))).toBe(true);
    expect(await screen.findByText('No deleted images.')).toBeInTheDocument();
  });
});
