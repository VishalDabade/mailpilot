import { useState } from 'react';
import { Flex, Input, Select, Space, Table, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { LoadError } from '@/features/team/LoadError';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDate, statusColor, tenantsApi, type TenantRow } from './api';

const PAGE_SIZE = 25;

/** Module 1.2: every company on the platform. */
export function TenantsPage() {
  const navigate = useNavigate();
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<string>();
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, reload } = useApiQuery(`tenants:${search}:${status ?? ''}:${page}`, (signal) =>
    tenantsApi.list({ search, status, page, size: PAGE_SIZE }, signal),
  );

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3} style={{ margin: 0 }}>
        Companies
      </Typography.Title>
      <Flex gap={12} wrap>
        <Input.Search
          allowClear
          placeholder="Search by name or code"
          aria-label="Search companies"
          style={{ maxWidth: 320 }}
          onSearch={(v) => {
            setSearch(v.trim());
            setPage(0);
          }}
        />
        <Select
          allowClear
          placeholder="Any status"
          aria-label="Status"
          style={{ width: 160 }}
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={['TRIAL', 'ACTIVE', 'SUSPENDED', 'CLOSED'].map((s) => ({ value: s, label: s[0] + s.slice(1).toLowerCase() }))}
        />
      </Flex>
      {error ? (
        <LoadError what="Companies" error={error} retry={reload} />
      ) : (
        <Table<TenantRow>
          rowKey="id"
          loading={isLoading}
          dataSource={data ?? []}
          onRow={(r) => ({ onClick: () => navigate(`/platform/tenants/${r.id}`), style: { cursor: 'pointer' } })}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: meta?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          columns={[
            {
              title: 'Company',
              dataIndex: 'name',
              render: (name: string, r) => (
                <Space orientation="vertical" size={0}>
                  <Typography.Link>{name}</Typography.Link>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {r.code}
                  </Typography.Text>
                </Space>
              ),
            },
            { title: 'Status', dataIndex: 'status', render: (s: string) => <Tag color={statusColor[s]}>{s}</Tag> },
            { title: 'Plan', dataIndex: 'planName', render: (p: string | null) => p ?? '—' },
            { title: 'Trial ends', dataIndex: 'trialEndsAt', render: formatDate },
            { title: 'Created', dataIndex: 'createdAt', render: formatDate },
          ]}
        />
      )}
    </Space>
  );
}
