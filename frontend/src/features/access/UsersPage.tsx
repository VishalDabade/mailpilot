import {
  ClearOutlined,
  LockOutlined,
  ReloadOutlined,
  SearchOutlined,
  UserAddOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  Select,
  Space,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
  type TableColumnsType,
  type TablePaginationConfig,
} from 'antd';
import type { SorterResult } from 'antd/es/table/interface';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDate, formatDateTime, humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { PAGE_SIZES, readUserQuery } from './accessForms';
import {
  ACCESS_PERMS,
  accessApi,
  USER_STATUSES,
  type UserSort,
  type UserStatus,
  type UserSummary,
} from './api';
import { InviteUserDialog } from './InviteUserDialog';

export function UsersPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const query = readUserQuery(params);
  const [search, setSearch] = useState(query.q ?? '');
  const debouncedSearch = useDebouncedValue(search.trim());
  const [inviting, setInviting] = useState(false);
  const canInvite = hasPermission(ACCESS_PERMS.userInvite);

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
    if (debouncedSearch !== (query.q ?? '')) update({ q: debouncedSearch || undefined });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedSearch]);

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    JSON.stringify(query),
    (signal) => accessApi.listUsers(query, signal),
  );
  // Roles fill the role filter and the invite dialog; the list still works without them.
  const canSeeRoles = canInvite || hasPermission(ACCESS_PERMS.roleView);
  const roles = useApiQuery(canSeeRoles ? 'roles' : null, (signal) => accessApi.listRoles(signal));

  const order = (column: UserSort) =>
    query.sort === column ? (query.direction === 'asc' ? 'ascend' : 'descend') : null;

  const columns: TableColumnsType<UserSummary> = [
    {
      title: 'Name',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      sortOrder: order('name'),
      ellipsis: true,
      render: (_: unknown, u) => (
        <Flex vertical style={{ minWidth: 0 }}>
          <Link to={`/team/users/${u.id}`} style={{ fontWeight: 600 }}>
            {u.name}
          </Link>
          <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
            {u.email}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'Roles',
      key: 'roles',
      responsive: ['sm'],
      render: (_: unknown, u) => (
        <Flex gap={4} wrap>
          {u.roles.map((r) => (
            <Tag key={r.id} style={{ marginInlineEnd: 0 }}>
              {r.name}
            </Tag>
          ))}
        </Flex>
      ),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      sorter: true,
      sortOrder: order('status'),
      width: 170,
      render: (status: string, u) => (
        <Space size={4} wrap>
          <StatusBadge status={status} />
          {u.locked && (
            <Tag color="warning" icon={<LockOutlined />} style={{ marginInlineEnd: 0 }}>
              Locked
            </Tag>
          )}
        </Space>
      ),
    },
    {
      title: 'Last sign-in',
      dataIndex: 'lastLoginAt',
      key: 'lastLoginAt',
      sorter: true,
      sortOrder: order('lastLoginAt'),
      width: 150,
      responsive: ['md'],
      render: (iso: string | null) =>
        iso ? (
          <Tooltip title={formatDateTime(iso)}>
            <span className="tabular">{formatDate(iso)}</span>
          </Tooltip>
        ) : (
          <Typography.Text type="secondary">Never</Typography.Text>
        ),
    },
    {
      title: 'Added',
      dataIndex: 'createdAt',
      key: 'createdAt',
      sorter: true,
      sortOrder: order('createdAt'),
      width: 130,
      responsive: ['lg'],
      render: (iso: string) => <span className="tabular">{formatDate(iso)}</span>,
    },
  ];

  const onTableChange = (
    pagination: TablePaginationConfig,
    _filters: unknown,
    sorter: SorterResult<UserSummary> | SorterResult<UserSummary>[],
  ) => {
    const s = Array.isArray(sorter) ? sorter[0] : sorter;
    const sortField = s?.order ? (s.columnKey as UserSort) : undefined;
    const direction = s?.order === 'descend' ? 'desc' : 'asc';
    const size = pagination.pageSize ?? query.size;
    const sortChanged =
      (sortField ?? 'name') !== query.sort || (sortField ? direction : 'asc') !== query.direction;
    const page = size !== query.size || sortChanged ? 1 : (pagination.current ?? 1);
    update(
      {
        page: page > 1 ? page : undefined,
        size: size === 20 ? undefined : size,
        sort: sortField,
        dir: sortField ? direction : undefined,
      },
      false,
    );
  };

  const filtered = Boolean(query.q || query.status || query.roleId);
  const clearFilters = () => {
    setSearch('');
    update({ q: undefined, status: undefined, role: undefined });
  };
  const total = meta?.totalElements ?? 0;

  return (
    <>
      <PageHeader
        title="Users"
        subtitle="People who can sign in to MailPilot, and their roles. New people join by invitation."
        breadcrumb={[{ label: 'Team & roles' }, { label: 'Users' }]}
        extra={
          canInvite && (
            <Button
              type="primary"
              icon={<UserAddOutlined />}
              onClick={() => setInviting(true)}
              disabled={!roles.data}
            >
              Invite user
            </Button>
          )
        }
      />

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
            placeholder="Search by name or email"
            aria-label="Search users"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 280, maxWidth: '100%' }}
          />
          <Select
            allowClear
            aria-label="Status"
            placeholder="All statuses"
            value={query.status}
            onChange={(v?: UserStatus) => update({ status: v })}
            options={USER_STATUSES.map((s) => ({
              value: s,
              label: humanize(s),
              title: humanize(s),
            }))}
            style={{ width: 160 }}
          />
          <Select
            allowClear
            showSearch
            optionFilterProp="label"
            aria-label="Role"
            placeholder="All roles"
            value={query.roleId}
            loading={roles.isLoading}
            onChange={(v?: string) => update({ role: v })}
            options={(roles.data ?? []).map((r) => ({ value: r.id, label: r.name, title: r.name }))}
            style={{ width: 200 }}
          />
          {filtered && (
            <Button icon={<ClearOutlined />} onClick={clearFilters}>
              Clear filters
            </Button>
          )}
          <div style={{ flex: 1 }} />
          <Space size={12}>
            {meta && (
              <Typography.Text type="secondary" className="tabular" aria-live="polite">
                {total.toLocaleString()} {total === 1 ? 'user' : 'users'}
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
          </Space>
        </Flex>

        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <>
            {error && <ErrorState error={error} onRetry={reload} compact />}
            <Table<UserSummary>
              rowKey="id"
              columns={columns}
              dataSource={(data ?? []).slice(0, query.size)}
              loading={isLoading || isRefreshing}
              onChange={onTableChange}
              showSorterTooltip={{ target: 'sorter-icon' }}
              scroll={{ x: 'max-content' }}
              onRow={(u) => ({
                onClick: (e) => {
                  if ((e.target as HTMLElement).closest('a,button')) return;
                  navigate(`/team/users/${u.id}`);
                },
                style: { cursor: 'pointer' },
              })}
              locale={{
                emptyText: isLoading ? (
                  <div style={{ height: 160 }} />
                ) : (
                  <EmptyState title={filtered ? 'No users match these filters.' : 'No users yet.'}>
                    {filtered ? (
                      <Button onClick={clearFilters}>Clear filters</Button>
                    ) : (
                      canInvite && (
                        <Button type="primary" onClick={() => setInviting(true)}>
                          Invite the first user
                        </Button>
                      )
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
                showQuickJumper: (meta?.totalPages ?? 0) > 5,
                showTotal: (all, [from, to]) =>
                  `${from.toLocaleString()}–${to.toLocaleString()} of ${all.toLocaleString()} users`,
                locale: { items_per_page: '/ page' },
                placement: ['bottomEnd'],
                style: { padding: '0 16px' },
              }}
            />
          </>
        )}
      </Card>

      {inviting && roles.data && (
        <InviteUserDialog
          roles={roles.data}
          onClose={() => setInviting(false)}
          onDone={(user) => {
            setInviting(false);
            navigate(`/team/users/${user.id}`);
          }}
        />
      )}
    </>
  );
}
