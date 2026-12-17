import { ReloadOutlined } from '@ant-design/icons';
import { Button, Card, Popconfirm, Progress, Table, Tooltip, Typography, theme } from 'antd';
import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  BULK_AT_ONCE,
  bulkApi,
  bulkInProgress,
  bulkPercent,
  bulkResultText,
  type BulkAction,
} from './bulkApi';

const PAGE_SIZE = 20;

/** Past and running bulk actions; `?action=` marks one (from a notification). */
export function BulkActionsPage() {
  const toast = useToast();
  const { token } = theme.useToken();
  const [params] = useSearchParams();
  const highlight = params.get('action') ?? undefined;
  const [page, setPage] = useState(0);
  const [cancelling, setCancelling] = useState<string | null>(null);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `bulk:${page}`,
    (signal) => bulkApi.history(page, PAGE_SIZE, signal),
  );

  const running = (data ?? []).some((b) => bulkInProgress(b.status));
  useEffect(() => {
    if (!running) return undefined;
    const timer = window.setInterval(reload, 3000);
    return () => window.clearInterval(timer);
  }, [running, reload]);

  const cancel = async (b: BulkAction) => {
    setCancelling(b.id);
    try {
      await bulkApi.cancel(b.id);
      toast.success('The action stops after the batch it is working on.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not cancel the action.');
    } finally {
      setCancelling(null);
      reload();
    }
  };

  return (
    <>
      <PageHeader
        title="Bulk actions"
        subtitle={`Changes made to many contacts at once. Actions on more than ${BULK_AT_ONCE.toLocaleString()} contacts run in the background in batches, with a notification when they finish.`}
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Bulk actions' }]}
        extra={
          <Tooltip title="Refresh">
            <Button
              aria-label="Refresh bulk actions"
              icon={<ReloadOutlined />}
              onClick={reload}
              loading={isRefreshing}
            />
          </Tooltip>
        }
      />
      <Card styles={{ body: { padding: 0 } }}>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<BulkAction>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading}
            scroll={{ x: 'max-content' }}
            onRow={(b) => ({
              style: b.id === highlight ? { background: token.colorPrimaryBg } : undefined,
            })}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title="No bulk actions yet. Choose contacts on the contact list, then pick Bulk actions." />
              ),
            }}
            pagination={{
              current: page + 1,
              pageSize: PAGE_SIZE,
              total: meta?.totalElements ?? 0,
              hideOnSinglePage: true,
              onChange: (p) => setPage(p - 1),
            }}
            columns={[
              {
                title: 'Action',
                key: 'action',
                render: (_, b) => (
                  <div>
                    <Typography.Text strong>{b.description}</Typography.Text>
                    <br />
                    <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                      {b.selection}
                    </Typography.Text>
                  </div>
                ),
              },
              {
                title: 'Status',
                key: 'status',
                render: (_, b) =>
                  bulkInProgress(b.status) ? (
                    <div style={{ width: 160 }}>
                      <StatusBadge status={b.status} />
                      <Progress size="small" percent={bulkPercent(b)} />
                    </div>
                  ) : (
                    <Tooltip title={b.message ?? undefined}>
                      <span>
                        <StatusBadge status={b.status} />
                      </span>
                    </Tooltip>
                  ),
              },
              {
                title: 'Contacts',
                key: 'total',
                align: 'right',
                render: (_, b) => <span className="tabular">{b.total.toLocaleString()}</span>,
              },
              {
                title: 'Result',
                key: 'result',
                render: (_, b) =>
                  b.processed > 0 || b.status === 'DONE' ? bulkResultText(b) : '—',
              },
              { title: 'By', dataIndex: 'ownerName' },
              {
                title: 'Started',
                dataIndex: 'createdAt',
                render: (v: string) => formatDateTime(v),
              },
              {
                title: 'Finished',
                dataIndex: 'finishedAt',
                render: (v: string | null) => (v ? formatDateTime(v) : '—'),
              },
              {
                title: '',
                key: 'cancel',
                align: 'right',
                render: (_, b) =>
                  bulkInProgress(b.status) &&
                  (b.cancelRequested ? (
                    <Typography.Text type="secondary">Stopping…</Typography.Text>
                  ) : (
                    <Popconfirm
                      title="Cancel this action?"
                      description="Contacts already changed stay changed."
                      okText="Cancel action"
                      cancelText="Keep going"
                      onConfirm={() => cancel(b)}
                    >
                      <Button size="small" loading={cancelling === b.id}>
                        Cancel
                      </Button>
                    </Popconfirm>
                  )),
              },
            ]}
          />
        )}
      </Card>
    </>
  );
}
