import { Table, Tag, Tooltip, Typography } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import type { SignIn } from '@/features/access/api';
import type { ApiResult } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { deviceName } from './device';

const OUTCOMES: Record<SignIn['outcome'], { text: string; color: string }> = {
  SUCCESS: { text: 'Signed in', color: 'success' },
  WRONG_PASSWORD: { text: 'Wrong password', color: 'warning' },
  LOCKED: { text: 'Refused: locked', color: 'error' },
  DISABLED: { text: 'Refused: not active', color: 'error' },
  SIGN_OUT: { text: 'Signed out', color: 'default' },
};

/** Sign-ins, failed attempts and sign-outs, latest first. */
export function SignInTable({
  id,
  size = 20,
  load,
  showUser = false,
}: {
  id: string;
  size?: number;
  /** Adds a column with the person (organization-wide list). */
  showUser?: boolean;
  load: (page: number, size: number, signal: AbortSignal) => Promise<ApiResult<SignIn[]>>;
}) {
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `sign-ins:${id}:${page}:${size}`,
    (signal) => load(page, size, signal),
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <Table<SignIn>
      rowKey="id"
      size="middle"
      dataSource={data ?? []}
      loading={isLoading || isRefreshing}
      scroll={{ x: 'max-content' }}
      pagination={{
        current: page + 1,
        pageSize: size,
        total: meta?.totalElements ?? 0,
        hideOnSinglePage: true,
        showSizeChanger: false,
        onChange: (p) => setPage(p - 1),
      }}
      locale={{
        emptyText: isLoading ? (
          <div style={{ height: 80 }} />
        ) : (
          <EmptyState title="No sign-ins recorded yet." />
        ),
      }}
      columns={[
        ...(showUser
          ? [
              {
                title: 'User',
                key: 'user',
                render: (_: unknown, s: SignIn) => (
                  <div>
                    <Link to={`/team/users/${s.userId}`}>{s.userName ?? 'Removed user'}</Link>
                    {s.userEmail && (
                      <>
                        <br />
                        <Typography.Text type="secondary">{s.userEmail}</Typography.Text>
                      </>
                    )}
                  </div>
                ),
              },
            ]
          : []),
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
          render: (o: SignIn['outcome']) => (
            <Tag color={OUTCOMES[o].color} style={{ marginInlineEnd: 0 }}>
              {OUTCOMES[o].text}
            </Tag>
          ),
        },
        {
          title: 'Device',
          dataIndex: 'userAgent',
          key: 'device',
          render: (ua: string | null) => (
            <Tooltip title={ua ?? undefined}>{deviceName(ua)}</Tooltip>
          ),
        },
        {
          title: 'IP address',
          dataIndex: 'ip',
          key: 'ip',
          render: (ip: string | null) =>
            ip ?? <Typography.Text type="secondary">—</Typography.Text>,
        },
      ]}
    />
  );
}
