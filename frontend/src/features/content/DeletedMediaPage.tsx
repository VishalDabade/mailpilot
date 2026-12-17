import { Button, Card, Table, Tooltip, theme } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { mediaApi, type DeletedMedia } from './mediaApi';

const PAGE_SIZE = 20;

/** Images deleted in the last 30 days; each can be put back until its file is removed for good. */
export function DeletedMediaPage() {
  const { token } = theme.useToken();
  const toast = useToast();
  const [page, setPage] = useState(0);
  const [restoring, setRestoring] = useState<string | null>(null);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `media-deleted:${page}`,
    (signal) => mediaApi.deleted(page, PAGE_SIZE, signal),
  );

  const restore = async (row: DeletedMedia) => {
    setRestoring(row.id);
    try {
      await mediaApi.restore(row.id);
      toast.success(`${row.name} is back in the library.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not restore the image.');
    } finally {
      setRestoring(null);
    }
  };

  return (
    <>
      <PageHeader
        title="Deleted images"
        subtitle="Emails already sent still show these images. After 30 days they are removed for good."
        breadcrumb={[{ label: 'Media library', to: '/media' }, { label: 'Deleted' }]}
      />
      <Card styles={{ body: { padding: 0 } }}>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<DeletedMedia>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading || isRefreshing}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 160 }} />
              ) : (
                <EmptyState title="No deleted images." />
              ),
            }}
            pagination={{
              current: page + 1,
              pageSize: PAGE_SIZE,
              total: meta?.totalElements ?? 0,
              onChange: (p) => setPage(p - 1),
              placement: ['bottomEnd'],
              style: { padding: '0 16px' },
            }}
            columns={[
              {
                title: 'Image',
                key: 'thumb',
                width: 88,
                render: (_: unknown, r) => (
                  <img
                    src={r.thumbUrl}
                    alt=""
                    loading="lazy"
                    style={{
                      width: 64,
                      height: 48,
                      objectFit: 'contain',
                      background: token.colorFillQuaternary,
                      borderRadius: token.borderRadiusSM,
                    }}
                  />
                ),
              },
              { title: 'Name', dataIndex: 'name', key: 'name' },
              {
                title: 'Deleted',
                dataIndex: 'deletedAt',
                key: 'deletedAt',
                render: (iso: string) => (
                  <Tooltip title={formatDateTime(iso)}>
                    <span className="tabular">{formatDate(iso)}</span>
                  </Tooltip>
                ),
              },
              {
                title: 'Removed for good',
                dataIndex: 'removedForGoodAt',
                key: 'removedForGoodAt',
                render: (iso: string) => <span className="tabular">{formatDate(iso)}</span>,
              },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_: unknown, r) => (
                  <Button
                    size="small"
                    loading={restoring === r.id}
                    aria-label={`Restore ${r.name}`}
                    onClick={() => void restore(r)}
                  >
                    Restore
                  </Button>
                ),
              },
            ]}
          />
        )}
      </Card>
    </>
  );
}
