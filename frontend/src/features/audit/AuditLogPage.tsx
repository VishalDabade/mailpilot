import { DownloadOutlined } from '@ant-design/icons';
import {
  Button,
  Card,
  DatePicker,
  Descriptions,
  Drawer,
  Flex,
  Input,
  Select,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDateTime, startOfDayIn } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  actionLabel,
  AUDIT_PERMS,
  auditApi,
  auditValue,
  recordTypeLabel,
  type AuditChange,
  type AuditEntry,
} from './api';

const SIZE = 25;
const DAY = 'YYYY-MM-DD';

/** The filters live in the address, so a filtered view can be shared or opened from a record. */
const KEYS = ['from', 'to', 'actorId', 'action', 'entityType', 'entityId', 'q'] as const;
type Key = (typeof KEYS)[number];

function summary(changes: AuditChange[]): string {
  if (!changes.length) return '—';
  const names = changes.slice(0, 3).map((c) => c.field);
  const more = changes.length - names.length;
  return more > 0 ? `${names.join(', ')} and ${more} more` : names.join(', ');
}

function ActionTag({ action }: { action: string }) {
  const { label, color } = actionLabel(action);
  return (
    <Tag color={color} style={{ marginInlineEnd: 0 }}>
      {label}
    </Tag>
  );
}

/** Who changed what, and when, across MailPilot (F-05). Read-only; entries are kept two years. */
export function AuditLogPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const [open, setOpen] = useState<AuditEntry | null>(null);
  const [exporting, setExporting] = useState(false);

  const value = (k: Key) => params.get(k) ?? undefined;
  const page = Math.max(0, Number(params.get('page') ?? '1') - 1);
  const set = (changes: Partial<Record<Key | 'page', string | undefined>>) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    if (!('page' in changes)) next.delete('page');
    setParams(next, { replace: true });
  };

  // Calendar days in the person's time zone; "to" includes the whole last day.
  const from = value('from');
  const to = value('to');
  const filters = {
    from: from ? startOfDayIn(from) : undefined,
    to: to ? startOfDayIn(dayjs(to).add(1, 'day').format(DAY)) : undefined,
    actorId: value('actorId'),
    action: value('action'),
    entityType: value('entityType'),
    entityId: value('entityId'),
    q: value('q'),
  };

  const options = useApiQuery('audit:filters', (signal) => auditApi.filters(signal));
  const list = useApiQuery(`audit:${page}:${JSON.stringify(filters)}`, (signal) =>
    auditApi.search({ page, size: SIZE, ...filters }, signal),
  );
  const filtered = KEYS.some((k) => value(k));

  const exportCsv = async () => {
    if (exporting) return;
    setExporting(true);
    try {
      const blob = await auditApi.export(filters);
      downloadBlob(`audit-log-${dayjs().format('YYYYMMDD-HHmm')}.csv`, blob);
      toast.success('Export ready. It is recorded in the audit log too.');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      toast.error(err.message);
    } finally {
      setExporting(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Audit log"
        subtitle="Who changed what, and when. Entries cannot be changed and are kept for two years."
        breadcrumb={[{ label: 'Settings' }, { label: 'Audit log' }]}
        extra={
          hasPermission(AUDIT_PERMS.export) && (
            <Button
              icon={<DownloadOutlined />}
              loading={exporting}
              disabled={!list.data?.length}
              onClick={() => void exportCsv()}
            >
              Export CSV
            </Button>
          )
        }
      />

      <Card>
        <Flex gap={8} wrap style={{ marginBottom: 16 }}>
          <DatePicker.RangePicker
            aria-label="Dates"
            allowEmpty={[true, true]}
            value={[from ? dayjs(from) : null, to ? dayjs(to) : null]}
            disabledDate={(d: Dayjs) => d.isAfter(dayjs(), 'day')}
            onChange={(range) =>
              set({ from: range?.[0]?.format(DAY), to: range?.[1]?.format(DAY) })
            }
          />
          <Select
            allowClear
            aria-label="Person"
            placeholder="Anyone"
            style={{ width: 200 }}
            value={value('actorId')}
            loading={options.isLoading}
            showSearch={{ optionFilterProp: 'label' }}
            onChange={(v?: string) => set({ actorId: v })}
            options={(options.data?.actors ?? []).map((a) => ({ value: a.id, label: a.name }))}
          />
          <Select
            allowClear
            aria-label="Action"
            placeholder="Any action"
            style={{ width: 170 }}
            value={value('action')}
            onChange={(v?: string) => set({ action: v })}
            options={(options.data?.actions ?? []).map((a) => ({
              value: a,
              label: actionLabel(a).label,
            }))}
          />
          <Select
            allowClear
            aria-label="Record type"
            placeholder="Any record"
            style={{ width: 190 }}
            value={value('entityType')}
            onChange={(v?: string) => set({ entityType: v, entityId: undefined })}
            options={(options.data?.entityTypes ?? []).map((t) => ({
              value: t,
              label: recordTypeLabel(t),
            }))}
          />
          <Input.Search
            key={value('q') ?? ''}
            allowClear
            aria-label="Search the audit log"
            placeholder="Person's name or record id"
            style={{ width: 260 }}
            defaultValue={value('q')}
            onSearch={(q) => set({ q: q.trim() || undefined })}
          />
          {filtered && (
            <Button type="link" onClick={() => setParams(new URLSearchParams(), { replace: true })}>
              Clear filters
            </Button>
          )}
        </Flex>
        {value('entityId') && (
          <Typography.Paragraph type="secondary">
            Showing the history of one record: {value('entityId')}
          </Typography.Paragraph>
        )}

        {list.error && !list.data ? (
          <ErrorState error={list.error} onRetry={list.reload} />
        ) : (
          <Table<AuditEntry>
            rowKey="id"
            size="middle"
            dataSource={list.data ?? []}
            loading={list.isLoading || list.isRefreshing}
            scroll={{ x: 'max-content' }}
            onRow={(entry) => ({
              onClick: () => setOpen(entry),
              style: { cursor: 'pointer' },
            })}
            pagination={{
              current: page + 1,
              pageSize: SIZE,
              total: list.meta?.totalElements ?? 0,
              showSizeChanger: false,
              hideOnSinglePage: true,
              showTotal: (total) => `${total.toLocaleString()} entries`,
              onChange: (p) => set({ page: p > 1 ? String(p) : undefined }),
            }}
            locale={{
              emptyText: list.isLoading ? (
                <div style={{ height: 80 }} />
              ) : (
                <EmptyState
                  title={filtered ? 'Nothing matches these filters.' : 'Nothing recorded yet.'}
                />
              ),
            }}
            columns={[
              {
                title: 'When',
                dataIndex: 'occurredAt',
                key: 'occurredAt',
                render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
              },
              { title: 'Person', dataIndex: 'actorName', key: 'actorName' },
              {
                title: 'Action',
                dataIndex: 'action',
                key: 'action',
                render: (a: string) => <ActionTag action={a} />,
              },
              {
                title: 'Record',
                key: 'record',
                render: (_: unknown, e) => (
                  <Flex vertical>
                    <span>{recordTypeLabel(e.entityType)}</span>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }} ellipsis>
                      {e.entityId}
                    </Typography.Text>
                  </Flex>
                ),
              },
              {
                title: 'What changed',
                key: 'changes',
                render: (_: unknown, e) => summary(e.changes),
              },
              {
                title: <span className="sr-only">Details</span>,
                key: 'open',
                align: 'right',
                render: (_: unknown, e) => (
                  <Button
                    size="small"
                    aria-label={`Details of ${actionLabel(e.action).label.toLowerCase()} ${recordTypeLabel(e.entityType).toLowerCase()} at ${formatDateTime(e.occurredAt)}`}
                    onClick={(ev) => {
                      ev.stopPropagation();
                      setOpen(e);
                    }}
                  >
                    Details
                  </Button>
                ),
              },
            ]}
          />
        )}
      </Card>

      <EntryDrawer
        entry={open}
        onClose={() => setOpen(null)}
        onHistory={(e) => {
          setOpen(null);
          setParams(new URLSearchParams({ entityType: e.entityType, entityId: e.entityId }), {
            replace: true,
          });
        }}
      />
    </>
  );
}

