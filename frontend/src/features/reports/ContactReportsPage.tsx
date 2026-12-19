/**
 * Contact reports (T-03): how the audience grew over a period, where contacts came from, and how lists and
 * groups engage (members who opened or clicked a campaign email), each with a CSV export.
 */
import { DownloadOutlined } from '@ant-design/icons';
import { Button, Card, Flex, Select, Table, Tabs, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { downloadBlob } from '@/shared/ui/csv';
import { humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  count,
  rate,
  REPORT_EXPORT,
  reportApi,
  type AudienceRow,
  type ContactFilter,
  type ContactSource,
  type Period,
} from './reportApi';
import { DailyChart, PeriodControl, StatTile } from './ReportParts';
import { SERIES_COLORS } from './reportPeriods';
import { usePeriodParams } from './usePeriodParams';

type Tab = 'contacts' | 'lists' | 'groups';
const SOURCES: { value: ContactSource; label: string }[] = [
  { value: 'MANUAL', label: 'Added by hand' },
  { value: 'IMPORT', label: 'Imported' },
  { value: 'FORM', label: 'Sign-up form' },
  { value: 'API', label: 'API' },
];
const sourceLabel = (s: string) => SOURCES.find((o) => o.value === s)?.label ?? humanize(s);

export function ContactReportsPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const { preset, period, setPeriod } = usePeriodParams();
  const tab =
    (['contacts', 'lists', 'groups'] as Tab[]).find((t) => t === params.get('tab')) ?? 'contacts';
  const filter: ContactFilter = {
    source: (params.get('source') as ContactSource | null) ?? undefined,
    listId: params.get('listId') ?? undefined,
    groupId: params.get('groupId') ?? undefined,
  };
  const key = `${period.from} ${period.to}`;
  const lists = useApiQuery(`report-lists ${key}`, (s) => reportApi.audiences('lists', period, s));
  const groups = useApiQuery(`report-groups ${key}`, (s) =>
    reportApi.audiences('groups', period, s),
  );
  const [exporting, setExporting] = useState(false);

  function set(name: string, value?: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next, { replace: true });
  }

  async function exportCsv() {
    setExporting(true);
    try {
      const blob =
        tab === 'contacts'
          ? await reportApi.exportContacts(period, filter)
          : await reportApi.exportAudiences(tab, period);
      downloadBlob(
        `${tab === 'contacts' ? 'contact' : tab.slice(0, -1)}-report-${period.from}-to-${period.to}.csv`,
        blob,
      );
    } catch {
      toast.error('The report could not be exported. Try again.');
    } finally {
      setExporting(false);
    }
  }

  return (
    <>
      <PageHeader
        title="Contact reports"
        subtitle="How your audience grew, where contacts came from, and which lists and groups engage."
        extra={
          hasPermission(REPORT_EXPORT) && (
            <Button
              icon={<DownloadOutlined />}
              loading={exporting}
              onClick={() => void exportCsv()}
            >
              Export CSV
            </Button>
          )
        }
      />
      <Flex vertical gap={16}>
        <Card size="small">
          <PeriodControl preset={preset} period={period} onChange={setPeriod} />
        </Card>
        <Tabs
          activeKey={tab}
          onChange={(t) => set('tab', t === 'contacts' ? undefined : t)}
          items={[
            {
              key: 'contacts',
              label: 'Contacts',
              children: (
                <Flex vertical gap={16}>
                  <Flex gap={8} wrap>
                    <Select
                      allowClear
                      aria-label="Source"
                      placeholder="Any source"
                      style={{ width: 170 }}
                      value={filter.source}
                      onChange={(v?: string) => set('source', v)}
                      options={SOURCES}
                    />
                    <Select
                      allowClear
                      aria-label="List"
                      placeholder="Any list"
                      style={{ width: 220 }}
                      value={filter.listId}
                      loading={lists.isLoading}
                      showSearch={{ optionFilterProp: 'label' }}
                      onChange={(v?: string) => set('listId', v)}
                      options={(lists.data ?? []).map((l) => ({ value: l.id, label: l.name }))}
                    />
                    <Select
                      allowClear
                      aria-label="Group"
                      placeholder="Any group"
                      style={{ width: 220 }}
                      value={filter.groupId}
                      loading={groups.isLoading}
                      showSearch={{ optionFilterProp: 'label' }}
                      onChange={(v?: string) => set('groupId', v)}
                      options={(groups.data ?? []).map((g) => ({ value: g.id, label: g.name }))}
                    />
                  </Flex>
                  <ContactsTab period={period} filter={filter} />
                </Flex>
              ),
            },
            {
              key: 'lists',
              label: 'Lists',
              children: <AudienceTable kind="List" query={lists} />,
            },
            {
              key: 'groups',
              label: 'Groups',
              children: <AudienceTable kind="Group" query={groups} />,
            },
          ]}
        />
      </Flex>
    </>
  );
}

