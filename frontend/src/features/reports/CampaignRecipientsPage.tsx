/**
 * Each recipient of one campaign (T-03): who it went to, who opened and how often, who clicked and which
 * links, who bounced, unsubscribed or marked it as spam; filters, search and a CSV export.
 */
import { DownloadOutlined, SearchOutlined } from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  Segmented,
  Select,
  Table,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  count,
  recipientApi,
  REPORT_EXPORT,
  type RecipientRow,
  type RecipientShow,
} from './reportApi';

const SHOW: { value: RecipientShow; label: string }[] = [
  { value: 'ALL', label: 'All' },
  { value: 'OPENED', label: 'Opened' },
  { value: 'CLICKED', label: 'Clicked' },
  { value: 'NOT_OPENED', label: 'Did not open' },
  { value: 'BOUNCED', label: 'Bounced' },
  { value: 'UNSUBSCRIBED', label: 'Unsubscribed' },
  { value: 'COMPLAINED', label: 'Marked as spam' },
];

const STATUS: Record<string, { label: string; color?: string }> = {
  QUEUED: { label: 'Waiting' },
  SENDING: { label: 'Sending' },
  SENT: { label: 'Sent', color: 'success' },
  DEFERRED: { label: 'Trying again', color: 'warning' },
  FAILED: { label: 'Failed', color: 'error' },
  BOUNCED: { label: 'Bounced', color: 'error' },
  COMPLAINED: { label: 'Marked as spam', color: 'volcano' },
  CANCELLED: { label: 'Not sent' },
};
const BOUNCE: Record<string, string> = {
  HARD: 'Hard bounce',
  SOFT: 'Soft bounce',
  BLOCKED: 'Blocked',
};

function times(n: number, first: string | null, verb: string) {
  if (!first) return <Typography.Text type="secondary">–</Typography.Text>;
  return (
    <Tooltip title={`First ${verb} ${formatDateTime(first)}`}>
      <span className="tabular">{n > 0 ? `${n}×` : 'Yes'}</span>
    </Tooltip>
  );
}

