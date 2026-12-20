import {
  AppstoreOutlined,
  BarsOutlined,
  CodeOutlined,
  CopyOutlined,
  DeleteOutlined,
  EditOutlined,
  EyeOutlined,
  FormOutlined,
  LayoutOutlined,
  LockOutlined,
  MoreOutlined,
  ReloadOutlined,
  SearchOutlined,
  SettingOutlined,
  TagOutlined,
  TeamOutlined,
  BgColorsOutlined,
  FileTextOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Dropdown,
  Flex,
  Input,
  Modal,
  Pagination,
  Segmented,
  Select,
  Spin,
  Table,
  Tabs,
  Tag,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { OwnerPill } from '@/shared/ui/PersonCell';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { formatBytes } from './mediaApi';
import { categoryIdFor } from './starterDesigns';
import { CodeYourOwnDialog, PreviewModal, TemplateNameDialog } from './TemplateDialogs';
import {
  CategoriesDialog,
  CategoryField,
  MoveToCategoryDialog,
  StarButton,
  StarterDesigns,
  TemplateBadges,
} from './TemplateFiling';
import { TemplateThumbnail } from './TemplateThumbnail';
import {
  categoriesApi,
  EDITOR_LABELS,
  editorPath,
  MAX_CATEGORIES,
  NO_CATEGORY,
  TEMPLATE_PERMS,
  TEMPLATE_SCOPES,
  TEMPLATE_SORTS,
  templatesApi,
  type TemplateCategory,
  type TemplateEditor,
  type TemplateScope,
  type TemplateSort,
  type TemplateSummary,
} from './templateApi';

const PAGE_SIZE = 20;
const VIEW_KEY = 'mailpilot.templates.view';
type View = 'list' | 'grid';
type PageTab = 'templates' | 'starters';
const SUPER_ADMIN = 'SUPER_ADMIN';

/**
 * "Create from scratch" and "Code your own", shared by the templates and builder pages; both ask for a
 * name, and "from scratch" for a category too.
 */
export function CreateTemplateButtons({ category }: { category?: string | null }) {
  const navigate = useNavigate();
  const [dialog, setDialog] = useState<'scratch' | 'code' | null>(null);
  const [categories, setCategories] = useState<TemplateCategory[]>([]);
  const [categoryId, setCategoryId] = useState<string | null>(null);

  const openScratch = () => {
    setCategoryId(category && category !== NO_CATEGORY ? category : null);
    setDialog('scratch');
    categoriesApi
      .list()
      .then((r) => setCategories(r.data))
      .catch(() => setCategories([]));
  };

  return (
    <Flex gap={8} wrap>
      <Button icon={<CodeOutlined />} onClick={() => setDialog('code')}>
        Code your own
      </Button>
      <Button type="primary" icon={<LayoutOutlined />} onClick={openScratch}>
        Create from scratch
      </Button>
      {dialog === 'scratch' && (
        <TemplateNameDialog
          title="Create from scratch"
          okText="Create"
          onClose={() => setDialog(null)}
          onSubmit={async (name) => {
            const r = await templatesApi.createFrom({ editor: 'BUILDER', name, categoryId });
            navigate(editorPath(r.data.template));
          }}
        >
          <CategoryField categories={categories} value={categoryId} onChange={setCategoryId} />
        </TemplateNameDialog>
      )}
      {dialog === 'code' && (
        <CodeYourOwnDialog
          onClose={() => setDialog(null)}
          onCreate={async (html, name) => {
            const r = await templatesApi.create('CODE', name, html);
            navigate(editorPath(r.data.template));
          }}
        />
      )}
    </Flex>
  );
}

function KindTag({ editor }: { editor: TemplateEditor }) {
  return (
    <Tag
      variant="filled"
      color={editor === 'CODE' ? 'purple' : 'geekblue'}
      icon={editor === 'CODE' ? <CodeOutlined /> : <LayoutOutlined />}
    >
      {EDITOR_LABELS[editor]}
    </Tag>
  );
}

/**
 * Saved email templates: search, quick filters (all, mine, shared, favorites), categories, kind; preview,
 * edit, rename, duplicate, move, share, star, delete. A second tab holds MailPilot's starter designs.
 */
export function TemplatesPage() {
  const { token } = theme.useToken();
  const { hasPermission, user } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [modal, modalHolder] = Modal.useModal();
  const [params, setParams] = useSearchParams();
  const sortParam = params.get('sort') as TemplateSort | null;
  const editorParam = params.get('editor');
  const scopeParam = params.get('scope') as TemplateScope | null;
  const tab: PageTab = params.get('tab') === 'starters' ? 'starters' : 'templates';
  const query = {
    page: Math.max(0, Number(params.get('page') ?? '1') - 1) || 0,
    size: PAGE_SIZE,
    sort: TEMPLATE_SORTS.some((s) => s.value === sortParam)
      ? (sortParam as TemplateSort)
      : ('updatedAt,desc' as TemplateSort),
    q: params.get('q') ?? undefined,
    editor:
      editorParam === 'BUILDER' || editorParam === 'CODE'
        ? (editorParam as TemplateEditor)
        : undefined,
    scope: TEMPLATE_SCOPES.some((s) => s.value === scopeParam)
      ? (scopeParam as TemplateScope)
      : ('all' as TemplateScope),
    category: params.get('category') ?? undefined,
  };
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());
  const [preview, setPreview] = useState<{ name: string; html: string | null } | null>(null);
  const [renaming, setRenaming] = useState<TemplateSummary | null>(null);
  const [moving, setMoving] = useState<TemplateSummary | null>(null);
  const [managing, setManaging] = useState(false);
  const [view, setView] = useState<View>(() =>
    localStorage.getItem(VIEW_KEY) === 'grid' ? 'grid' : 'list',
  );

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
    if (debounced !== (query.q ?? '')) update({ q: debounced || undefined });
    // run for a new debounced search text only; `update` and `query` are new on every render
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced]);

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    tab === 'templates' ? `templates:${JSON.stringify(query)}` : null,
    (s) => templatesApi.list(query, s),
  );
  const categoryQuery = useApiQuery('template-categories', (s) => categoriesApi.list(s));
  const categories = categoryQuery.data ?? [];
  const reloadAll = () => {
    reload();
    categoryQuery.reload();
  };

  const canCreate = hasPermission(TEMPLATE_PERMS.create);
  const canEdit = hasPermission(TEMPLATE_PERMS.update);
  const canDelete = hasPermission(TEMPLATE_PERMS.delete);
  const total = meta?.totalElements ?? 0;
  const filtered = Boolean(query.q || query.editor || query.category || query.scope !== 'all');
  const isSuperAdmin = user?.roles.includes(SUPER_ADMIN) ?? false;
  const maySetSharing = (t: TemplateSummary) => canEdit && (isSuperAdmin || t.ownerId === user?.id);

  const setSharing = async (t: TemplateSummary, shared: boolean) => {
    try {
      await templatesApi.setShared(t.id, shared);
      toast.success(
        shared ? `${t.name} is shared with your team.` : `Only you can see ${t.name} now.`,
      );
      reloadAll();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not change who sees it.');
    }
  };

  const startFromDesign = async (
    design: { category: string | null; mjml: string },
    name: string,
    html: string,
  ) => {
    const categoryId = await categoryIdFor(design.category, categories, canEdit);
    const r = await templatesApi.createFrom({
      editor: 'BUILDER',
      name,
      mjml: design.mjml,
      html,
      categoryId,
    });
    navigate(editorPath(r.data.template));
  };
  const rows = data ?? [];

  const showPreview = async (t: TemplateSummary) => {
    setPreview({ name: t.name, html: null });
    try {
      const d = await templatesApi.html(t.id);
      setPreview({ name: t.name, html: d.data.html });
    } catch (err) {
      setPreview(null);
      toast.error(err instanceof ApiError ? err.message : 'Could not load the preview.');
    }
  };

  const duplicate = async (t: TemplateSummary) => {
    try {
      const r = await templatesApi.copy(t.id);
      toast.success(`${r.data.template.name} created.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not duplicate the template.');
    }
  };

  const remove = (t: TemplateSummary) => {
    void modal.confirm({
      title: `Delete ${t.name}?`,
      content: 'The template and its earlier versions are deleted for good.',
      okText: 'Delete',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          await templatesApi.remove(t.id);
          toast.success(`${t.name} deleted.`);
          reload();
        } catch (err) {
          toast.error(err instanceof ApiError ? err.message : 'Could not delete the template.');
        }
      },
    });
  };

  const menuFor = (t: TemplateSummary): MenuProps['items'] => [
    ...(canEdit
      ? [
          {
            key: 'edit',
            icon: <EditOutlined />,
            label: 'Edit',
            onClick: () => navigate(editorPath(t)),
          },
          {
            key: 'rename',
            icon: <FormOutlined />,
            label: 'Rename',
            onClick: () => setRenaming(t),
          },
          {
            key: 'move',
            icon: <TagOutlined />,
            label: 'Move to category',
            onClick: () => setMoving(t),
          },
        ]
      : []),
    ...(maySetSharing(t)
      ? [
          t.shared
            ? {
                key: 'private',
                icon: <LockOutlined />,
                label: 'Make private (only me)',
                onClick: () => void setSharing(t, false),
              }
            : {
                key: 'share',
                icon: <TeamOutlined />,
                label: 'Share with team',
                onClick: () => void setSharing(t, true),
              },
        ]
      : []),
    ...(canCreate
      ? [
          {
            key: 'duplicate',
            icon: <CopyOutlined />,
            label: 'Duplicate',
            onClick: () => void duplicate(t),
          },
        ]
      : []),
    {
      key: 'preview',
      icon: <EyeOutlined />,
      label: 'Preview',
      onClick: () => void showPreview(t),
    },
    ...(canDelete
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete',
            onClick: () => remove(t),
          },
        ]
      : []),
  ];

  const actions = (t: TemplateSummary) => (
    <Flex gap={4} justify="flex-end">
      {canEdit && (
        <Button size="small" icon={<EditOutlined />} onClick={() => navigate(editorPath(t))}>
          Edit
        </Button>
      )}
      <Dropdown trigger={['click']} menu={{ items: menuFor(t) }}>
        <Button size="small" icon={<MoreOutlined />} aria-label={`More for ${t.name}`} />
      </Dropdown>
    </Flex>
  );

  const title = (t: TemplateSummary) =>
    canEdit ? (
      <Link to={editorPath(t)} style={{ fontWeight: 600 }}>
        {t.name}
      </Link>
    ) : (
      <Typography.Text strong>{t.name}</Typography.Text>
    );

  const star = (t: TemplateSummary) => <StarButton template={t} onChanged={() => reload()} />;

  const edited = (t: TemplateSummary) => (
    <Typography.Text type="secondary" style={{ fontSize: 13 }}>
      Edited {formatDateTime(t.updatedAt)} by {t.updatedByName}
    </Typography.Text>
  );

  const empty = isLoading ? (
    <div style={{ height: 160 }} />
  ) : (
    <EmptyState title={filtered ? 'No templates match.' : 'No templates yet.'}>
      {!filtered && canCreate && <CreateTemplateButtons />}
      {query.scope === 'favorites' && !query.q && (
        <Typography.Text type="secondary">
          Star templates to find them here; starred ones come first everywhere.
        </Typography.Text>
      )}
    </EmptyState>
  );

  const grid = (
    <Spin spinning={isLoading || isRefreshing}>
      {rows.length === 0 ? (
        empty
      ) : (
        <div
          role="list"
          aria-label="Templates"
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fill, minmax(240px, 1fr))',
            gap: 16,
            padding: 16,
          }}
        >
          {rows.map((t) => (
            <div
              key={t.id}
              role="listitem"
              className="mp-lift"
              style={{
                border: `1px solid ${token.colorBorderSecondary}`,
                background: token.colorBgContainer,
                borderRadius: token.borderRadiusLG,
                overflow: 'hidden',
                display: 'flex',
                flexDirection: 'column',
              }}
            >
              <Flex
                justify="center"
                style={{
                  background: `linear-gradient(160deg, ${token.colorPrimaryBg} 0%, ${token.colorFillQuaternary} 70%)`,
                  padding: '18px 0',
                  borderBottom: `1px solid ${token.colorBorderSecondary}`,
                }}
              >
                <TemplateThumbnail template={t} width={168} onOpen={() => void showPreview(t)} />
              </Flex>
              <Flex vertical gap={4} style={{ padding: 12, flex: 1 }}>
                <Flex align="flex-start" gap={4}>
                  <Typography.Paragraph ellipsis={{ rows: 2 }} style={{ margin: 0, flex: 1 }}>
                    {title(t)}
                  </Typography.Paragraph>
                  {star(t)}
                </Flex>
                {edited(t)}
                {(t.categoryName || !t.shared) && (
                  <Flex gap={4} wrap>
                    <TemplateBadges template={t} />
                  </Flex>
                )}
                <Flex
                  align="center"
                  justify="space-between"
                  gap={8}
                  wrap
                  style={{ marginTop: 'auto', paddingTop: 4 }}
                >
                  <Flex align="center" gap={4} style={{ whiteSpace: 'nowrap' }}>
                    <KindTag editor={t.editor} />
                    <Typography.Text type="secondary" className="tabular" style={{ fontSize: 12 }}>
                      {formatBytes(t.htmlBytes)}
                    </Typography.Text>
                  </Flex>
                  {actions(t)}
                </Flex>
              </Flex>
            </div>
          ))}
        </div>
      )}
      {total > PAGE_SIZE && (
        <Flex justify="flex-end" style={{ padding: '0 16px 16px' }}>
          <Pagination
            current={query.page + 1}
            pageSize={PAGE_SIZE}
            total={total}
            showSizeChanger={false}
            onChange={(p) => update({ page: p > 1 ? p : undefined }, false)}
          />
        </Flex>
      )}
    </Spin>
  );

  const table = (
    <Table<TemplateSummary>
      rowKey="id"
      dataSource={rows}
      loading={isLoading || isRefreshing}
      scroll={{ x: 'max-content' }}
      locale={{ emptyText: empty }}
      pagination={{
        current: query.page + 1,
        pageSize: PAGE_SIZE,
        total,
        onChange: (p) => update({ page: p > 1 ? p : undefined }, false),
        placement: ['bottomEnd'],
        style: { padding: '0 16px' },
      }}
      columns={[
        {
          title: 'Preview',
          key: 'thumb',
          width: 88,
          render: (_: unknown, t) => (
            <TemplateThumbnail template={t} width={60} onOpen={() => void showPreview(t)} />
          ),
        },
        {
          title: 'Name',
          key: 'name',
          render: (_: unknown, t) => (
            <Flex align="flex-start" gap={4}>
              {star(t)}
              <Flex vertical gap={2} style={{ maxWidth: 420 }}>
                {title(t)}
                {edited(t)}
                {(t.categoryName || !t.shared) && (
                  <Flex gap={4} wrap>
                    <TemplateBadges template={t} />
                  </Flex>
                )}
              </Flex>
            </Flex>
          ),
        },
        {
          title: 'Kind',
          key: 'editor',
          render: (_: unknown, t) => <KindTag editor={t.editor} />,
        },
        {
          title: 'Size',
          key: 'size',
          align: 'right',
          render: (_: unknown, t) => (
            <Typography.Text type="secondary" className="tabular">
              {formatBytes(t.htmlBytes)}
            </Typography.Text>
          ),
        },
        {
          title: 'Owner',
          dataIndex: 'ownerName',
          key: 'owner',
          render: (name: string | null) => <OwnerPill name={name} />,
        },
        {
          title: 'Created',
          key: 'createdAt',
          render: (_: unknown, t) => (
            <Tooltip title={formatDateTime(t.createdAt)}>
              <span className="tabular">{formatDate(t.createdAt)}</span>
            </Tooltip>
          ),
        },
        {
          title: '',
          key: 'actions',
          align: 'right',
          render: (_: unknown, t) => actions(t),
        },
      ]}
    />
  );

  return (
    <>
      {modalHolder}
      <PageHeader
        title="Templates"
        subtitle="Email designs you can send as campaigns. Build them with drag and drop, start from a design, or write your own HTML."
        extra={canCreate && <CreateTemplateButtons category={query.category} />}
      />
      <Card styles={{ body: { padding: 0 } }}>
        <Tabs
          activeKey={tab}
          onChange={(k) => update({ tab: k === 'starters' ? k : undefined })}
          size="large"
          tabBarStyle={{ margin: 0, padding: '0 16px' }}
          items={[
            {
              key: 'templates',
              label: (
                <span>
                  <FileTextOutlined aria-hidden /> Your templates
                </span>
              ),
            },
            {
              key: 'starters',
              label: (
                <span>
                  <BgColorsOutlined aria-hidden /> Starter designs
                </span>
              ),
            },
          ]}
        />
        {tab === 'starters' ? (
          <StarterDesigns
            canCreate={canCreate}
            willFile={(name) =>
              categories.some((c) => c.name.toLowerCase() === name.toLowerCase()) ||
              (canEdit && categories.length < MAX_CATEGORIES)
            }
            onUse={startFromDesign}
          />
        ) : (
          <>
            <Flex
              gap={12}
              wrap
              align="center"
              role="search"
              style={{ padding: 16, borderBottom: `1px solid ${token.colorBorderSecondary}` }}
            >
              <Segmented<TemplateScope>
                aria-label="Show"
                value={query.scope}
                options={TEMPLATE_SCOPES}
                onChange={(v) => update({ scope: v === 'all' ? undefined : v })}
              />
              <Input
                allowClear
                prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
                placeholder="Search templates"
                aria-label="Search templates"
                value={search}
                maxLength={100}
                onChange={(e) => setSearch(e.target.value)}
                style={{ width: 240, maxWidth: '100%' }}
              />
              <Flex gap={0}>
                <Select<string>
                  allowClear
                  showSearch={{ optionFilterProp: 'label' }}
                  placeholder="Any category"
                  aria-label="Filter by category"
                  style={{ width: 180 }}
                  value={query.category}
                  options={[
                    ...categories.map((c) => ({
                      value: c.id,
                      label: c.name,
                      title: `${c.name} (${c.templates})`,
                    })),
                    { value: NO_CATEGORY, label: 'No category', title: 'No category' },
                  ]}
                  onChange={(c) => update({ category: c })}
                />
                {canEdit && (
                  <Tooltip title="Manage categories">
                    <Button
                      aria-label="Manage categories"
                      icon={<SettingOutlined />}
                      onClick={() => setManaging(true)}
                    />
                  </Tooltip>
                )}
              </Flex>
              <Select<TemplateEditor>
                allowClear
                placeholder="Any kind"
                aria-label="Filter by kind"
                style={{ width: 150 }}
                value={query.editor}
                options={(['BUILDER', 'CODE'] as TemplateEditor[]).map((e) => ({
                  value: e,
                  label: EDITOR_LABELS[e],
                  title: EDITOR_LABELS[e],
                }))}
                onChange={(e) => update({ editor: e })}
              />
              <div style={{ flex: 1 }} />
              {meta && (
                <Typography.Text type="secondary" className="tabular" aria-live="polite">
                  {total.toLocaleString()} {total === 1 ? 'template' : 'templates'}
                </Typography.Text>
              )}
              <Select<TemplateSort>
                aria-label="Sort"
                style={{ width: 140 }}
                value={query.sort}
                options={TEMPLATE_SORTS}
                onChange={(s) => update({ sort: s === 'updatedAt,desc' ? undefined : s })}
              />
              <Segmented<View>
                aria-label="View"
                value={view}
                onChange={(v) => {
                  setView(v);
                  localStorage.setItem(VIEW_KEY, v);
                }}
                options={[
                  { value: 'list', icon: <BarsOutlined />, title: 'List' },
                  { value: 'grid', icon: <AppstoreOutlined />, title: 'Grid' },
                ]}
              />
              <Tooltip title="Refresh">
                <Button
                  aria-label="Refresh"
                  icon={<ReloadOutlined />}
                  onClick={reloadAll}
                  loading={isRefreshing}
                />
              </Tooltip>
            </Flex>
            {error && !data ? (
              <ErrorState error={error} onRetry={reload} />
            ) : view === 'grid' ? (
              grid
            ) : (
              table
            )}
          </>
        )}
      </Card>
      {preview && (
        <PreviewModal html={preview.html} name={preview.name} onClose={() => setPreview(null)} />
      )}
      {renaming && (
        <TemplateNameDialog
          title="Rename template"
          okText="Rename"
          initial={renaming.name}
          onClose={() => setRenaming(null)}
          onSubmit={async (name) => {
            await templatesApi.rename(renaming.id, renaming.version, name);
            toast.success(`Renamed to ${name}.`);
            setRenaming(null);
            reload();
          }}
        />
      )}
      {moving && (
        <MoveToCategoryDialog
          template={moving}
          categories={categories}
          onClose={() => setMoving(null)}
          onMoved={() => {
            setMoving(null);
            reloadAll();
          }}
        />
      )}
      {managing && (
        <CategoriesDialog
          categories={categories}
          onChanged={reloadAll}
          onClose={() => setManaging(false)}
        />
      )}
    </>
  );
}
