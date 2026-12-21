import {
  AppstoreOutlined,
  BarsOutlined,
  DeleteOutlined,
  FolderAddOutlined,
  FolderOutlined,
  PushpinOutlined,
  ReloadOutlined,
  SearchOutlined,
  UploadOutlined,
  CloudOutlined,
  InboxOutlined,
  PictureOutlined,
} from '@ant-design/icons';
import {
  Breadcrumb,
  Button,
  Card,
  Flex,
  Input,
  Modal,
  Pagination,
  Segmented,
  Select,
  Spin,
  Tooltip,
  Typography,
  theme,
  Col,
  Row,
} from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { copyText } from '@/shared/copyText';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { PageHeader } from '@/shared/ui/PageHeader';
import { StatCard } from '@/shared/ui/StatCard';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { MediaDrawer, UploadDialog } from './MediaDialogs';
import { FolderNameDialog, MoveDialog, RenameImageDialog } from './MediaFolderDialogs';
import { MediaFolderPanel } from './MediaFolderPanel';
import { MediaGrid, MediaList, type ItemActions } from './MediaItems';
import {
  formatBytes,
  MEDIA_MAX_BULK,
  MEDIA_PERMS,
  MEDIA_SORTS,
  MEDIA_TYPE_LABELS,
  mediaApi,
  type FolderScope,
  type MediaAsset,
  type MediaFolder,
  type MediaSort,
  type MediaType,
} from './mediaApi';
import { folderLabel, folderPath, scopeLabel } from './mediaFolders';

const PAGE_SIZE = 24;
const TYPES = Object.keys(MEDIA_TYPE_LABELS) as MediaType[];
const VIEW_KEY = 'mailpilot.media.view';
type View = 'grid' | 'list';

function errorText(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback;
}

/**
 * Images for emails, in folders: upload, search every folder, pin images and folders for yourself, select
 * several to move, pin or delete, drag images onto a folder, open one to edit its alt text or copy its link.
 */
