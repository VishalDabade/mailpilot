import { SyncOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Collapse, Flex, Skeleton, Table, Tag, Typography, theme } from 'antd';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  DNS_HOSTS,
  DOMAIN_PERMS,
  domainsApi,
  RECORD_LABELS,
  shortHost,
  type DnsRecord,
  type SendingDomain,
} from './domainApi';
import { DomainRatesCard } from './DomainRatesCard';
import { RecordCheck } from './DomainsPage';
import { InboxReadinessCard } from './InboxReadinessCard';
import { PROVIDER_PERMS } from './providerApi';
import { SendsThroughCard } from './SendsThroughCard';
import { TrackingHostCard } from './TrackingHostCard';

function StatusAlert({ d }: { d: SendingDomain }) {
  if (d.status === 'VERIFIED') {
    return (
      <Alert
        type="success"
        showIcon
        title={`${d.name} is verified.`}
        description={
          <>
            You can add <Link to="/deliverability/accounts?tab=senders">senders</Link> with
            addresses on it.
            {d.records.some((r) => !r.required && r.ok === false) &&
              ' SPF or DMARC still need a change below: without them, more emails land in spam.'}
          </>
        }
      />
    );
  }
  if (d.status === 'NEEDS_ATTENTION') {
    return (
      <Alert
        type="warning"
        showIcon
        title={`${d.name} needs attention.`}
        description={`${d.checkProblem ?? 'A record is missing.'} Its senders cannot send until the records are back.`}
      />
    );
  }
  return (
    <Alert
      type="info"
      showIcon
      title="Add these DNS records at your DNS host, then press Check now."
      description="The ownership and DKIM records are needed to verify the domain; SPF and DMARC are strongly advised. New records usually show within minutes, sometimes up to 48 hours. MailPilot also checks every day."
    />
  );
}

/** One sending domain: the DNS records to add, what was found, and how to add them. */
export function DomainDetailPage() {
  const { id = '' } = useParams();
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const { data, error, isLoading, reload } = useApiQuery(`sending-domain:${id}`, (s) =>
    domainsApi.get(id, s),
  );
  const [checking, setChecking] = useState(false);

  const check = async () => {
    setChecking(true);
    try {
      const r = await domainsApi.check(id);
      if (r.data.status === 'VERIFIED') toast.success(`${r.data.name} is verified.`);
      else toast.error(r.data.checkProblem ?? 'Not verified yet.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The check could not run.');
    } finally {
      setChecking(false);
      reload();
    }
  };

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (isLoading || !data) return <Skeleton active />;
  const d = data;

  return (
    <>
      <PageHeader
        breadcrumb={[{ label: 'Domains', to: '/deliverability/domains' }, { label: d.name }]}
        title={d.name}
        tags={<StatusBadge status={d.status} />}
        subtitle={
          d.lastCheckedAt
            ? `Last checked ${formatDateTime(d.lastCheckedAt)}${d.verifiedAt ? ` · verified ${formatDateTime(d.verifiedAt)}` : ''} · added by ${d.addedByName}`
            : `Not checked yet · added by ${d.addedByName}`
        }
        extra={
          <Button
            type="primary"
            icon={<SyncOutlined />}
            loading={checking}
            onClick={() => void check()}
          >
            Check now
          </Button>
        }
      />
      <Flex vertical gap={16}>
        <StatusAlert d={d} />
        {d.checkProblem?.startsWith('DNS could not be asked') && (
          <Alert type="error" showIcon title={d.checkProblem} />
        )}
        <SendsThroughCard
          domain={d}
          canEdit={hasPermission(DOMAIN_PERMS.create)}
          canSeeProviders={hasPermission(PROVIDER_PERMS.view)}
          onChange={() => reload()}
        />
        <InboxReadinessCard
          domain={d}
          canEdit={hasPermission(DOMAIN_PERMS.create)}
          onChange={() => reload()}
        />
        <DomainRatesCard domain={d.name} />
        <TrackingHostCard
          domain={d}
          canEdit={hasPermission(DOMAIN_PERMS.create)}
          onChange={() => reload()}
        />
        <Card title="DNS records" styles={{ body: { padding: 0 } }}>
          <Table<DnsRecord>
            rowKey="key"
            dataSource={d.records}
            pagination={false}
            scroll={{ x: 'max-content' }}
            columns={[
              {
                title: 'Record',
                key: 'record',
                width: 200,
                render: (_: unknown, r) => (
                  <Flex vertical gap={4} style={{ maxWidth: 200 }}>
                    <Flex gap={6} align="center" wrap>
                      <RecordCheck record={r} />
                      <Tag style={{ marginInlineEnd: 0 }}>
                        {r.required ? 'Required' : 'Advised'}
                      </Tag>
                    </Flex>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {RECORD_LABELS[r.key].purpose}
                    </Typography.Text>
                  </Flex>
                ),
              },
              { title: 'Type', dataIndex: 'type', key: 'type' },
              {
                title: 'Host',
                key: 'host',
                render: (_: unknown, r) => (
                  <Flex vertical gap={2}>
                    <Typography.Text
                      code
                      copyable={{
                        text: shortHost(r.host, d.name),
                        tooltips: ['Copy short host', 'Copied'],
                      }}
                    >
                      {shortHost(r.host, d.name)}
                    </Typography.Text>
                    <Typography.Text
                      type="secondary"
                      style={{ fontSize: 12 }}
                      copyable={{ text: r.host, tooltips: ['Copy full host', 'Copied'] }}
                    >
                      {r.host}
                    </Typography.Text>
                  </Flex>
                ),
              },
              {
                title: 'Value',
                key: 'value',
                render: (_: unknown, r) => (
                  <Flex vertical gap={6} style={{ maxWidth: 460 }}>
                    <Typography.Paragraph
                      code
                      copyable={{ text: r.value, tooltips: ['Copy value', 'Copied'] }}
                      style={{ margin: 0, wordBreak: 'break-all' }}
                    >
                      {r.value}
                    </Typography.Paragraph>
                    {r.found && r.found !== r.value && (
                      <Typography.Text
                        type="secondary"
                        style={{ fontSize: 12, wordBreak: 'break-all' }}
                      >
                        Now in DNS: {r.found}
                      </Typography.Text>
                    )}
                    {r.advice && (
                      <Typography.Text
                        style={{
                          fontSize: 13,
                          color: r.ok === false && r.required ? token.colorError : undefined,
                        }}
                      >
                        {r.advice}
                      </Typography.Text>
                    )}
                  </Flex>
                ),
              },
            ]}
          />
        </Card>
        <Card title="How to add the records">
          <Typography.Paragraph type="secondary">
            Sign in where your domain&apos;s DNS is managed (often where you bought the domain) and
            add a TXT record for each row. Most hosts want the short host; if yours asks for the
            full name, copy the full host instead. Keep any TXT records already there, except a
            second SPF record: a domain may have only one.
          </Typography.Paragraph>
          <Collapse
            size="small"
            items={DNS_HOSTS.map((h) => ({
              key: h.name,
              label: h.name,
              children: <Typography.Text>{h.steps}</Typography.Text>,
            }))}
          />
        </Card>
      </Flex>
    </>
  );
}
