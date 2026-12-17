import { MinusCircleOutlined, SearchOutlined, SwapOutlined } from '@ant-design/icons';
import { Button, Flex, Input, Popconfirm, Select, Space, Table, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDate, formatDateTime, humanize } from '@/shared/ui/format';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import {
  CONTACT_STATUSES,
  contactCount,
  contactName,
  contactsApi,
  MAX_CONTACTS_AT_ONCE,
  type ContactRow,
} from './api';
import { PAGE_SIZES } from './contactQuery';

/**
 * The contacts of a list or group: search, status filter, pages, and (when allowed) choosing rows to
 * take off or move somewhere else.
 */
export function MemberContacts({
  of,
  noun,
  version,
  canChange,
  onAdd,
  onTakeOff,
  onMove,
}: {
  of: { listId: string } | { groupId: string };
  /** "list" or "group", for the texts. */
  noun: 'list' | 'group';
  /** Changes after contacts were added, taken off or moved: reloads and clears the choice. */
  version: number;
  canChange: boolean;
  onAdd: () => void;
  onTakeOff: (contactIds: string[]) => Promise<void>;
  onMove: (contactIds: string[]) => void;
}) {
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [status, setStatus] = useState<string | undefined>();
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [selected, setSelected] = useState<string[]>([]);
  const [removing, setRemoving] = useState(false);
  const key = JSON.stringify([of, q, status, page, size, version]);
  const members = useApiQuery(`members:${key}`, (signal) =>
    contactsApi.list(
      { page, size, sort: 'email', direction: 'asc', q: q || undefined, status, ...of, cf: [] },
      signal,
    ),
  );

  useEffect(() => setPage(0), [q, status]);
  useEffect(() => setSelected([]), [version]);

  const takeOff = async () => {
    setRemoving(true);
    try {
      await onTakeOff(selected);
    } finally {
      setRemoving(false);
    }
  };
  const filtered = Boolean(q || status);
  const offWhat = noun === 'list' ? 'off this list' : 'out of this group';

  return (
    <>
      <Flex gap={12} wrap align="center" role="search" style={{ marginBottom: 12 }}>
        <Input
          allowClear
          prefix={<SearchOutlined />}
          placeholder="Search by email, name or company"
          aria-label={`Search this ${noun}`}
          value={search}
          maxLength={100}
          onChange={(e) => setSearch(e.target.value)}
          style={{ width: 280, maxWidth: '100%' }}
        />
        <Select
          allowClear
          aria-label="Status"
          placeholder="All statuses"
          value={status}
          onChange={(v?: string) => setStatus(v)}
          options={CONTACT_STATUSES.map((s) => ({
            value: s,
            label: humanize(s),
            title: humanize(s),
          }))}
          style={{ width: 160 }}
        />
        <div style={{ flex: 1 }} />
        {canChange && selected.length > 0 && (
          <Space wrap>
            <Typography.Text aria-live="polite">
              {selected.length.toLocaleString()} chosen
            </Typography.Text>
            <Popconfirm
              title={`Take ${contactCount(selected.length)} ${offWhat}?`}
              description="The contacts themselves stay."
              okText="Take off"
              onConfirm={() => void takeOff()}
            >
              <Button icon={<MinusCircleOutlined />} loading={removing}>
                {noun === 'list' ? 'Take off list' : 'Take out of group'}
              </Button>
            </Popconfirm>
            <Button icon={<SwapOutlined />} onClick={() => onMove(selected)}>
              Move to {noun}
            </Button>
          </Space>
        )}
      </Flex>
      {members.error && !members.data ? (
        <ErrorState error={members.error} onRetry={members.reload} />
      ) : (
        <Table<ContactRow>
          rowKey="id"
          dataSource={members.data ?? []}
          loading={members.isLoading || members.isRefreshing}
          scroll={{ x: 'max-content' }}
          rowSelection={
            canChange
              ? {
                  selectedRowKeys: selected,
                  preserveSelectedRowKeys: true,
                  onChange: (keys) => setSelected(keys.map(String).slice(0, MAX_CONTACTS_AT_ONCE)),
                }
              : undefined
          }
          locale={{
            emptyText: members.isLoading ? (
              <div style={{ height: 120 }} />
            ) : (
              <EmptyState
                title={
                  filtered
                    ? `No contacts in this ${noun} match.`
                    : `No contacts in this ${noun} yet.`
                }
              >
                {!filtered && canChange && (
                  <Button type="primary" onClick={onAdd}>
                    Add contacts
                  </Button>
                )}
              </EmptyState>
            ),
          }}
          pagination={{
            current: page + 1,
            pageSize: size,
            total: members.meta?.totalElements ?? 0,
            showSizeChanger: true,
            pageSizeOptions: PAGE_SIZES,
            onChange: (p, s) => {
              setPage(s !== size ? 0 : p - 1);
              setSize(s);
            },
            locale: { items_per_page: '/ page' },
            placement: ['bottomEnd'],
          }}
          columns={[
            {
              title: 'Contact',
              key: 'contact',
              render: (_: unknown, c) => (
                <Flex vertical>
                  <Link to={`/contacts/${c.id}`} style={{ fontWeight: 600 }}>
                    {contactName(c)}
                  </Link>
                  {(c.firstName || c.lastName) && (
                    <Typography.Text type="secondary" style={{ fontSize: 13 }}>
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
            { title: 'Company', dataIndex: 'company', key: 'company' },
            {
              title: 'Added to MailPilot',
              dataIndex: 'createdAt',
              key: 'createdAt',
              render: (iso: string) => (
                <span className="tabular" title={formatDateTime(iso)}>
                  {formatDate(iso)}
                </span>
              ),
            },
          ]}
        />
      )}
    </>
  );
}