export function MediaLibraryPage() {
  const { token } = theme.useToken();
  const { hasPermission } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [modal, modalHolder] = Modal.useModal();
  const [params, setParams] = useSearchParams();
  const sortParam = params.get('sort') as MediaSort | null;
  const typeParam = params.get('type') as MediaType | null;
  const scope: FolderScope = params.get('folder') ?? 'all';
  const q = params.get('q') ?? undefined;
  const type = typeParam && TYPES.includes(typeParam) ? typeParam : undefined;
  const sort = MEDIA_SORTS.some((s) => s.value === sortParam)
    ? (sortParam as MediaSort)
    : 'createdAt,desc';
  const page = Math.max(0, Number(params.get('page') ?? '1') - 1) || 0;
  // a search looks in every folder; otherwise pinned images get their own row at the top
  const searching = Boolean(q);
  const query = {
    page,
    size: PAGE_SIZE,
    sort,
    q,
    type,
    folder: searching ? 'all' : scope,
    pinned: searching ? undefined : false,
  };

  const [search, setSearch] = useState(q ?? '');
  const debounced = useDebouncedValue(search.trim());
  const [view, setView] = useState<View>(() =>
    localStorage.getItem(VIEW_KEY) === 'list' ? 'list' : 'grid',
  );
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [uploading, setUploading] = useState(false);
  const [open, setOpen] = useState<MediaAsset | null>(null);
  const [folderDialog, setFolderDialog] = useState<{
    folder?: MediaFolder;
    parent?: MediaFolder | null;
  } | null>(null);
  const [moving, setMoving] = useState<{ ids: string[]; current?: string | null } | null>(null);
  const [renaming, setRenaming] = useState<MediaAsset | null>(null);

  const update = (changes: Record<string, string | number | undefined>, resetPage = true) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) {
      if (v === undefined || v === '') next.delete(k);
      else next.set(k, String(v));
    }
    if (resetPage) next.delete('page');
    setParams(next, { replace: true });
  };
  useEffect(() => {
    if (debounced !== (q ?? '')) update({ q: debounced || undefined });
    // run for a new debounced search text only; `update` and `query` are new on every render
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced]);
  useEffect(() => setSelected(new Set()), [scope, page, q, type]);

  const list = useApiQuery(`media:${JSON.stringify(query)}`, (signal) =>
    mediaApi.list(query, signal),
  );
  const pinnedQuery = { page: 0, size: 100, sort, type, folder: scope, pinned: true };
  const pinned = useApiQuery(
    searching ? null : `media-pinned:${JSON.stringify(pinnedQuery)}`,
    (signal) => mediaApi.list(pinnedQuery, signal),
  );
  const tree = useApiQuery('media-folders', (signal) => mediaApi.folders(signal));
  const usage = useApiQuery('media-usage', (signal) => mediaApi.usage(signal));
  const folders = useMemo(() => tree.data?.folders ?? [], [tree.data]);

  const refresh = () => {
    list.reload();
    pinned.reload();
    tree.reload();
    usage.reload();
  };

  const canCreate = hasPermission(MEDIA_PERMS.create);
  const canUpdate = hasPermission(MEDIA_PERMS.update);
  const canDelete = hasPermission(MEDIA_PERMS.delete);
  const total = list.meta?.totalElements ?? 0;
  const items = list.data ?? [];
  const pinnedItems = searching ? [] : (pinned.data ?? []);
  const currentFolder = folders.find((f) => f.id === scope) ?? null;
  const uploadTarget = currentFolder?.id ?? null;
  const scopeName = scopeLabel(folders, scope);

  // ---- actions

  const select = (id: string, on: boolean) =>
    setSelected((now) => {
      const next = new Set(now);
      if (on) {
        if (next.size >= MEDIA_MAX_BULK) return now;
        next.add(id);
      } else next.delete(id);
      return next;
    });

  const togglePin = async (a: MediaAsset) => {
    try {
      await mediaApi.pin([a.id], !a.pinned);
      toast.success(a.pinned ? `${a.name} unpinned.` : `${a.name} pinned to the top.`);
      if (open?.id === a.id) setOpen({ ...a, pinned: !a.pinned });
      list.reload();
      pinned.reload();
    } catch (err) {
      toast.error(errorText(err, 'Could not change the pin.'));
    }
  };

  const pinSelected = async (pin: boolean) => {
    const ids = [...selected];
    try {
      await mediaApi.pin(ids, pin);
      toast.success(
        `${ids.length} ${ids.length === 1 ? 'image' : 'images'} ${pin ? 'pinned' : 'unpinned'}.`,
      );
      setSelected(new Set());
      list.reload();
      pinned.reload();
    } catch (err) {
      toast.error(errorText(err, 'Could not change the pins.'));
    }
  };

  const copyLink = async (a: MediaAsset) => {
    try {
      await copyText(a.url);
      toast.success('Link copied.');
    } catch {
      toast.error('Could not copy; open the image and copy its link.');
    }
  };

  const deleteImages = (ids: string[], name?: string) => {
    void modal.confirm({
      title: ids.length === 1 ? `Delete ${name ?? 'this image'}?` : `Delete ${ids.length} images?`,
      content:
        'Emails already sent still show them for 30 days, and they can be restored until then.',
      okText: 'Delete',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          if (ids.length === 1 && ids[0]) await mediaApi.remove(ids[0]);
          else await mediaApi.removeMany(ids);
          toast.success(
            ids.length === 1
              ? `${name ?? 'Image'} deleted. It can be restored for 30 days.`
              : `${ids.length} images deleted. They can be restored for 30 days.`,
          );
          setSelected(new Set());
          if (open && ids.includes(open.id)) setOpen(null);
          refresh();
        } catch (err) {
          toast.error(errorText(err, 'Could not delete.'));
        }
      },
    });
  };

  const dropOn = async (ids: string[], folderId: string | null) => {
    try {
      const r = await mediaApi.move(ids, folderId);
      const n = r.data.changed;
      toast.success(
        n === 0
          ? `Already in ${folderLabel(folders, folderId)}.`
          : `${n} ${n === 1 ? 'image' : 'images'} moved to ${folderLabel(folders, folderId)}.`,
      );
      setSelected(new Set());
      refresh();
    } catch (err) {
      toast.error(errorText(err, 'Could not move the images.'));
    }
  };

  const togglePinFolder = async (f: MediaFolder) => {
    try {
      if (f.pinned) await mediaApi.unpinFolder(f.id);
      else await mediaApi.pinFolder(f.id);
      toast.success(f.pinned ? `${f.name} unpinned.` : `${f.name} pinned to the top.`);
      tree.reload();
    } catch (err) {
      toast.error(errorText(err, 'Could not change the pin.'));
    }
  };

  const deleteFolder = (f: MediaFolder) => {
    const parent = f.parentId ? folderLabel(folders, f.parentId) : 'the top level';
    const inner = folders.filter((c) => c.parentId === f.id).length;
    const parts = [
      f.images ? `${f.images} ${f.images === 1 ? 'image' : 'images'}` : null,
      inner ? `${inner} ${inner === 1 ? 'folder' : 'folders'}` : null,
    ].filter(Boolean);
    void modal.confirm({
      title: `Delete the folder ${f.name}?`,
      content: parts.length
        ? `Its ${parts.join(' and ')} move to ${parent}. No image is deleted.`
        : 'The folder is empty. No image is deleted.',
      okText: 'Delete folder',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          await mediaApi.deleteFolder(f.id);
          toast.success(`Folder ${f.name} deleted.`);
          if (folderPath(folders, scope).some((p) => p.id === f.id)) {
            update({ folder: f.parentId ?? undefined });
          }
          refresh();
        } catch (err) {
          toast.error(errorText(err, 'Could not delete the folder.'));
        }
      },
    });
  };

  const x: ItemActions = {
    canUpdate,
    canDelete,
    selected,
    onSelect: select,
    onOpen: setOpen,
    onRename: setRenaming,
    onMove: (ids, current) => setMoving({ ids, current }),
    onTogglePin: (a) => void togglePin(a),
    onCopyLink: (a) => void copyLink(a),
    onDelete: (a) => deleteImages([a.id], a.name),
    folderOf: searching ? (a) => folderLabel(folders, a.folderId) : undefined,
  };

  const filtered = Boolean(q || type);
  const path = folderPath(folders, scope === 'all' || scope === 'none' ? null : scope);
  const show = (rows: MediaAsset[], label: string) =>
    view === 'grid' ? (
      <MediaGrid items={rows} x={x} label={label} />
    ) : (
      <MediaList
        items={rows}
        x={x}
        label={label}
        folderName={(a) => folderLabel(folders, a.folderId)}
      />
    );

  return (
    <>
      {modalHolder}
      <PageHeader
        title="Media library"
        subtitle="Images for your emails, in folders. Each image has a lasting link that emails load it from; moving it to another folder does not change the link."
        extra={
          <Flex gap={8} wrap>
            {canDelete && (
              <Button icon={<DeleteOutlined />} onClick={() => navigate('/media/deleted')}>
                Deleted
              </Button>
            )}
            {canCreate && (
              <Button
                icon={<FolderAddOutlined />}
                onClick={() =>
                  setFolderDialog({
                    parent: currentFolder && currentFolder.depth < 3 ? currentFolder : null,
                  })
                }
              >
                New folder
              </Button>
            )}
            {canCreate && (
              <Button type="primary" icon={<UploadOutlined />} onClick={() => setUploading(true)}>
                Upload
              </Button>
            )}
          </Flex>
        }
      />
      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} xl={6}>
          <StatCard
            label="Images"
            value={usage.data ? usage.data.images.toLocaleString() : '–'}
            hint="In every folder"
            icon={<PictureOutlined />}
            tone="blue"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Storage used"
            value={usage.data ? formatBytes(usage.data.bytes) : '–'}
            hint="Originals and their sizes"
            icon={<CloudOutlined />}
            tone="purple"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Folders"
            value={tree.data ? folders.length : '–'}
            hint="Up to three levels deep"
            icon={<FolderOutlined />}
            tone="gold"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Not in a folder"
            value={tree.data ? tree.data.unfiled : '–'}
            hint="Drag images onto a folder to file them"
            icon={<InboxOutlined />}
            tone="cyan"
          />
        </Col>
      </Row>
      <Card styles={{ body: { padding: 0 } }}>
        <Flex wrap>
          <div
            style={{
              flex: '1 1 220px',
              maxWidth: 280,
              minWidth: 220,
              padding: 12,
              borderRight: `1px solid ${token.colorBorderSecondary}`,
              background: token.colorFillQuaternary,
              borderRadius: `${token.borderRadiusLG}px 0 0 ${token.borderRadiusLG}px`,
            }}
          >
            {tree.error && !tree.data ? (
              <ErrorState error={tree.error} onRetry={tree.reload} />
            ) : (
              <MediaFolderPanel
                folders={folders}
                unfiled={tree.data?.unfiled ?? 0}
                total={usage.data?.images}
                scope={scope}
                onScope={(s) => {
                  setSearch('');
                  update({ folder: s === 'all' ? undefined : s, q: undefined });
                }}
                actions={{
                  canCreate,
                  canUpdate,
                  canDelete,
                  onNew: (parent) => setFolderDialog({ parent }),
                  onRename: (folder) => setFolderDialog({ folder }),
                  onDelete: deleteFolder,
                  onTogglePin: (f) => void togglePinFolder(f),
                  onDrop: (ids, folderId) => void dropOn(ids, folderId),
                }}
              />
            )}
          </div>

          <div style={{ flex: '999 1 480px', minWidth: 0 }}>
            <Flex
              gap={12}
              wrap
              align="center"
              role="search"
              style={{ padding: 16, borderBottom: `1px solid ${token.colorBorderSecondary}` }}
            >
              <Input
                allowClear
                prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
                placeholder="Search all folders"
                aria-label="Search images"
                value={search}
                maxLength={100}
                onChange={(e) => setSearch(e.target.value)}
                style={{ width: 240, maxWidth: '100%' }}
              />
              <Select<MediaType>
                allowClear
                placeholder="Any type"
                aria-label="Filter by type"
                style={{ width: 130 }}
                value={type}
                options={TYPES.map((t) => ({ value: t, label: MEDIA_TYPE_LABELS[t] }))}
                onChange={(t) => update({ type: t })}
              />
              <Select<MediaSort>
                aria-label="Sort"
                style={{ width: 150 }}
                value={sort}
                options={MEDIA_SORTS}
                onChange={(s) => update({ sort: s === 'createdAt,desc' ? undefined : s })}
              />
              <div style={{ flex: 1 }} />
              {usage.data && (
                <Typography.Text type="secondary" className="tabular" aria-live="polite">
                  {usage.data.images.toLocaleString()}{' '}
                  {usage.data.images === 1 ? 'image' : 'images'} · {formatBytes(usage.data.bytes)}
                </Typography.Text>
              )}
              <Segmented<View>
                aria-label="View"
                value={view}
                onChange={(v) => {
                  setView(v);
                  localStorage.setItem(VIEW_KEY, v);
                }}
                options={[
                  { value: 'grid', icon: <AppstoreOutlined />, title: 'Grid' },
                  { value: 'list', icon: <BarsOutlined />, title: 'List' },
                ]}
              />
              <Tooltip title="Refresh">
                <Button
                  aria-label="Refresh"
                  icon={<ReloadOutlined />}
                  onClick={refresh}
                  loading={list.isRefreshing}
                />
              </Tooltip>
            </Flex>

            {selected.size > 0 && (
              <Flex
                gap={8}
                wrap
                align="center"
                role="toolbar"
                aria-label="Selected images"
                style={{
                  padding: '8px 16px',
                  background: token.colorPrimaryBg,
                  borderBottom: `1px solid ${token.colorBorderSecondary}`,
                }}
              >
                <Typography.Text strong>{selected.size} selected</Typography.Text>
                {canUpdate && (
                  <Button
                    size="small"
                    icon={<FolderOutlined />}
                    onClick={() => setMoving({ ids: [...selected] })}
                  >
                    Move to folder
                  </Button>
                )}
                <Button
                  size="small"
                  icon={<PushpinOutlined />}
                  onClick={() => void pinSelected(true)}
                >
                  Pin
                </Button>
                <Button size="small" onClick={() => void pinSelected(false)}>
                  Unpin
                </Button>
                {canDelete && (
                  <Button
                    size="small"
                    danger
                    icon={<DeleteOutlined />}
                    onClick={() => deleteImages([...selected])}
                  >
                    Delete
                  </Button>
                )}
                <Button size="small" type="link" onClick={() => setSelected(new Set())}>
                  Clear
                </Button>
              </Flex>
            )}

            <div style={{ padding: 16 }}>
              <Breadcrumb
                style={{ marginBottom: 12 }}
                items={
                  searching
                    ? [{ title: `Results in all folders for “${q}”` }]
                    : [
                        {
                          title:
                            scope === 'all' ? (
                              'All images'
                            ) : (
                              <a onClick={() => update({ folder: undefined })}>All images</a>
                            ),
                        },
                        ...(scope === 'none' ? [{ title: 'Not in a folder' }] : []),
                        ...path.map((f, i) => ({
                          title:
                            i === path.length - 1 ? (
                              f.name
                            ) : (
                              <a onClick={() => update({ folder: f.id })}>{f.name}</a>
                            ),
                        })),
                      ]
                }
              />

              {pinnedItems.length > 0 && (
                <section aria-label="Pinned images" style={{ marginBottom: 20 }}>
                  <Typography.Title level={5} style={{ marginTop: 0 }}>
                    Pinned
                  </Typography.Title>
                  {show(pinnedItems, 'Pinned images')}
                </section>
              )}

              <section aria-label={searching ? 'Search results' : scopeName}>
                {pinnedItems.length > 0 && items.length > 0 && (
                  <Typography.Title level={5}>
                    {scope === 'all' ? 'All images' : `In ${scopeName}`}
                  </Typography.Title>
                )}
                {list.error && !list.data ? (
                  <ErrorState error={list.error} onRetry={list.reload} />
                ) : list.isLoading ? (
                  <Flex justify="center" style={{ padding: 48 }}>
                    <Spin />
                  </Flex>
                ) : items.length === 0 ? (
                  pinnedItems.length > 0 ? null : (
                    <EmptyState
                      title={
                        filtered
                          ? 'No images match.'
                          : scope === 'all'
                            ? 'No images yet.'
                            : 'This folder is empty.'
                      }
                    >
                      {!filtered && canCreate && (
                        <Button type="primary" onClick={() => setUploading(true)}>
                          {scope === 'all' ? 'Upload the first images' : 'Upload images here'}
                        </Button>
                      )}
                    </EmptyState>
                  )
                ) : (
                  show(items, searching ? 'Search results' : 'Images')
                )}
              </section>
              {total > PAGE_SIZE && (
                <Flex justify="flex-end" style={{ marginTop: 16 }}>
                  <Pagination
                    current={page + 1}
                    pageSize={PAGE_SIZE}
                    total={total}
                    showSizeChanger={false}
                    onChange={(p) => update({ page: p > 1 ? p : undefined }, false)}
                  />
                </Flex>
              )}
            </div>
          </div>
        </Flex>
      </Card>

      {uploading && (
        <UploadDialog
          folderId={uploadTarget}
          folderName={uploadTarget ? folderLabel(folders, uploadTarget) : null}
          onClose={() => setUploading(false)}
          onDone={refresh}
        />
      )}
      {open && (
        <MediaDrawer
          key={open.id}
          asset={open}
          folderName={folderLabel(folders, open.folderId)}
          onClose={() => setOpen(null)}
          onTogglePin={() => void togglePin(open)}
          onMove={() => setMoving({ ids: [open.id], current: open.folderId })}
          onChanged={(a) => {
            setOpen(a);
            list.reload();
            pinned.reload();
          }}
          onCopied={(a) => {
            setOpen(a);
            refresh();
          }}
          onDeleted={() => {
            setOpen(null);
            refresh();
          }}
        />
      )}
      {folderDialog && (
        <FolderNameDialog
          folder={folderDialog.folder}
          parent={folderDialog.parent}
          folders={folders}
          onClose={() => setFolderDialog(null)}
          onDone={() => {
            setFolderDialog(null);
            tree.reload();
          }}
        />
      )}
      {moving && (
        <MoveDialog
          ids={moving.ids}
          current={moving.current}
          folders={folders}
          onClose={() => setMoving(null)}
          onDone={() => {
            setMoving(null);
            setSelected(new Set());
            if (open && moving.ids.includes(open.id)) setOpen(null);
            refresh();
          }}
        />
      )}
      {renaming && (
        <RenameImageDialog
          asset={renaming}
          onClose={() => setRenaming(null)}
          onDone={() => {
            setRenaming(null);
            list.reload();
            pinned.reload();
          }}
        />
      )}
    </>
  );
}
