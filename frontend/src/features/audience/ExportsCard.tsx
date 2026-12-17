import { DownloadOutlined, ReloadOutlined } from '@ant-design/icons';
import { Button, Card, Progress, Table, Tooltip, Typography, theme } from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDateTime } from '@/shared/ui/format';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { exportInProgress, exportsApi, type ContactExport } from './exportApi';
import { fileSizeText } from './importApi';

const PAGE_SIZE = 20;

/** Past and running exports, with their files for 7 days; `highlight` marks one (from a notification). */
export function ExportsCard({ highlight }: { highlight?: string }) {
  const toast = useToast();
  const { token } = theme.useToken();
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `exports:${page}`,
    (signal) => exportsApi.history(page, PAGE_SIZE, signal),
  );

  const running = (data ?? []).some((e) => exportInProgress(e.status));
  useEffect(() => {
    if (!running) return undefined;
    const timer = window.setInterval(reload, 3000);
    return () => window.clearInterval(timer);
  }, [running, reload]);

  const download = async (e: ContactExport) => {
    try {
      downloadBlob(e.fileName, await exportsApi.file(e.id));
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not download the file.');
      reload();
    }
  };

  return (
    <Card
      title="Exports"
      styles={{ body: { padding: 0 } }}
      style={{ marginTop: 16 }}
      extra={
        <Tooltip title="Refresh">
          <Button
            aria-label="Refresh exports"
            icon={<ReloadOutlined />}
            onClick={reload}
            loading={isRefreshing}
          />
        </Tooltip>
      }
    >
      {error && !data ? (
        <ErrorState error={error} onRetry={reload} />
      ) : (
        <Table<ContactExport>
          rowKey="id"
          dataSource={data ?? []}
          loading={isLoading}
          scroll={{ x: 'max-content' }}
          onRow={(e) => ({
            style: e.id === highlight ? { background: token.colorPrimaryBg } : undefined,
          })}
          locale={{
            emptyText: isLoading ? (
              <div style={{ height: 120 }} />
            ) : (
              <EmptyState title="No exports yet. Export from the contact list, a list or a group." />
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
              title: 'File',
              key: 'file',
              render: (_, e) => (
                <div>
                  <Typography.Text strong>{e.fileName}</Typography.Text>
                  <br />
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {e.description}
                  </Typography.Text>
                </div>
              ),
            },
            {
              title: 'Status',
              key: 'status',
              render: (_, e) =>
                exportInProgress(e.status) && e.totalRows ? (
                  <div style={{ width: 160 }}>
                    <StatusBadge status={e.status} />
                    <Progress
                      size="small"
                      percent={Math.floor((e.writtenRows * 100) / e.totalRows)}
                    />
                  </div>
                ) : (
                  <Tooltip title={e.message ?? undefined}>
                    <span>
                      <StatusBadge status={e.status} />
                    </span>
                  </Tooltip>
                ),
            },
            {
              title: 'Contacts',
              key: 'rows',
              align: 'right',
              render: (_, e) => (
                <span className="tabular">{(e.totalRows ?? 0).toLocaleString()}</span>
              ),
            },
            {
              title: 'Size',
              key: 'size',
              align: 'right',
              render: (_, e) => (e.fileSize === null ? '—' : fileSizeText(e.fileSize)),
            },
            { title: 'By', dataIndex: 'ownerName' },
            {
              title: 'Made',
              dataIndex: 'createdAt',
              render: (v: string) => formatDateTime(v),
            },
            {
              title: 'Kept until',
              dataIndex: 'expiresAt',
              render: (v: string | null) => (v ? formatDateTime(v) : '—'),
            },
            {
              title: '',
              key: 'download',
              render: (_, e) =>
                e.downloadable && (
                  <Button
                    size="small"
                    icon={<DownloadOutlined />}
                    aria-label={`Download ${e.fileName}`}
                    onClick={() => download(e)}
                  >
                    Download
                  </Button>
                ),
            },
          ]}
        />
      )}
    </Card>
  );
}
