import { AudienceKinds } from './AudienceKinds';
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
import { useToast } from '@/shared/ui/toast';
import { PAGE_SIZES } from './contactQuery';
import {
  KIND_HELP,
  KIND_LABELS,
  SEGMENT_PERMS,
  segmentsApi,
  type SegmentKind,
  type SegmentRow,
  type SegmentSort,
} from './segmentApi';

const SORTS: SegmentSort[] = ['name', 'createdAt', 'updatedAt'];

export function KindTag({ kind, snapshotAt }: { kind: SegmentKind; snapshotAt?: string | null }) {
  const tip =
    kind === 'STATIC' && snapshotAt
      ? `Contacts as of ${formatDateTime(snapshotAt)}`
      : KIND_HELP[kind];
  return (
    <Tooltip title={tip}>
      <Tag color={kind === 'DYNAMIC' ? 'geekblue' : 'default'} style={{ marginInlineEnd: 0 }}>
        {KIND_LABELS[kind]}
      </Tag>
    </Tooltip>
  );
}

/** Every segment with how many contacts it matches: search, filter by type, create, copy and delete. */
export function SegmentsPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const toast = useToast();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const sortParam = params.get('sort') as SegmentSort | null;
  const sizeParam = Number(params.get('size'));
  const kindParam = params.get('kind');
  const query = {
    page: Math.max(0, Number(params.get('page') ?? '1') - 1) || 0,
    size: PAGE_SIZES.includes(sizeParam) ? sizeParam : 20,
    sort: sortParam && SORTS.includes(sortParam) ? sortParam : ('name' as SegmentSort),
    direction: (sortParam ? (params.get('dir') === 'desc' ? 'desc' : 'asc') : 'asc') as
      | 'asc'
      | 'desc',
    q: params.get('q') ?? undefined,
    kind:
      kindParam === 'DYNAMIC' || kindParam === 'STATIC' ? (kindParam as SegmentKind) : undefined,
  };
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());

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
    `segments:${JSON.stringify(query)}`,
    (signal) => segmentsApi.list(query, signal),
  );

  const order = (column: SegmentSort): SortOrder =>
    query.sort === column ? (query.direction === 'asc' ? 'ascend' : 'descend') : null;
  const onTableChange = (
    pagination: TablePaginationConfig,
    _filters: unknown,
    sorter: SorterResult<SegmentRow> | SorterResult<SegmentRow>[],
  ) => {
    const s = Array.isArray(sorter) ? sorter[0] : sorter;
    const sort = s?.order ? (s.columnKey as SegmentSort) : undefined;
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

  const copy = async (row: SegmentRow) => {
    try {
      const r = await segmentsApi.copy(row.id);
      toast.success(`${r.data.name} created.`);
      navigate(`/segments/${r.data.id}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not copy the segment.');
    }
  };
  const remove = async (row: SegmentRow) => {
    try {
      await segmentsApi.remove(row.id);
      toast.success(`${row.name} deleted.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the segment.');
    }
  };

  const canCreate = hasPermission(SEGMENT_PERMS.create);
  const canEdit = hasPermission(SEGMENT_PERMS.update);
  const canDelete = hasPermission(SEGMENT_PERMS.delete);
  const total = meta?.totalElements ?? 0;
  const filtered = Boolean(query.q || query.kind);

  return (
    <>
      <PageHeader
        title="Segments"
        subtitle="Contacts picked by rules. Dynamic segments follow your contacts as they change; static ones keep the contacts that matched when saved."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Segments' }]}
        extra={
          canCreate && (
            <Button
              type="primary"
              icon={<PlusOutlined />}
              onClick={() => navigate('/segments/new')}
            >
              New segment
            </Button>
          )
        }
      />
      <AudienceKinds current="segment" />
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
            aria-label="Search segments"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 280, maxWidth: '100%' }}
          />
          <Select<SegmentKind>
            allowClear
            placeholder="Any type"
            aria-label="Filter by type"
            style={{ width: 160 }}
            value={query.kind}
            options={(['DYNAMIC', 'STATIC'] as SegmentKind[]).map((k) => ({
              value: k,
              label: KIND_LABELS[k],
              title: KIND_LABELS[k],
            }))}
            onChange={(k) => update({ kind: k })}
          />
          <div style={{ flex: 1 }} />
          {meta && (
            <Typography.Text type="secondary" className="tabular" aria-live="polite">
              {total.toLocaleString()} {total === 1 ? 'segment' : 'segments'}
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
          <Table<SegmentRow>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading || isRefreshing}
            onChange={onTableChange}
            showSorterTooltip={{ target: 'sorter-icon' }}
            scroll={{ x: 'max-content' }}
            onRow={(s) => ({
              onClick: (e) => {
                if ((e.target as HTMLElement).closest('a,button')) return;
                navigate(`/segments/${s.id}`);
              },
              style: { cursor: 'pointer' },
            })}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 160 }} />
              ) : (
                <EmptyState title={filtered ? 'No segments match.' : 'No segments yet.'}>
                  {!filtered && canCreate && (
                    <Button type="primary" onClick={() => navigate('/segments/new')}>
                      Create the first segment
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
                render: (_: unknown, s) => (
                  <Flex vertical style={{ minWidth: 0, maxWidth: 420 }}>
                    <Link to={`/segments/${s.id}`} style={{ fontWeight: 600 }}>
                      {s.name}
                    </Link>
                    {s.description && (
                      <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
                        {s.description}
                      </Typography.Text>
                    )}
                  </Flex>
                ),
              },
              {
                title: 'Type',
                key: 'kind',
                render: (_: unknown, s) => <KindTag kind={s.kind} snapshotAt={s.snapshotAt} />,
              },
              {
                title: 'Conditions',
                dataIndex: 'conditions',
                key: 'conditions',
                align: 'right',
                render: (n: number) => <span className="tabular">{n}</span>,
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
                  <Tooltip title="Subscribed and not suppressed: who an email to this segment reaches.">
                    <span>Eligible recipients</span>
                  </Tooltip>
                ),
                dataIndex: 'eligible',
                key: 'eligible',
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
                render: (_: unknown, s) => (
                  <Space size={4}>
                    {canEdit && (
                      <Tooltip title="Edit">
                        <Button
                          type="text"
                          size="small"
                          icon={<EditOutlined />}
                          aria-label={`Edit ${s.name}`}
                          onClick={() => navigate(`/segments/${s.id}/edit`)}
                        />
                      </Tooltip>
                    )}
                    {canCreate && (
                      <Tooltip title="Copy">
                        <Button
                          type="text"
                          size="small"
                          icon={<CopyOutlined />}
                          aria-label={`Copy ${s.name}`}
                          onClick={() => void copy(s)}
                        />
                      </Tooltip>
                    )}
                    {canDelete && (
                      <Popconfirm
                        title={`Delete ${s.name}?`}
                        description="The segment is deleted for good. Its contacts stay."
                        okText="Delete"
                        okButtonProps={{ danger: true }}
                        onConfirm={() => void remove(s)}
                      >
                        <Button
                          type="text"
                          size="small"
                          danger
                          icon={<DeleteOutlined />}
                          aria-label={`Delete ${s.name}`}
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
    </>
  );
}
