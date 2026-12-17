import { UndoOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Flex, Table, Typography } from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { contactsApi, type DeletedContact } from './api';

const SIZE = 20;

/** Deleted contacts that can still be restored; after 30 days they are removed for good. */
export function DeletedContactsPage() {
  const toast = useToast();
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `deleted:${page}`,
    (signal) => contactsApi.deleted(page, SIZE, signal),
  );
  const [restoring, setRestoring] = useState<string | null>(null);
  const [chosen, setChosen] = useState<string[]>([]);
  const [restoringMany, setRestoringMany] = useState(false);

  const restoreChosen = async () => {
    setRestoringMany(true);
    try {
      const r = (await contactsApi.restoreMany(chosen)).data;
      toast.success(
        `${r.restored.toLocaleString()} restored${r.skipped ? `, ${r.skipped} skipped` : ''}.`,
      );
      if (r.conflicts.length) {
        toast.error(
          `${r.conflicts.length} not restored: another contact has the address now (${r.conflicts.slice(0, 3).join(', ')}${r.conflicts.length > 3 ? '…' : ''}).`,
        );
      }
      setChosen([]);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not restore the contacts.');
    } finally {
      setRestoringMany(false);
    }
  };

  const restore = async (c: DeletedContact) => {
    setRestoring(c.id);
    try {
      await contactsApi.restore(c.id);
      toast.success(`${c.email} restored.`);
      navigate(`/contacts/${c.id}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not restore the contact.');
      setRestoring(null);
    }
  };

  return (
    <>
      <PageHeader
        title="Deleted contacts"
        subtitle="Restore a contact within 30 days of deleting it; after that it is removed for good."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Deleted' }]}
      />
      <Card>
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="A restored contact comes back with its tags, custom values, status and history."
        />
        {chosen.length > 0 && (
          <Flex gap={8} align="center" style={{ marginBottom: 12 }}>
            <Typography.Text aria-live="polite">
              {chosen.length.toLocaleString()} chosen
            </Typography.Text>
            <Button
              type="primary"
              icon={<UndoOutlined />}
              loading={restoringMany}
              onClick={() => void restoreChosen()}
            >
              Restore chosen
            </Button>
            <Button type="link" onClick={() => setChosen([])}>
              Clear
            </Button>
          </Flex>
        )}
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<DeletedContact>
            rowKey="id"
            loading={isLoading || isRefreshing}
            dataSource={data ?? []}
            rowSelection={{
              selectedRowKeys: chosen,
              preserveSelectedRowKeys: true,
              onChange: (keys) => setChosen(keys.map(String).slice(0, 1000)),
            }}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title="No deleted contacts." />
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
              { title: 'Email', dataIndex: 'email', key: 'email' },
              {
                title: 'Name',
                dataIndex: 'name',
                key: 'name',
                render: (n: string | null) => n ?? '—',
              },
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
                render: (_: unknown, c) => (
                  <Button
                    size="small"
                    icon={<UndoOutlined />}
                    loading={restoring === c.id}
                    onClick={() => void restore(c)}
                    aria-label={`Restore ${c.email}`}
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
