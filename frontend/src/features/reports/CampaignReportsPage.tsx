/**
 * Campaign reports (T-03): sent, delivered, opened, clicked, bounced and unsubscribed over a period, per
 * day and per campaign, with a CSV export. Opens and clicks count people only (machine opens apart).
 */
import { DownloadOutlined } from '@ant-design/icons';
import { Button, Card, Flex, Select, Space, Table, Tag, Tooltip, Typography } from 'antd';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDate } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { count, rate, REPORT_EXPORT, reportApi, type CampaignRow, type Metrics } from './reportApi';
import { DailyChart, PeriodControl, StatTile } from './ReportParts';
import { SERIES_COLORS } from './reportPeriods';
import { usePeriodParams } from './usePeriodParams';

export function CampaignReportsPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const { preset, period, setPeriod } = usePeriodParams();
  const campaignId = params.get('campaignId') ?? undefined;
  const [exporting, setExporting] = useState(false);
  const report = useApiQuery(
    `campaign-report ${period.from} ${period.to} ${campaignId ?? ''}`,
    (signal) => reportApi.campaigns(period, campaignId, signal),
  );
  const data = report.data;

  function chooseCampaign(id?: string) {
    const next = new URLSearchParams(params);
    if (id) next.set('campaignId', id);
    else next.delete('campaignId');
    setParams(next, { replace: true });
  }

  async function exportCsv() {
    setExporting(true);
    try {
      const blob = await reportApi.exportCampaigns(period, campaignId);
      downloadBlob(`campaign-report-${period.from}-to-${period.to}.csv`, blob);
    } catch {
      toast.error('The report could not be exported. Try again.');
    } finally {
      setExporting(false);
    }
  }

  return (
    <>
      <PageHeader
        title="Campaign reports"
        subtitle="How campaigns sent in the period did. Opens and clicks count people; opens by mail scanners are left out."
        extra={
          hasPermission(REPORT_EXPORT) && (
            <Button
              icon={<DownloadOutlined />}
              loading={exporting}
              disabled={!data?.campaigns.length}
              onClick={() => void exportCsv()}
            >
              Export CSV
            </Button>
          )
        }
      />
      <Flex vertical gap={16}>
        <Card size="small">
          <Flex gap={8} wrap align="center" justify="space-between">
            <PeriodControl preset={preset} period={period} onChange={setPeriod} />
            <Select
              allowClear
              aria-label="Campaign"
              placeholder="All campaigns"
              style={{ width: 260 }}
              value={campaignId}
              showSearch={{ optionFilterProp: 'label' }}
              onChange={(v?: string) => chooseCampaign(v)}
              options={(data?.options ?? []).map((o) => ({ value: o.campaignId, label: o.name }))}
            />
          </Flex>
        </Card>
        {report.error ? (
          <ErrorState error={report.error} onRetry={report.reload} />
        ) : !data ? (
          <Card loading />
        ) : (
          <>
            <Totals totals={data.totals} />
            <DailyChart
              title="Per day"
              days={data.days.map((d) => d.date)}
              series={[
                {
                  key: 'sent',
                  label: 'Sent',
                  kind: 'bar',
                  color: SERIES_COLORS.volume,
                  values: data.days.map((d) => d.sent),
                },
                {
                  key: 'uniqueOpens',
                  label: 'Opened',
                  kind: 'line',
                  color: SERIES_COLORS.first,
                  values: data.days.map((d) => d.uniqueOpens),
                },
                {
                  key: 'uniqueClicks',
                  label: 'Clicked',
                  kind: 'line',
                  color: SERIES_COLORS.second,
                  values: data.days.map((d) => d.uniqueClicks),
                },
              ]}
            />
            <Card title="Campaigns">
              {data.campaigns.length ? (
                <CampaignTable rows={data.campaigns} />
              ) : (
                <EmptyState title="No campaigns were sent in this period.">
                  Choose a longer period or another campaign.
                </EmptyState>
              )}
            </Card>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              Days are counted in the {data.timeZone} time zone. A campaign belongs to the period it
              started sending in; the daily chart shows what happened each day.
            </Typography.Text>
          </>
        )}
      </Flex>
    </>
  );
}

