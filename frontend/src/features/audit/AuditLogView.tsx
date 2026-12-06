import { useState } from 'react';
import { Button, DatePicker, Descriptions, Flex, Select, Table, Tag, Typography } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { LoadError } from '@/features/team/LoadError';
import type { ApiResult } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import type { AuditCategory, AuditEntry, AuditFilter } from './api';
import { describeAction } from './actions';

const CATEGORIES: { value: AuditCategory; label: string }[] = [
  { value: 'PEOPLE', label: 'People' },
  { value: 'PERMISSIONS', label: 'Roles and permissions' },
  { value: 'SECURITY', label: 'Security' },
  { value: 'CONFIGURATION', label: 'Settings and workspaces' },
  { value: 'SUBSCRIPTION', label: 'Subscription and plans' },
  { value: 'COMPANY', label: 'Company status' },
  { value: 'OTHER', label: 'Other' },
];

const PAGE_SIZE = 25;

function value(v: unknown): string {
  if (v === null || v === undefined || v === '') return '—';
  if (typeof v === 'object') {
    const o = v as Record<string, unknown>;
    if ('from' in o && 'to' in o) return `${value(o.from)} → ${value(o.to)}`;
    return JSON.stringify(v);
  }
  return String(v);
}

function Details({ entry, showTenant }: { entry: AuditEntry; showTenant: boolean }) {
  const changes = Object.entries(entry.changes ?? {});
  return (
    <Descriptions column={1} size="small" bordered>
      {changes.map(([k, v]) => (
        <Descriptions.Item key={k} label={k}>
          {value(v)}
        </Descriptions.Item>
      ))}
      {changes.length === 0 && <Descriptions.Item label="Changes">No details recorded</Descriptions.Item>}
      <Descriptions.Item label="Action code">{entry.action}</Descriptions.Item>
      {entry.entityType && (
        <Descriptions.Item label="Record">
          {entry.entityType} {entry.entityId ?? ''}
        </Descriptions.Item>
      )}
      {entry.ip && <Descriptions.Item label="IP address">{entry.ip}</Descriptions.Item>}
      {entry.userAgent && <Descriptions.Item label="Browser">{entry.userAgent}</Descriptions.Item>}
      {showTenant && <Descriptions.Item label="Company">{entry.tenantId ?? 'None (platform-wide)'}</Descriptions.Item>}
      {entry.traceId && <Descriptions.Item label="Trace id">{entry.traceId}</Descriptions.Item>}
    </Descriptions>
  );
}

/**
 * Module 36.2: a searchable audit log, newest first. `load` decides whose records (the company's own,
 * or the console's view); `cacheKey` must identify that scope.
 */
export function AuditLogView({
  cacheKey,
  load,
  showTenant = false,
}: {
  cacheKey: string;
  load: (filter: AuditFilter, signal: AbortSignal) => Promise<ApiResult<AuditEntry[]>>;
  showTenant?: boolean;
}) {
  const [category, setCategory] = useState<string>();
  const [range, setRange] = useState<[Dayjs, Dayjs] | null>(null);
  const [actor, setActor] = useState<{ id: string; name: string }>();
  const [page, setPage] = useState(0);
  const filter: AuditFilter = {
    category,
    actorId: actor?.id,
    from: range ? range[0].startOf('day').toISOString() : undefined,
    to: range ? range[1].add(1, 'day').startOf('day').toISOString() : undefined,
    page,
    size: PAGE_SIZE,
  };
  const { data, meta, error, isLoading, reload } = useApiQuery(`audit:${cacheKey}:${JSON.stringify(filter)}`, (s) =>
    load(filter, s),
  );
  const filtered = Boolean(category || range || actor);

  return (
    <Flex vertical gap={12}>
      <Flex wrap gap={8} align="center">
        <Select
          allowClear
          placeholder="All activity"
          aria-label="Filter by area"
          style={{ minWidth: 220 }}
          options={CATEGORIES}
          value={category}
          onChange={(v?: string) => {
            setCategory(v);
            setPage(0);
          }}
        />
        <DatePicker.RangePicker
          aria-label="Filter by date"
          value={range}
          disabledDate={(d) => d.isAfter(dayjs(), 'day')}
          onChange={(v) => {
            setRange(v && v[0] && v[1] ? [v[0], v[1]] : null);
            setPage(0);
          }}
        />
        {actor && (
          <Tag
            closable
            onClose={() => {
              setActor(undefined);
              setPage(0);
            }}
          >
            By {actor.name}
          </Tag>
        )}
      </Flex>
      {error ? (
        <LoadError what="The audit log" error={error} retry={reload} />
      ) : (
        <Table<AuditEntry>
          size="small"
          rowKey="id"
          loading={isLoading}
          dataSource={data ?? []}
          locale={{ emptyText: filtered ? 'Nothing matches these filters' : 'No activity recorded yet' }}
          expandable={{ expandedRowRender: (e) => <Details entry={e} showTenant={showTenant} /> }}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: meta?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          columns={[
            {
              title: 'When',
              dataIndex: 'occurredAt',
              width: 170,
              render: (t: string) => dayjs(t).format('D MMM YYYY, HH:mm'),
            },
            {
              title: 'Who',
              key: 'who',
              render: (_, e) => {
                const name = e.actorName ?? (e.actorType === 'SYSTEM' ? 'MailPilot (automatic)' : 'Unknown');
                if (!e.actorId) return name;
                return (
                  <Button
                    type="link"
                    size="small"
                    style={{ padding: 0 }}
                    title="Show only this person's activity"
                    onClick={() => {
                      setActor({ id: e.actorId!, name });
                      setPage(0);
                    }}
                  >
                    {name}
                  </Button>
                );
              },
            },
            { title: 'What happened', dataIndex: 'action', render: (a: string) => describeAction(a) },
            {
              title: 'Area',
              dataIndex: 'category',
              render: (c: AuditCategory) => <Tag>{CATEGORIES.find((x) => x.value === c)?.label ?? c}</Tag>,
            },
          ]}
        />
      )}
      <Typography.Text type="secondary">
        Records cannot be changed or deleted. Expand a row to see what changed.
      </Typography.Text>
    </Flex>
  );
}
