import { SearchOutlined } from '@ant-design/icons';
import { Alert, Flex, Input, Modal, Table, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { contactName, contactsApi, MAX_CONTACTS_AT_ONCE, type ContactRow } from './api';

const SIZE = 10;

/** Finds contacts and hands the chosen ones to `onAdd` (to put them on a list or in a group). */
export function AddContactsDialog({
  title,
  onClose,
  onAdd,
}: {
  title: string;
  onClose: () => void;
  /** Does the work and says how it went; a rejection shows its message in the dialog. */
  onAdd: (contactIds: string[]) => Promise<void>;
}) {
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const found = useApiQuery(`add-contacts:${q}:${page}`, (signal) =>
    contactsApi.list(
      { page, size: SIZE, sort: 'email', direction: 'asc', q: q || undefined, cf: [] },
      signal,
    ),
  );

  const submit = async () => {
    if (!selected.length || busy) return;
    setBusy(true);
    setError(null);
    try {
      await onAdd(selected);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      width={720}
      title={title}
      okText={selected.length ? `Add ${selected.length.toLocaleString()}` : 'Add'}
      okButtonProps={{ loading: busy, disabled: !selected.length }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Flex justify="space-between" align="center" gap={12} style={{ marginBottom: 12 }}>
        <Input
          allowClear
          autoFocus
          prefix={<SearchOutlined />}
          placeholder="Search by email, name or company"
          aria-label="Search contacts to add"
          value={search}
          maxLength={100}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
          style={{ maxWidth: 320 }}
        />
        <Typography.Text type="secondary" aria-live="polite">
          {selected.length.toLocaleString()} chosen
        </Typography.Text>
      </Flex>
      {found.error && !found.data ? (
        <Alert type="error" showIcon title={found.error.message} />
      ) : (
        <Table<ContactRow>
          rowKey="id"
          size="small"
          loading={found.isLoading || found.isRefreshing}
          dataSource={found.data ?? []}
          rowSelection={{
            selectedRowKeys: selected,
            preserveSelectedRowKeys: true,
            onChange: (keys) => setSelected(keys.map(String).slice(0, MAX_CONTACTS_AT_ONCE)),
          }}
          pagination={{
            current: page + 1,
            pageSize: SIZE,
            total: found.meta?.totalElements ?? 0,
            onChange: (p) => setPage(p - 1),
            showSizeChanger: false,
            placement: ['bottomEnd'],
          }}
          columns={[
            {
              title: 'Contact',
              key: 'contact',
              render: (_: unknown, c) => (
                <Flex vertical>
                  <span>{contactName(c)}</span>
                  {(c.firstName || c.lastName) && (
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {c.email}
                    </Typography.Text>
                  )}
                </Flex>
              ),
            },
            {
              title: 'Status',
              dataIndex: 'status',
              key: 'status',
              render: (s: string) => <StatusBadge status={s} />,
            },
          ]}
        />
      )}
    </Modal>
  );
}