export function CampaignRecipientsPage() {
  const { campaignId = '' } = useParams();
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [show, setShow] = useState<RecipientShow>('ALL');
  const [link, setLink] = useState<string>();
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  const [exporting, setExporting] = useState(false);
  const filter = { show, link, q: q || undefined };
  const overview = useApiQuery(`recipients-overview ${campaignId}`, (s) =>
    recipientApi.overview(campaignId, s),
  );
  const list = useApiQuery(`recipients ${campaignId} ${show} ${link ?? ''} ${q} ${page}`, (s) =>
    recipientApi.list(campaignId, filter, page, s),
  );
  const name = overview.data?.name ?? 'Campaign';
  const canSeeContacts = hasPermission('audience.contact.view');

  async function exportCsv() {
    setExporting(true);
    try {
      downloadBlob(
        `campaign-recipients-${campaignId}.csv`,
        await recipientApi.export(campaignId, filter),
      );
    } catch {
      toast.error('The recipients could not be exported. Try again.');
    } finally {
      setExporting(false);
    }
  }

  if (overview.error) {
    return (
      <>
        <PageHeader
          title="Recipients"
          breadcrumb={[
            { label: 'Campaign reports', to: '/reports/campaigns' },
            { label: 'Recipients' },
          ]}
        />
        <ErrorState error={overview.error} onRetry={overview.reload} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title={name}
        subtitle="Each person it was sent to: opened, clicked and which links, bounced or unsubscribed. Opens and clicks count people; mail scanners are left out."
        breadcrumb={[{ label: 'Campaign reports', to: '/reports/campaigns' }, { label: name }]}
        extra={
          hasPermission(REPORT_EXPORT) && (
            <Button
              icon={<DownloadOutlined />}
              loading={exporting}
              disabled={!list.meta?.totalElements}
              onClick={() => void exportCsv()}
            >
              Export CSV
            </Button>
          )
        }
      />
      <Flex vertical gap={16}>
        {overview.data && overview.data.links.length > 0 && (
          <Card title="Links in the email">
            <Table
              size="small"
              rowKey="url"
              pagination={false}
              dataSource={overview.data.links}
              columns={[
                {
                  title: 'Link',
                  dataIndex: 'url',
                  render: (url: string) => (
                    <Typography.Text style={{ wordBreak: 'break-all' }}>{url}</Typography.Text>
                  ),
                },
                { title: 'People', dataIndex: 'people', align: 'right', render: count },
                { title: 'Clicks', dataIndex: 'clicks', align: 'right', render: count },
                {
                  title: '',
                  key: 'who',
                  align: 'right',
                  render: (_, l) =>
                    l.people > 0 && (
                      <Button
                        type="link"
                        size="small"
                        onClick={() => {
                          setLink(l.url);
                          setShow('ALL');
                          setPage(0);
                        }}
                      >
                        Who clicked
                      </Button>
                    ),
                },
              ]}
            />
          </Card>
        )}
        <Card title={`Recipients${overview.data ? ` (${count(overview.data.recipients)})` : ''}`}>
          <Flex gap={8} wrap align="center" style={{ marginBottom: 12 }}>
            <Segmented<RecipientShow>
              aria-label="Show"
              value={show}
              options={SHOW}
              onChange={(v) => {
                setShow(v);
                setPage(0);
              }}
            />
            <Select
              allowClear
              aria-label="Clicked link"
              placeholder="Any link"
              style={{ width: 260 }}
              value={link}
              onChange={(v?: string) => {
                setLink(v);
                setPage(0);
              }}
              options={(overview.data?.links ?? []).map((l) => ({ value: l.url, label: l.url }))}
            />
            <Input
              allowClear
              aria-label="Search by email"
              placeholder="Search by email"
              prefix={<SearchOutlined />}
              style={{ width: 240 }}
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
            />
          </Flex>
          {list.error ? (
            <ErrorState error={list.error} onRetry={list.reload} compact />
          ) : (
            <Table<RecipientRow>
              size="small"
              rowKey="messageId"
              loading={list.isLoading || list.isRefreshing}
              scroll={{ x: 'max-content' }}
              dataSource={list.data ?? []}
              locale={{
                emptyText: <EmptyState title="Nobody matches these filters." />,
              }}
              pagination={{
                current: page + 1,
                pageSize: 20,
                total: list.meta?.totalElements ?? 0,
                showSizeChanger: false,
                onChange: (p) => setPage(p - 1),
              }}
              columns={[
                {
                  title: 'Email',
                  dataIndex: 'email',
                  render: (email: string, r) =>
                    canSeeContacts ? <Link to={`/contacts/${r.contactId}`}>{email}</Link> : email,
                },
                {
                  title: 'Status',
                  key: 'status',
                  render: (_, r) => {
                    const s = STATUS[r.status] ?? { label: r.status };
                    return (
                      <Flex gap={4} wrap>
                        <Tag color={s.color}>{s.label}</Tag>
                        {r.bounce && r.status !== 'BOUNCED' && (
                          <Tag color="error">{BOUNCE[r.bounce] ?? r.bounce}</Tag>
                        )}
                        {r.status === 'BOUNCED' && r.bounce && (
                          <Typography.Text type="secondary">{BOUNCE[r.bounce]}</Typography.Text>
                        )}
                        {r.unsubscribedAt && (
                          <Tooltip title={`Unsubscribed ${formatDateTime(r.unsubscribedAt)}`}>
                            <Tag>Unsubscribed</Tag>
                          </Tooltip>
                        )}
                      </Flex>
                    );
                  },
                },
                {
                  title: 'Sent',
                  dataIndex: 'sentAt',
                  render: (v: string | null) => (v ? formatDateTime(v) : '–'),
                },
                {
                  title: 'Opened',
                  key: 'opened',
                  align: 'right',
                  render: (_, r) => times(r.opens, r.openedAt, 'opened'),
                },
                {
                  title: 'Clicked',
                  key: 'clicked',
                  align: 'right',
                  render: (_, r) => times(r.clicks, r.clickedAt, 'clicked'),
                },
                {
                  title: 'Links clicked',
                  key: 'links',
                  render: (_, r) =>
                    r.links.length ? (
                      <Flex vertical gap={2}>
                        {r.links.map((l) => (
                          <Tooltip
                            key={l.url}
                            title={`First clicked ${formatDateTime(l.firstAt)}, last ${formatDateTime(l.lastAt)}`}
                          >
                            <Typography.Text style={{ maxWidth: 360 }} ellipsis>
                              {l.url}{' '}
                              <Typography.Text type="secondary">({l.clicks}×)</Typography.Text>
                            </Typography.Text>
                          </Tooltip>
                        ))}
                      </Flex>
                    ) : (
                      <Typography.Text type="secondary">–</Typography.Text>
                    ),
                },
              ]}
            />
          )}
        </Card>
      </Flex>
    </>
  );
}