function ContactsTab({ period, filter }: { period: Period; filter: ContactFilter }) {
  const report = useApiQuery(
    `contact-report ${period.from} ${period.to} ${filter.source ?? ''} ${filter.listId ?? ''} ${filter.groupId ?? ''}`,
    (signal) => reportApi.contacts(period, filter, signal),
  );
  if (report.error) return <ErrorState error={report.error} onRetry={report.reload} />;
  const data = report.data;
  if (!data) return <Card loading />;
  const s = data.summary;
  const sourceTotal = data.sources.reduce((n, x) => n + x.contacts, 0);
  return (
    <>
      <Flex gap={12} wrap>
        <StatTile label="Contacts" value={count(s.total)} note="Now" />
        <StatTile label="Added" value={count(s.added)} note="In the period" />
        <StatTile label="Deleted" value={count(s.deleted)} note="In the period" />
        <StatTile label="Unsubscribed" value={count(s.unsubscribed)} note="In the period" />
        <StatTile label="Bounced" value={count(s.bounced)} note="Addresses that stopped working" />
        <StatTile label="Complained" value={count(s.complained)} note="Marked an email as spam" />
        <StatTile
          label="Active"
          value={rate(s.activeRate)}
          note={`${count(s.active)} opened or clicked`}
        />
      </Flex>
      <DailyChart
        title="Contacts per day"
        days={data.days.map((d) => d.date)}
        series={[
          {
            key: 'added',
            label: 'Added',
            kind: 'bar',
            color: SERIES_COLORS.volume,
            values: data.days.map((d) => d.added),
          },
          {
            key: 'total',
            label: 'Contacts at the end of the day',
            kind: 'line',
            color: SERIES_COLORS.first,
            values: data.days.map((d) => d.total),
          },
        ]}
      />
      <Flex gap={16} wrap>
        <Card title="Where new contacts came from" style={{ flex: '1 1 320px' }}>
          {data.sources.length ? (
            <Flex vertical gap={10}>
              {data.sources.map((x) => (
                <div key={x.source}>
                  <Flex justify="space-between">
                    <Typography.Text>{sourceLabel(x.source)}</Typography.Text>
                    <Typography.Text strong>
                      {count(x.contacts)} ({rate(sourceTotal ? x.contacts / sourceTotal : null)})
                    </Typography.Text>
                  </Flex>
                  <svg width="100%" height={8} aria-hidden>
                    <rect width="100%" height={8} rx={4} fill="rgba(0,0,0,0.04)" />
                    <rect
                      width={`${sourceTotal ? (x.contacts / sourceTotal) * 100 : 0}%`}
                      height={8}
                      rx={4}
                      fill={SERIES_COLORS.first}
                    />
                  </svg>
                </div>
              ))}
            </Flex>
          ) : (
            <EmptyState title="No contacts were added in this period." />
          )}
        </Card>
        <Card title="Contacts by status" style={{ flex: '1 1 320px' }}>
          {Object.keys(s.byStatus).length ? (
            <Flex vertical gap={6}>
              {Object.entries(s.byStatus).map(([status, n]) => (
                <Flex key={status} justify="space-between">
                  <Typography.Text>{humanize(status)}</Typography.Text>
                  <Typography.Text strong>{count(n)}</Typography.Text>
                </Flex>
              ))}
            </Flex>
          ) : (
            <EmptyState title="No contacts match." />
          )}
        </Card>
      </Flex>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Days are counted in the {data.timeZone} time zone. Active contacts opened or clicked a
        campaign email in the period. The list and group filters keep the contacts in them now.
      </Typography.Text>
    </>
  );
}

function AudienceTable({
  kind,
  query,
}: {
  kind: 'List' | 'Group';
  query: {
    data?: AudienceRow[];
    error?: import('@/shared/api/client').ApiError;
    reload: () => void;
  };
}) {
  if (query.error) return <ErrorState error={query.error} onRetry={query.reload} />;
  if (!query.data) return <Card loading />;
  if (!query.data.length)
    return (
      <Card>
        <EmptyState title={`No ${kind.toLowerCase()}s yet.`} />
      </Card>
    );
  return (
    <Card>
      <Table<AudienceRow>
        size="small"
        rowKey="id"
        scroll={{ x: 'max-content' }}
        pagination={query.data.length > 20 ? { pageSize: 20 } : false}
        dataSource={query.data}
        columns={[
          {
            title: kind,
            dataIndex: 'name',
            render: (name: string, r) => (
              <Flex gap={6} align="center">
                <Typography.Text strong>{name}</Typography.Text>
                {r.status && r.status !== 'ACTIVE' && <Tag>{humanize(r.status)}</Tag>}
              </Flex>
            ),
          },
          {
            title: 'Members',
            dataIndex: 'members',
            align: 'right',
            sorter: (a, b) => a.members - b.members,
            render: count,
          },
          { title: 'Added in the period', dataIndex: 'added', align: 'right', render: count },
          {
            title: 'Active members',
            align: 'right',
            sorter: (a, b) => (a.activeRate ?? -1) - (b.activeRate ?? -1),
            render: (_, r) => `${count(r.active)} (${rate(r.activeRate)})`,
          },
          { title: 'Emails opened', dataIndex: 'opened', align: 'right', render: count },
          { title: 'Links clicked', dataIndex: 'clicked', align: 'right', render: count },
        ]}
      />
    </Card>
  );
}
