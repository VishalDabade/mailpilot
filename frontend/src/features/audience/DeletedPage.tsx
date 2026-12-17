import { UndoOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Table } from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError, type ApiResult } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';

interface Deleted {
  id: string;
  name: string;
  deletedAt: string;
  removedForGoodAt: string;
}

const SIZE = 20;

/** Deleted lists or groups that can still be restored; after 30 days they are removed for good. */
export function DeletedPage({
  noun,
  plural,
  path,
  load,
  restore,
}: {
  /** "list" or "group". */
  noun: string;
  /** "Lists" or "Groups". */
  plural: string;
  /** Where the live ones are, such as "/lists". */
  path: string;
  load: (page: number, size: number, signal: AbortSignal) => Promise<ApiResult<Deleted[]>>;
  restore: (id: string) => Promise<unknown>;
}) {
  const toast = useToast();
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `deleted-${noun}:${page}`,
    (signal) => load(page, SIZE, signal),
  );
  const [restoring, setRestoring] = useState<string | null>(null);

  const bringBack = async (d: Deleted) => {
    setRestoring(d.id);
    try {
      await restore(d.id);
      toast.success(`${d.name} restored.`);
      navigate(`${path}/${d.id}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : `Could not restore the ${noun}.`);
      setRestoring(null);
    }
  };

  return (
    <>
      <PageHeader
        title={`Deleted ${plural.toLowerCase()}`}
        subtitle={`Restore a ${noun} within 30 days of deleting it; after that it is removed for good.`}
        breadcrumb={[
          { label: 'Contacts', to: '/contacts' },
          { label: plural, to: path },
          { label: 'Deleted' },
        ]}
      />
      <Card>
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title={`Deleting a ${noun} never deletes its contacts. A restored ${noun} comes back with the contacts that were in it.`}
        />
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Deleted>
            rowKey="id"
            loading={isLoading || isRefreshing}
            dataSource={data ?? []}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title={`No deleted ${plural.toLowerCase()}.`} />
              ),
            }}
            pagination={{
              current: page + 1,
              pageSize: SIZE,
              total: meta?.totalElements ?? 0,
              onChange: (p) => setPage(p - 1),
              placement: ['bottomEnd'],
            }}
            columns={[
              { title: 'Name', dataIndex: 'name', key: 'name' },
              {
                title: 'Deleted',
                dataIndex: 'deletedAt',
                key: 'deletedAt',
                render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
              },
              {
                title: 'Removed for good on',
                dataIndex: 'removedForGoodAt',
                key: 'removedForGoodAt',
                render: (iso: string) => <span className="tabular">{formatDate(iso)}</span>,
              },
              {
                title: <span className="sr-only">Actions</span>,
                key: 'actions',
                align: 'right',
                render: (_: unknown, d) => (
                  <Button
                    size="small"
                    icon={<UndoOutlined />}
                    loading={restoring === d.id}
                    onClick={() => void bringBack(d)}
                    aria-label={`Restore ${d.name}`}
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
