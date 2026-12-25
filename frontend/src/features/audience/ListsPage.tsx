import { AudienceKinds } from './AudienceKinds';
import {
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
  Space,
  Table,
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
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS, listsApi, type ContactList, type ListRow, type ListSort } from './api';
import { PAGE_SIZES } from './contactQuery';
import { ListDialog } from './ListDialog';

const SORTS: ListSort[] = ['name', 'createdAt', 'updatedAt'];

/** Every list with how many contacts it has: search, sort, create, edit and delete. */
export function ListsPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const toast = useToast();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const sortParam = params.get('sort') as ListSort | null;
  const sizeParam = Number(params.get('size'));
  const query = {
    page: Math.max(0, Number(params.get('page') ?? '1') - 1) || 0,
    size: PAGE_SIZES.includes(sizeParam) ? sizeParam : 20,
    sort: sortParam && SORTS.includes(sortParam) ? sortParam : ('name' as ListSort),
    direction: (sortParam ? (params.get('dir') === 'desc' ? 'desc' : 'asc') : 'asc') as
      | 'asc'
      | 'desc',
    q: params.get('q') ?? undefined,
  };
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState<ContactList | null>(null);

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
    `lists:${JSON.stringify(query)}`,
    (signal) => listsApi.list(query, signal),
  );

  const order = (column: ListSort): SortOrder =>
    query.sort === column ? (query.direction === 'asc' ? 'ascend' : 'descend') : null;
  const onTableChange = (
    pagination: TablePaginationConfig,
    _filters: unknown,
    sorter: SorterResult<ListRow> | SorterResult<ListRow>[],
  ) => {
    const s = Array.isArray(sorter) ? sorter[0] : sorter;
    const sort = s?.order ? (s.columnKey as ListSort) : undefined;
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

  const edit = async (row: ListRow) => {
    try {
      setEditing((await listsApi.get(row.id)).data);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not open the list.');
    }
  };
  const remove = async (row: ListRow) => {
    try {
      await listsApi.remove(row.id);
      toast.success(`${row.name} deleted. It can be restored for 30 days.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the list.');
    }
  };

  const canCreate = hasPermission(AUDIENCE_PERMS.listCreate);
  const canEdit = hasPermission(AUDIENCE_PERMS.listUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.listDelete);
  const total = meta?.totalElements ?? 0;

  return (
    <>
      <PageHeader
        title="Lists"
        subtitle="Lists of contacts you keep by hand or fill by import. A contact can be on many lists."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Lists' }]}
        extra={
          <Space wrap>
            {canDelete && (
              <Button icon={<DeleteOutlined />} onClick={() => navigate('/lists/deleted')}>
                Deleted
              </Button>
            )}
            {canCreate && (
              <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreating(true)}>
                New list
              </Button>
            )}
          </Space>
        }
      />
      <AudienceKinds current="list" />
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
            aria-label="Search lists"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 280, maxWidth: '100%' }}
          />
          <div style={{ flex: 1 }} />
          {meta && (
            <Typography.Text type="secondary" className="tabular" aria-live="polite">
              {total.toLocaleString()} {total === 1 ? 'list' : 'lists'}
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
          <Table<ListRow>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading || isRefreshing}
            onChange={onTableChange}
            showSorterTooltip={{ target: 'sorter-icon' }}
            scroll={{ x: 'max-content' }}
            onRow={(l) => ({
              onClick: (e) => {
                if ((e.target as HTMLElement).closest('a,button')) return;
                navigate(`/lists/${l.id}`);
              },
              style: { cursor: 'pointer' },
            })}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 160 }} />
              ) : (
                <EmptyState title={query.q ? 'No lists match this search.' : 'No lists yet.'}>
                  {!query.q && canCreate && (
                    <Button type="primary" onClick={() => setCreating(true)}>
                      Create the first list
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
                render: (_: unknown, l) => (
                  <Flex vertical style={{ minWidth: 0, maxWidth: 420 }}>
                    <Link to={`/lists/${l.id}`} style={{ fontWeight: 600 }}>
                      {l.name}
                    </Link>
                    {l.description && (
                      <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
                        {l.description}
                      </Typography.Text>
                    )}
                  </Flex>
                ),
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
                  <Tooltip title="Subscribed contacts: who an email to this list reaches.">
                    <span>Eligible recipients</span>
                  </Tooltip>
                ),
                dataIndex: 'subscribed',
                key: 'subscribed',
                align: 'right',
                render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
              },
              { title: 'Owner', dataIndex: 'ownerName', key: 'owner' },
              {
                title: 'Last updated',
                dataIndex: 'updatedAt',
                key: 'updatedAt',
                sorter: true,
                sortOrder: order('updatedAt'),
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
                render: (_: unknown, l) => (
                  <Space size={4}>
                    {canEdit && (
                      <Tooltip title="Edit">
                        <Button
                          type="text"
                          size="small"
                          icon={<EditOutlined />}
                          aria-label={`Edit ${l.name}`}
                          onClick={() => void edit(l)}
                        />
                      </Tooltip>
                    )}
                    {canDelete && (
                      <Popconfirm
                        title={`Delete ${l.name}?`}
                        description="Its contacts stay. The list can be restored for 30 days."
                        okText="Delete"
                        okButtonProps={{ danger: true }}
                        onConfirm={() => void remove(l)}
                      >
                        <Button
                          type="text"
                          size="small"
                          danger
                          icon={<DeleteOutlined />}
                          aria-label={`Delete ${l.name}`}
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
        <ListDialog
          onClose={() => setCreating(false)}
          onDone={(l) => {
            setCreating(false);
            navigate(`/lists/${l.id}`);
          }}
        />
      )}
      {editing && (
        <ListDialog
          list={editing}
          onClose={() => setEditing(null)}
          onDone={() => {
            setEditing(null);
            reload();
          }}
        />
      )}
    </>
  );
}
