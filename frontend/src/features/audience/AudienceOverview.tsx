import { Card, Col, Flex, Row, Segmented, Skeleton, Statistic, Typography } from 'antd';
import { useState } from 'react';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { humanize } from '@/shared/ui/format';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { CONTACT_STATUSES } from './api';
import { GrowthChart } from './GrowthChart';
import {
  OVERVIEW_PERIODS,
  recipientsApi,
  SOURCE_LABELS,
  type OverviewPeriod,
} from './recipientApi';

const PERIOD_LABELS: Record<OverviewPeriod, string> = {
  30: '30 days',
  90: '90 days',
  365: '12 months',
};

function share(n: number, total: number): string {
  return total > 0 ? `${Math.round((n * 100) / total)}%` : '—';
}

/**
 * A group's or list's numbers: contacts, who would receive, contacts by status and by how they came in,
 * and growth. `version` reloads after members change; `inactive` notes a group that is not sent to.
 */
export function AudienceOverview({
  kind,
  id,
  version,
  inactive = false,
}: {
  kind: 'lists' | 'groups';
  id: string;
  version: number;
  inactive?: boolean;
}) {
  const [days, setDays] = useState<OverviewPeriod>(30);
  const { data, error, isLoading, reload } = useApiQuery(
    `overview:${kind}:${id}:${days}:${version}`,
    (signal) => recipientsApi.overview(kind, id, days, signal),
  );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (isLoading && !data) return <Skeleton active />;
  if (!data) return null;
  const noun = kind === 'groups' ? 'group' : 'list';

  return (
    <div>
      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} lg={6}>
          <Statistic title="Contacts" value={data.total} />
        </Col>
        <Col xs={12} lg={6}>
          <Statistic title="Eligible recipients" value={inactive ? 0 : data.eligible} />
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {inactive
              ? 'Inactive: not offered for sending'
              : `${share(data.eligible, data.total)} subscribed`}
          </Typography.Text>
        </Col>
        <Col xs={12} lg={6}>
          <Statistic title={`Added in ${PERIOD_LABELS[days]}`} value={data.added} />
        </Col>
        <Col xs={12} lg={6}>
          <Statistic title={`Taken out in ${PERIOD_LABELS[days]}`} value={data.removed} />
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={24} lg={12}>
          <Card size="small" title="By status">
            {CONTACT_STATUSES.map((s) => (
              <Flex key={s} justify="space-between" align="center" style={{ padding: '4px 0' }}>
                <StatusBadge status={s} />
                <span className="tabular">
                  {(data.byStatus[s] ?? 0).toLocaleString()}{' '}
                  <Typography.Text type="secondary">
                    ({share(data.byStatus[s] ?? 0, data.total)})
                  </Typography.Text>
                </span>
              </Flex>
            ))}
          </Card>
        </Col>
        <Col xs={24} lg={12}>
          <Card size="small" title="How contacts came in">
            {Object.keys(data.bySource).length === 0 ? (
              <Typography.Text type="secondary">No contacts yet.</Typography.Text>
            ) : (
              Object.entries(data.bySource).map(([source, n]) => (
                <Flex key={source} justify="space-between" style={{ padding: '4px 0' }}>
                  <span>{SOURCE_LABELS[source] ?? humanize(source)}</span>
                  <span className="tabular">
                    {n.toLocaleString()}{' '}
                    <Typography.Text type="secondary">({share(n, data.total)})</Typography.Text>
                  </span>
                </Flex>
              ))
            )}
          </Card>
        </Col>
      </Row>

      <Card
        size="small"
        title="Growth"
        extra={
          <Segmented
            size="small"
            aria-label="Period"
            value={days}
            onChange={(v) => setDays(v as OverviewPeriod)}
            options={OVERVIEW_PERIODS.map((p) => ({ value: p, label: PERIOD_LABELS[p] }))}
          />
        }
      >
        {data.added === 0 && data.removed === 0 ? (
          <EmptyState
            title={`No contacts were added to or taken out of this ${noun} in this period.`}
          />
        ) : (
          <GrowthChart points={data.growth} weekly={data.bucket === 'WEEK'} />
        )}
      </Card>
      <Typography.Paragraph
        type="secondary"
        style={{ fontSize: 13, marginTop: 12, marginBottom: 0 }}
      >
        Email results for this {noun} (sent, delivered, opened, clicked, bounced, unsubscribed)
        appear here once campaigns are sent to it.
      </Typography.Paragraph>
    </div>
  );
}
