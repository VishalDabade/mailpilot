/** A domain's bounces and complaints over the last 30 days (T-01). */
import { Card, Descriptions, Flex, Typography } from 'antd';
import { Link } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { bounceApi, percent } from './bounceApi';
import { RateLevelTag } from './BouncesTab';

export function DomainRatesCard({ domain }: { domain: string }) {
  const rates = useApiQuery('bounce-rates', (s) => bounceApi.rates(s));
  const r = rates.data?.find((x) => x.domain === domain);
  return (
    <Card
      title="Bounces and complaints, last 30 days"
      loading={rates.isLoading}
      extra={<Link to="/deliverability/accounts?tab=bounces">All bounces</Link>}
    >
      {!r || r.sent === 0 ? (
        <Typography.Text type="secondary">
          Nothing was sent from {domain} in the last 30 days.
        </Typography.Text>
      ) : (
        <Flex vertical gap={12}>
          <RateLevelTag level={r.level} />
          <Descriptions
            size="small"
            column={{ xs: 1, sm: 2, md: 4 }}
            items={[
              { key: 'sent', label: 'Sent', children: r.sent.toLocaleString() },
              {
                key: 'bounces',
                label: 'Bounces (keep under 2%)',
                children: `${percent(r.bounceRate)} · ${(r.hard + r.soft).toLocaleString()}`,
              },
              {
                key: 'complaints',
                label: 'Complaints (keep under 0.1%)',
                children: `${percent(r.complaintRate, 2)} · ${r.complaints.toLocaleString()}`,
              },
              {
                key: 'blocked',
                label: 'Blocked',
                children: `${percent(r.blockedRate)} · ${r.blocked.toLocaleString()}`,
              },
            ]}
          />
          {r.advice && <Typography.Text>{r.advice}</Typography.Text>}
        </Flex>
      )}
    </Card>
  );
}
