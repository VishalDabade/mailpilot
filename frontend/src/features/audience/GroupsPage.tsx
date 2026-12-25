import { AudienceKinds } from './AudienceKinds';
import { tagColor } from '@/shared/ui/tones';
import {
  CopyOutlined,
  DeleteOutlined,
  EditOutlined,
  PlusOutlined,
  ReloadOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  Popconfirm,
  Select,
  Space,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
  type TablePaginationConfig,
} from 'antd';
import type { SorterResult, SortOrder } from 'antd/es/table/interface';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  AUDIENCE_PERMS,
  groupsApi,
  type ContactGroup,
  type GroupQuery,
  type GroupRow,
  type GroupSort,
} from './api';
import { PAGE_SIZES } from './contactQuery';
import { DuplicateGroupDialog } from './DuplicateGroupDialog';
import { GroupDialog } from './GroupDialog';

const SORTS: GroupSort[] = ['name', 'category', 'createdAt', 'updatedAt'];

function readQuery(params: URLSearchParams): GroupQuery {
  const sort = params.get('sort') as GroupSort | null;
  const size = Number(params.get('size'));
  return {
    page: Math.max(0, Number(params.get('page') ?? '1') - 1) || 0,
    size: PAGE_SIZES.includes(size) ? size : 20,
    sort: sort && SORTS.includes(sort) ? sort : 'name',
    direction: sort && params.get('dir') === 'desc' ? 'desc' : 'asc',
    q: params.get('q') ?? undefined,
    status: params.get('status') ?? undefined,
    category: params.get('category') ?? undefined,
  };
}