function Totals({ totals: t }: { totals: Metrics }) {
  return (
    <Flex gap={12} wrap>
      <StatTile label="Sent" value={count(t.sent)} note={`${count(t.recipients)} recipients`} />
      <StatTile
        label="Delivered"
        value={rate(t.deliveryRate)}
        note={`${count(t.delivered)} emails`}
      />
      <StatTile label="Opened" value={rate(t.openRate)} note={`${count(t.uniqueOpens)} people`} />
      <StatTile
        label="Clicked"
        value={rate(t.clickRate)}
        note={`${count(t.uniqueClicks)} people`}
      />
      <StatTile label="Replied" value={rate(t.replyRate)} note={`${count(t.replied)} people`} />
      <StatTile
        label="Click to open"
        value={rate(t.clickToOpenRate)}
        note="Of the people who opened"
      />
      <StatTile label="Bounced" value={rate(t.bounceRate)} note={`${count(t.bounced)} emails`} />
      <StatTile
        label="Unsubscribed"
        value={rate(t.unsubscribeRate)}
        note={`${count(t.unsubscribed)} people`}
      />
      <StatTile
        label="Complaints"
        value={rate(t.complaintRate)}
        note={`${count(t.complained)} marked as spam`}
      />
    </Flex>
  );
}

function withCount(value: number | null, n: number) {
  return (
    <Space orientation="vertical" size={0} style={{ textAlign: 'right' }}>
      <span>{rate(value)}</span>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {count(n)}
      </Typography.Text>
    </Space>
  );
}

function CampaignTable({ rows }: { rows: CampaignRow[] }) {
  return (
    <Table<CampaignRow>
      size="small"
      rowKey="campaignId"
      scroll={{ x: 'max-content' }}
      pagination={rows.length > 20 ? { pageSize: 20 } : false}
      dataSource={rows}
      columns={[
        {
          title: 'Campaign',
          dataIndex: 'name',
          render: (name: string, r) => (
            <Space orientation="vertical" size={0}>
              <Link to={`/reports/campaigns/${r.campaignId}`}>
                <Typography.Text strong>{name}</Typography.Text>
              </Link>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {r.sentAt ? formatDate(r.sentAt) : 'Not sent'}
                {!r.trackOpens && (
                  <Tooltip title="Opens were not tracked for this campaign">
                    <Tag style={{ marginLeft: 6 }}>Opens off</Tag>
                  </Tooltip>
                )}
                {!r.trackClicks && (
                  <Tooltip title="Clicks were not tracked for this campaign">
                    <Tag style={{ marginLeft: 6 }}>Clicks off</Tag>
                  </Tooltip>
                )}
              </Typography.Text>
            </Space>
          ),
        },
        {
          title: 'Sent',
          align: 'right',
          sorter: (a, b) => a.metrics.sent - b.metrics.sent,
          render: (_, r) => count(r.metrics.sent),
        },
        {
          title: 'Delivered',
          align: 'right',
          render: (_, r) => withCount(r.metrics.deliveryRate, r.metrics.delivered),
        },
        {
          title: 'Opened',
          align: 'right',
          sorter: (a, b) => (a.metrics.openRate ?? -1) - (b.metrics.openRate ?? -1),
          render: (_, r) => withCount(r.metrics.openRate, r.metrics.uniqueOpens),
        },
        {
          title: 'Clicked',
          align: 'right',
          sorter: (a, b) => (a.metrics.clickRate ?? -1) - (b.metrics.clickRate ?? -1),
          render: (_, r) => withCount(r.metrics.clickRate, r.metrics.uniqueClicks),
        },
        {
          title: 'Replied',
          align: 'right',
          sorter: (a, b) => (a.metrics.replyRate ?? -1) - (b.metrics.replyRate ?? -1),
          render: (_, r) => withCount(r.metrics.replyRate, r.metrics.replied),
        },
        {
          title: 'Bounced',
          align: 'right',
          render: (_, r) => withCount(r.metrics.bounceRate, r.metrics.bounced),
        },
        {
          title: 'Unsubscribed',
          align: 'right',
          render: (_, r) => withCount(r.metrics.unsubscribeRate, r.metrics.unsubscribed),
        },
        {
          title: 'Complaints',
          align: 'right',
          render: (_, r) => withCount(r.metrics.complaintRate, r.metrics.complained),
        },
      ]}
    />
  );
}