function EntryDrawer({
  entry,
  onClose,
  onHistory,
}: {
  entry: AuditEntry | null;
  onClose: () => void;
  onHistory: (e: AuditEntry) => void;
}) {
  return (
    <Drawer
      open={entry !== null}
      onClose={onClose}
      title="Audit entry"
      size="large"
      destroyOnHidden
      extra={
        entry && (
          <Button size="small" onClick={() => onHistory(entry)}>
            History of this record
          </Button>
        )
      }
    >
      {!entry ? (
        <Skeleton active />
      ) : (
        <Flex vertical gap={16}>
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="When">{formatDateTime(entry.occurredAt)}</Descriptions.Item>
            <Descriptions.Item label="Person">{entry.actorName}</Descriptions.Item>
            <Descriptions.Item label="Action">
              <ActionTag action={entry.action} />
            </Descriptions.Item>
            <Descriptions.Item label="Record">
              {recordTypeLabel(entry.entityType)}{' '}
              <Typography.Text type="secondary" copyable>
                {entry.entityId}
              </Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="Service">{entry.source}</Descriptions.Item>
            {entry.traceId && (
              <Descriptions.Item label="Trace id">
                <Typography.Text copyable>{entry.traceId}</Typography.Text>
              </Descriptions.Item>
            )}
          </Descriptions>
          <Table<AuditChange>
            rowKey="field"
            size="small"
            pagination={false}
            dataSource={entry.changes}
            scroll={{ x: 'max-content' }}
            locale={{ emptyText: <EmptyState title="No field details for this entry." /> }}
            columns={[
              { title: 'Field', dataIndex: 'field', key: 'field' },
              {
                title: 'Before',
                dataIndex: 'before',
                key: 'before',
                render: (v: unknown) => (
                  <span style={{ wordBreak: 'break-word' }}>{auditValue(v)}</span>
                ),
              },
              {
                title: 'After',
                dataIndex: 'after',
                key: 'after',
                render: (v: unknown) => (
                  <span style={{ wordBreak: 'break-word' }}>{auditValue(v)}</span>
                ),
              },
            ]}
          />
          <Typography.Text type="secondary">
            “Hidden” means the value is sensitive (such as a password) and is never stored.
          </Typography.Text>
        </Flex>
      )}
    </Drawer>
  );
}