/** Every group with its category, colour, status and contacts: search, filter, sort, manage. */
export function GroupsPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const toast = useToast();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const query = readQuery(params);
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState<ContactGroup | null>(null);
  const [duplicating, setDuplicating] = useState<GroupRow | null>(null);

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
    `groups:${JSON.stringify(query)}`,
    (signal) => groupsApi.list(query, signal),
  );
  const categories = useApiQuery('audience:group-categories', (signal) =>
    groupsApi.categories(signal),
  );

  const order = (column: GroupSort): SortOrder =>
    query.sort === column ? (query.direction === 'asc' ? 'ascend' : 'descend') : null;
  const onTableChange = (
    pagination: TablePaginationConfig,
    _filters: unknown,
    sorter: SorterResult<GroupRow> | SorterResult<GroupRow>[],
  ) => {
    const s = Array.isArray(sorter) ? sorter[0] : sorter;
    const sort = s?.order ? (s.columnKey as GroupSort) : undefined;
    const dir = s?.order === 'descend' ? 'desc' : 'asc';
    const size = pagination.pageSize ?? query.size;
    const sortChanged = (sort ?? 'name') !== query.sort || (sort ? dir : 'asc') !== query.direction;
    const page = size !== query.size || sortChanged ? 1 : (pagination.current ?? 1);
    update(
      {
        page: page > 1 ? page : undefined,
        size: size === 20 ? undefined : size,
        sort,
        dir: sort ? dir : undefined,
      },
      false,
    );
  };

  const edit = async (row: GroupRow) => {
    try {
      setEditing((await groupsApi.get(row.id)).data);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not open the group.');
    }
  };
  const remove = async (row: GroupRow) => {
    try {
      await groupsApi.remove(row.id);
      toast.success(`${row.name} deleted. It can be restored for 30 days.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the group.');
    }
  };

  const canCreate = hasPermission(AUDIENCE_PERMS.groupCreate);
  const canEdit = hasPermission(AUDIENCE_PERMS.groupUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.groupDelete);
  const canDuplicate = canCreate && hasPermission(AUDIENCE_PERMS.contactView);
  const filtered = Boolean(query.q || query.status || query.category);
  const total = meta?.totalElements ?? 0;

  return (
    <>
      <PageHeader
        title="Groups"
        subtitle="Groups of contacts with a category, colour and status, for choosing who receives a campaign."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Groups' }]}
        extra={
          <Space wrap>
            {canDelete && (
              <Button icon={<DeleteOutlined />} onClick={() => navigate('/groups/deleted')}>
                Deleted
              </Button>
            )}
            {canCreate && (
              <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreating(true)}>
                New group
              </Button>
            )}
          </Space>
        }
      />
      <AudienceKinds current="group" />
      <Card styles={{ body: { padding: 0 } }}>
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
            placeholder="Search by name"
            aria-label="Search groups"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 260, maxWidth: '100%' }}
          />
          <Select
            allowClear
            showSearch
            optionFilterProp="label"
            aria-label="Category"
            placeholder="All categories"
            value={query.category}
            onChange={(v?: string) => update({ category: v })}
            options={(categories.data ?? []).map((c) => ({ value: c, label: c, title: c }))}
            style={{ width: 180 }}
          />
          <Select
            allowClear
            aria-label="Status"
            placeholder="Any status"
            value={query.status}
            onChange={(v?: string) => update({ status: v })}
            options={[
              { value: 'ACTIVE', label: 'Active', title: 'Active' },
              { value: 'INACTIVE', label: 'Inactive', title: 'Inactive' },
            ]}
            style={{ width: 140 }}
          />
          <div style={{ flex: 1 }} />
          {meta && (
            <Typography.Text type="secondary" className="tabular" aria-live="polite">
              {total.toLocaleString()} {total === 1 ? 'group' : 'groups'}
            </Typography.Text>
          )}
          <Tooltip title="Refresh">
            <Button
              aria-label="Refresh"
              icon={<ReloadOutlined />}
              onClick={reload}
              loading={isRefreshing}
            />
          </Tooltip>
        </Flex>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<GroupRow>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading || isRefreshing}
            onChange={onTableChange}
            showSorterTooltip={{ target: 'sorter-icon' }}
            scroll={{ x: 'max-content' }}
            onRow={(g) => ({
              onClick: (e) => {
                if ((e.target as HTMLElement).closest('a,button')) return;
                navigate(`/groups/${g.id}`);
              },
              style: { cursor: 'pointer' },
            })}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 160 }} />
              ) : (
                <EmptyState title={filtered ? 'No groups match these filters.' : 'No groups yet.'}>
                  {!filtered && canCreate && (
                    <Button type="primary" onClick={() => setCreating(true)}>
                      Create the first group
                    </Button>
                  )}
                </EmptyState>
              ),
            }}
            pagination={{
              current: query.page + 1,
              pageSize: query.size,
              total,
              showSizeChanger: true,
              pageSizeOptions: PAGE_SIZES,
              locale: { items_per_page: '/ page' },
              placement: ['bottomEnd'],
              style: { padding: '0 16px' },
            }}
            columns={[
              {
                title: 'Name',
                key: 'name',
                sorter: true,
                sortOrder: order('name'),
                render: (_: unknown, g) => (
                  <Flex vertical style={{ minWidth: 0, maxWidth: 420 }}>
                    <Flex gap={8} align="center">
                      <Tag
                        color={tagColor(g.color)}
                        style={{ marginInlineEnd: 0, width: 10, height: 10, padding: 0 }}
                        aria-hidden
                      />
                      <Link to={`/groups/${g.id}`} style={{ fontWeight: 600 }}>
                        {g.name}
                      </Link>
                    </Flex>
                    {g.description && (
                      <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
                        {g.description}
                      </Typography.Text>
                    )}
                  </Flex>
                ),
              },
              {
                title: 'Category',
                dataIndex: 'category',
                key: 'category',
                sorter: true,
                sortOrder: order('category'),
                render: (c: string | null) => c ?? '—',
              },
              {
                title: 'Status',
                dataIndex: 'status',
                key: 'status',
                render: (s: string) => <StatusBadge status={s} />,
              },
              {
                title: 'Contacts',
                dataIndex: 'contacts',
                key: 'contacts',
                align: 'right',
                render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
              },
              {
                title: (
                  <Tooltip title="Subscribed contacts: who an email to this group reaches. Inactive groups are not offered for sending.">
                    <span>Eligible recipients</span>
                  </Tooltip>
                ),
                key: 'subscribed',
                align: 'right',
                render: (_: unknown, row: GroupRow) =>
                  row.status === 'ACTIVE' ? (
                    <span className="tabular">{row.subscribed.toLocaleString()}</span>
                  ) : (
                    <Typography.Text type="secondary">Inactive</Typography.Text>
                  ),
              },
              { title: 'Created by', dataIndex: 'ownerName', key: 'owner' },
              {
                title: 'Created',
                dataIndex: 'createdAt',
                key: 'createdAt',
                sorter: true,
                sortOrder: order('createdAt'),
                render: (iso: string) => (
                  <Tooltip title={formatDateTime(iso)}>
                    <span className="tabular">{formatDate(iso)}</span>
                  </Tooltip>
                ),
              },
              {
                title: <span className="sr-only">Actions</span>,
                key: 'actions',
                align: 'right',
                render: (_: unknown, g) => (
                  <Space size={4}>
                    {canEdit && (
                      <Tooltip title="Edit">
                        <Button
                          type="text"
                          size="small"
                          icon={<EditOutlined />}
                          aria-label={`Edit ${g.name}`}
                          onClick={() => void edit(g)}
                        />
                      </Tooltip>
                    )}
                    {canDuplicate && (
                      <Tooltip title="Duplicate">
                        <Button
                          type="text"
                          size="small"
                          icon={<CopyOutlined />}
                          aria-label={`Duplicate ${g.name}`}
                          onClick={() => setDuplicating(g)}
                        />
                      </Tooltip>
                    )}
                    {canDelete && (
                      <Popconfirm
                        title={`Delete ${g.name}?`}
                        description="Its contacts stay. The group can be restored for 30 days."
                        okText="Delete"
                        okButtonProps={{ danger: true }}
                        onConfirm={() => void remove(g)}
                      >
                        <Button
                          type="text"
                          size="small"
                          danger
                          icon={<DeleteOutlined />}
                          aria-label={`Delete ${g.name}`}
                        />
                      </Popconfirm>
                    )}
                  </Space>
                ),
              },
            ]}
          />
        )}
      </Card>
      {creating && (
        <GroupDialog
          onClose={() => setCreating(false)}
          onDone={(g) => {
            setCreating(false);
            navigate(`/groups/${g.id}`);
          }}
        />
      )}
      {editing && (
        <GroupDialog
          group={editing}
          onClose={() => setEditing(null)}
          onDone={() => {
            setEditing(null);
            reload();
            categories.reload();
          }}
        />
      )}
      {duplicating && (
        <DuplicateGroupDialog
          group={duplicating}
          onClose={() => setDuplicating(null)}
          onDone={(copy) => {
            setDuplicating(null);
            navigate(`/groups/${copy.id}`);
          }}
        />
      )}
    </>
  );
}
