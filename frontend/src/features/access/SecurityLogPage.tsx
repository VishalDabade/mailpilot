import { Card, Select, Table, Tabs, Tag, Typography } from 'antd';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { SignInTable } from '@/features/me/SignInTable';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import {
  ACCESS_PERMS,
  accessApi,
  type AccessEvent,
  type ChangeKind,
  type PermissionChange,
} from './api';

const SIZE = 20;

const CHANGES: Record<ChangeKind, { text: string; color?: string }> = {
  ROLE_CREATED: { text: 'Role created', color: 'blue' },
  ROLE_DELETED: { text: 'Role deleted', color: 'red' },
  ROLE_RENAMED: { text: 'Role renamed' },
  ADDED: { text: 'Permission added', color: 'green' },
  REMOVED: { text: 'Permission removed', color: 'orange' },
  SCOPE_CHANGED: { text: 'Scope changed' },
  GRANTED: { text: 'Allowed for user', color: 'green' },
  DENIED: { text: 'Refused for user', color: 'red' },
  EXCEPTION_REMOVED: { text: 'Exception removed' },
  ROLE_ASSIGNED: { text: 'Role given', color: 'blue' },
  ROLE_UNASSIGNED: { text: 'Role taken away', color: 'orange' },
  ACTIVATED: { text: 'Switched on', color: 'green' },
  DEACTIVATED: { text: 'Switched off', color: 'red' },
};

function targetLink(c: PermissionChange) {
  if (c.targetType === 'USER') return <Link to={`/team/users/${c.targetId}`}>{c.targetName}</Link>;
  if (c.targetType === 'ROLE' && c.change !== 'ROLE_DELETED') {
    return <Link to={`/team/roles/${c.targetId}`}>{c.targetName}</Link>;
  }
  return c.targetName;
}

function PermissionChanges() {
  const [page, setPage] = useState(0);
  const [type, setType] = useState<PermissionChange['targetType'] | undefined>();
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `permission-changes:${page}:${type ?? ''}`,
    (signal) => accessApi.permissionChanges({ page, size: SIZE, targetType: type }, signal),
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <>
      <Select
        allowClear
        aria-label="What changed"
        placeholder="Roles, users and permissions"
        style={{ width: 240, marginBottom: 16 }}
        value={type}
        onChange={(v) => {
          setType(v);
          setPage(0);
        }}
        options={[
          { value: 'ROLE', label: 'Roles' },
          { value: 'USER', label: 'Users' },
          { value: 'PERMISSION', label: 'Permissions switched on or off' },
        ]}
      />
      <Table<PermissionChange>
        rowKey="id"
        size="middle"
        dataSource={data ?? []}
        loading={isLoading || isRefreshing}
        scroll={{ x: 'max-content' }}
        pagination={{
          current: page + 1,
          pageSize: SIZE,
          total: meta?.totalElements ?? 0,
          hideOnSinglePage: true,
          showSizeChanger: false,
          onChange: (p) => setPage(p - 1),
        }}
        locale={{
          emptyText: isLoading ? (
            <div style={{ height: 80 }} />
          ) : (
            <EmptyState title="No changes to access yet." />
          ),
        }}
        columns={[
          {
            title: 'When',
            dataIndex: 'occurredAt',
            key: 'when',
            render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
          },
          {
            title: 'Who',
            key: 'actor',
            render: (_, c) => (
              <Link to={`/team/users/${c.actorId}`}>{c.actorName ?? 'Removed user'}</Link>
            ),
          },
          {
            title: 'Change',
            dataIndex: 'change',
            key: 'change',
            render: (k: ChangeKind) => (
              <Tag color={CHANGES[k].color} style={{ marginInlineEnd: 0 }}>
                {CHANGES[k].text}
              </Tag>
            ),
          },
          { title: 'Of', key: 'target', render: (_, c) => targetLink(c) },
          {
            title: 'Permission',
            dataIndex: 'permission',
            key: 'permission',
            render: (p: string | null) => (p ? <Typography.Text code>{p}</Typography.Text> : '—'),
          },
          {
            title: 'Detail',
            dataIndex: 'detail',
            key: 'detail',
            render: (d: string | null) => d ?? '—',
          },
        ]}
      />
    </>
  );
}

function AccessLog() {
  const [page, setPage] = useState(0);
  const [outcome, setOutcome] = useState<AccessEvent['outcome'] | undefined>();
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `access-events:${page}:${outcome ?? ''}`,
    (signal) => accessApi.accessEvents({ page, size: SIZE, outcome }, signal),
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <>
      <Select
        allowClear
        aria-label="Result"
        placeholder="Every refusal"
        style={{ width: 240, marginBottom: 16 }}
        value={outcome}
        onChange={(v) => {
          setOutcome(v);
          setPage(0);
        }}
        options={[
          { value: 'DENIED', label: 'No permission (403)' },
          { value: 'UNAUTHENTICATED', label: 'Not signed in (401)' },
        ]}
      />
      <Table<AccessEvent>
        rowKey="id"
        size="middle"
        dataSource={data ?? []}
        loading={isLoading || isRefreshing}
        scroll={{ x: 'max-content' }}
        pagination={{
          current: page + 1,
          pageSize: SIZE,
          total: meta?.totalElements ?? 0,
          hideOnSinglePage: true,
          showSizeChanger: false,
          onChange: (p) => setPage(p - 1),
        }}
        locale={{
          emptyText: isLoading ? (
            <div style={{ height: 80 }} />
          ) : (
            <EmptyState title="No refused requests. Good." />
          ),
        }}
        columns={[
          {
            title: 'When',
            dataIndex: 'occurredAt',
            key: 'when',
            render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
          },
          {
            title: 'Result',
            dataIndex: 'outcome',
            key: 'outcome',
            render: (o: AccessEvent['outcome']) =>
              o === 'DENIED' ? (
                <Tag color="error">No permission</Tag>
              ) : (
                <Tag color="warning">Not signed in</Tag>
              ),
          },
          {
            title: 'User',
            key: 'user',
            render: (_, e) =>
              e.userId ? (
                <Link to={`/team/users/${e.userId}`}>{e.userName ?? 'Removed user'}</Link>
              ) : (
                '—'
              ),
          },
          {
            title: 'Request',
            key: 'request',
            render: (_, e) => (
              <Typography.Text code>
                {e.method} {e.path}
              </Typography.Text>
            ),
          },
          {
            title: 'Needed',
            dataIndex: 'permission',
            key: 'permission',
            render: (p: string | null) => p ?? '—',
          },
          {
            title: 'IP address',
            dataIndex: 'ip',
            key: 'ip',
            render: (ip: string | null) => ip ?? '—',
          },
        ]}
      />
    </>
  );
}

/** Sign-ins, refused requests and changes to access, for administrators. */
export function SecurityLogPage() {
  const { hasPermission } = useAuth();
  const [params, setParams] = useSearchParams();
  const tabs = [
    ...(hasPermission(ACCESS_PERMS.signInView)
      ? [
          {
            key: 'sign-ins',
            label: 'Sign-ins',
            children: (
              <SignInTable
                id="all"
                showUser
                load={(page, size, signal) => accessApi.allSignIns(page, size, signal)}
              />
            ),
          },
        ]
      : []),
    ...(hasPermission(ACCESS_PERMS.accessLogView)
      ? [
          { key: 'refused', label: 'Refused requests', children: <AccessLog /> },
          { key: 'changes', label: 'Access changes', children: <PermissionChanges /> },
        ]
      : []),
  ];
  const wanted = params.get('tab');
  const active = tabs.some((t) => t.key === wanted) ? (wanted as string) : tabs[0]?.key;

  return (
    <>
      <PageHeader
        title="Security log"
        subtitle="Sign-ins, refused requests and every change to who may do what."
        breadcrumb={[{ label: 'Team & roles' }, { label: 'Security log' }]}
      />
      <Card>
        <Tabs
          activeKey={active}
          onChange={(key) => setParams({ tab: key }, { replace: true })}
          items={tabs}
          destroyOnHidden
        />
      </Card>
    </>
  );
}
