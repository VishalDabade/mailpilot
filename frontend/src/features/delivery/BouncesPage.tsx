/**
 * Bounces and complaints (T-01): the mailboxes bounce reports are read from, each From domain's rates over
 * 30 days, and the latest bounces and complaints.
 */
import {
  CheckCircleFilled,
  CloseCircleFilled,
  DeleteOutlined,
  EditOutlined,
  ExclamationCircleFilled,
  MinusCircleOutlined,
  PlusOutlined,
  ReloadOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  Modal,
  Segmented,
  Space,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { BounceMailboxDialog } from './BounceMailboxDialog';
import {
  bounceApi,
  KIND_HELP,
  KIND_LABELS,
  percent,
  type Bounce,
  type BounceKind,
  type BounceMailbox,
  type DomainRates,
  type MailboxInput,
  type RateLevel,
} from './bounceApi';
import { PROVIDER_PERMS } from './providerApi';

const PAGE = 20;
const KIND_COLORS: Record<BounceKind, string> = {
  HARD: 'error',
  SOFT: 'warning',
  BLOCKED: 'magenta',
  COMPLAINT: 'volcano',
};

/** A rate level in a word and an icon (never color alone). */
export function RateLevelTag({ level }: { level: RateLevel }) {
  const { token } = theme.useToken();
  if (level === 'FAIL')
    return (
      <Flex gap={6} align="center">
        <CloseCircleFilled style={{ color: token.colorError }} />
        <Typography.Text strong>Too high</Typography.Text>
      </Flex>
    );
  if (level === 'WARN')
    return (
      <Flex gap={6} align="center">
        <ExclamationCircleFilled style={{ color: token.colorWarning }} />
        <Typography.Text strong>Watch</Typography.Text>
      </Flex>
    );
  if (level === 'OK')
    return (
      <Flex gap={6} align="center">
        <CheckCircleFilled style={{ color: token.colorSuccess }} />
        <Typography.Text>Healthy</Typography.Text>
      </Flex>
    );
  return (
    <Flex gap={6} align="center">
      <MinusCircleOutlined style={{ color: token.colorTextTertiary }} />
      <Typography.Text type="secondary">Nothing sent</Typography.Text>
    </Flex>
  );
}

function ReadStatus({ m }: { m: BounceMailbox }) {
  const { token } = theme.useToken();
  if (m.checkOk === null || !m.checkedAt)
    return (
      <Flex gap={6} align="center">
        <MinusCircleOutlined style={{ color: token.colorTextTertiary }} />
        <Typography.Text type="secondary">Not read yet</Typography.Text>
      </Flex>
    );
  return (
    <Flex vertical gap={2} style={{ maxWidth: 340 }}>
      <Flex gap={6} align="center">
        {m.checkOk ? (
          <CheckCircleFilled style={{ color: token.colorSuccess }} />
        ) : (
          <CloseCircleFilled style={{ color: token.colorError }} />
        )}
        <Typography.Text strong>{m.checkOk ? 'Read' : 'Failed'}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {formatDateTime(m.checkedAt)}
        </Typography.Text>
      </Flex>
      {m.checkMessage && (
        <Typography.Text type={m.checkOk ? 'secondary' : 'danger'} style={{ fontSize: 13 }}>
          {m.checkMessage}
        </Typography.Text>
      )}
    </Flex>
  );
}

function Mailboxes() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [modal, holder] = Modal.useModal();
  const list = useApiQuery('bounce-mailboxes', (s) => bounceApi.mailboxes(s));
  const [editing, setEditing] = useState<BounceMailbox | 'new' | null>(null);
  const [reading, setReading] = useState<string | null>(null);
  const canCreate = hasPermission(PROVIDER_PERMS.create);
  const canEdit = hasPermission(PROVIDER_PERMS.update);
  const canDelete = hasPermission(PROVIDER_PERMS.delete);

  const read = async (m: BounceMailbox) => {
    setReading(m.id);
    try {
      const r = await bounceApi.read(m);
      if (r.data.ok) toast.success(`${m.name}: ${r.data.message}.`);
      else toast.error(`${m.name}: ${r.data.message}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The mailbox could not be read.');
    } finally {
      setReading(null);
      list.reload();
    }
  };

  const save = async (input: MailboxInput) => {
    const r =
      editing === 'new' || editing === null
        ? await bounceApi.addMailbox(input)
        : await bounceApi.updateMailbox(editing, input);
    setEditing(null);
    list.reload();
    if (r.data.enabled) void read(r.data);
  };

  return (
    <Card
      title="Mailboxes (bounces and replies)"
      extra={
        canCreate && (
          <Button icon={<PlusOutlined />} onClick={() => setEditing('new')}>
            Add mailbox
          </Button>
        )
      }
    >
      {holder}
      <Typography.Paragraph type="secondary" style={{ marginTop: 0 }}>
        Receiving servers send most bounces back later, as emails to the From address, and people
        reply to it too. MailPilot reads these mailboxes every 5 minutes, read-only: it catches
        bounce and complaint reports (from Outlook.com, Yahoo and others that send them) and keeps
        replies to your campaign emails on the Replies page. Add each From address’s mailbox.
      </Typography.Paragraph>
      {list.error && !list.data ? (
        <ErrorState error={list.error} onRetry={list.reload} />
      ) : (
        <Table<BounceMailbox>
          rowKey="id"
          size="small"
          loading={list.isLoading}
          dataSource={list.data ?? []}
          pagination={false}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <EmptyState title="No mailboxes yet.">
                <Typography.Text type="secondary">
                  Until you add one, only bounces refused while sending are counted, and replies are
                  not shown in MailPilot.
                </Typography.Text>
              </EmptyState>
            ),
          }}
          columns={[
            {
              title: 'Mailbox',
              key: 'name',
              render: (_: unknown, m) => (
                <Flex vertical>
                  <Typography.Text strong>
                    {m.name} {!m.enabled && <Tag style={{ marginInlineStart: 6 }}>Off</Tag>}
                  </Typography.Text>
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {m.username} · {m.host}:{m.port} · {m.folder}
                    {m.authMethod === 'MICROSOFT' && (
                      <Tag color="blue" style={{ marginInlineStart: 6 }}>
                        Microsoft 365
                      </Tag>
                    )}
                  </Typography.Text>
                </Flex>
              ),
            },
            { title: 'Last read', key: 'read', render: (_: unknown, m) => <ReadStatus m={m} /> },
            {
              title: 'Bounces found',
              dataIndex: 'reportsFound',
              key: 'found',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
            {
              title: 'Replies found',
              dataIndex: 'repliesFound',
              key: 'replies',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
            {
              title: '',
              key: 'actions',
              align: 'right',
              render: (_: unknown, m) => (
                <Space>
                  {canEdit && (
                    <Button
                      size="small"
                      icon={<ReloadOutlined />}
                      loading={reading === m.id}
                      onClick={() => void read(m)}
                    >
                      Read now
                    </Button>
                  )}
                  {canEdit && (
                    <Button
                      size="small"
                      icon={<EditOutlined />}
                      aria-label={`Edit ${m.name}`}
                      onClick={() => setEditing(m)}
                    />
                  )}
                  {canDelete && (
                    <Button
                      size="small"
                      danger
                      icon={<DeleteOutlined />}
                      aria-label={`Remove ${m.name}`}
                      onClick={() =>
                        void modal.confirm({
                          title: `Remove ${m.name}?`,
                          content:
                            'MailPilot stops reading it. Bounces already found are kept. Nothing in the mailbox changes.',
                          okText: 'Remove',
                          okButtonProps: { danger: true },
                          onOk: async () => {
                            try {
                              await bounceApi.removeMailbox(m);
                              toast.success(`${m.name} removed.`);
                            } catch (err) {
                              toast.error(
                                err instanceof ApiError ? err.message : 'It could not be removed.',
                              );
                            } finally {
                              list.reload();
                            }
                          },
                        })
                      }
                    />
                  )}
                </Space>
              ),
            },
          ]}
        />
      )}
      {editing && (
        <BounceMailboxDialog
          mailbox={editing === 'new' ? null : editing}
          onSave={save}
          onClose={() => setEditing(null)}
        />
      )}
    </Card>
  );
}

function Rates() {
  const rates = useApiQuery('bounce-rates', (s) => bounceApi.rates(s));
  return (
    <Card title="By From domain, last 30 days" style={{ marginTop: 16 }}>
      {rates.error && !rates.data ? (
        <ErrorState error={rates.error} onRetry={rates.reload} />
      ) : (
        <Table<DomainRates>
          rowKey="domain"
          size="small"
          loading={rates.isLoading}
          dataSource={rates.data ?? []}
          pagination={false}
          scroll={{ x: 'max-content' }}
          locale={{ emptyText: <EmptyState title="Nothing sent in the last 30 days." /> }}
          expandable={{
            rowExpandable: (r) => r.advice !== null,
            expandedRowRender: (r) => <Typography.Text>{r.advice}</Typography.Text>,
          }}
          columns={[
            { title: 'Domain', dataIndex: 'domain', key: 'domain' },
            {
              title: 'Sent',
              dataIndex: 'sent',
              key: 'sent',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
            {
              title: (
                <Tooltip title="Hard and soft bounces per email sent. Keep it under 2%.">
                  Bounces
                </Tooltip>
              ),
              key: 'bounces',
              align: 'right',
              render: (_: unknown, r) => (
                <span className="tabular">
                  {r.sent ? percent(r.bounceRate) : '–'} ({(r.hard + r.soft).toLocaleString()})
                </span>
              ),
            },
            {
              title: (
                <Tooltip title="Marked as spam per email sent. Gmail and Yahoo reject senders above 0.3%; keep it under 0.1%.">
                  Complaints
                </Tooltip>
              ),
              key: 'complaints',
              align: 'right',
              render: (_: unknown, r) => (
                <span className="tabular">
                  {r.sent ? percent(r.complaintRate, 2) : '–'} ({r.complaints.toLocaleString()})
                </span>
              ),
            },
            {
              title: (
                <Tooltip title="Refused as spam or by policy: about your sender, not the address.">
                  Blocked
                </Tooltip>
              ),
              key: 'blocked',
              align: 'right',
              render: (_: unknown, r) => (
                <span className="tabular">
                  {r.sent ? percent(r.blockedRate) : '–'} ({r.blocked.toLocaleString()})
                </span>
              ),
            },
            {
              title: 'Health',
              key: 'level',
              render: (_: unknown, r) => <RateLevelTag level={r.level} />,
            },
          ]}
        />
      )}
    </Card>
  );
}

function Latest() {
  const { token } = theme.useToken();
  const [kind, setKind] = useState<BounceKind | 'ALL'>('ALL');
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  const list = useApiQuery(`bounces:${kind}:${q}:${page}`, (s) =>
    bounceApi.list(
      { page, size: PAGE, kind: kind === 'ALL' ? undefined : kind, search: q || undefined },
      s,
    ),
  );
  return (
    <Card title="Latest bounces and complaints" style={{ marginTop: 16 }}>
      <Flex gap={12} wrap align="center" style={{ marginBottom: 12 }}>
        <Segmented<BounceKind | 'ALL'>
          aria-label="Show"
          value={kind}
          onChange={(v) => {
            setKind(v);
            setPage(0);
          }}
          options={[
            { value: 'ALL', label: 'All' },
            { value: 'HARD', label: 'Hard' },
            { value: 'SOFT', label: 'Soft' },
            { value: 'BLOCKED', label: 'Blocked' },
            { value: 'COMPLAINT', label: 'Complaints' },
          ]}
        />
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search address or domain"
          aria-label="Search address or domain"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
          style={{ width: 260 }}
        />
      </Flex>
      {list.error && !list.data ? (
        <ErrorState error={list.error} onRetry={list.reload} />
      ) : (
        <Table<Bounce>
          rowKey="id"
          size="small"
          loading={list.isLoading}
          dataSource={list.data ?? []}
          scroll={{ x: 'max-content' }}
          locale={{ emptyText: <EmptyState title="No bounces or complaints." /> }}
          pagination={{
            current: page + 1,
            pageSize: PAGE,
            total: list.meta?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          columns={[
            {
              title: 'When',
              key: 'when',
              render: (_: unknown, b) => (
                <span className="tabular">{formatDateTime(b.occurredAt)}</span>
              ),
            },
            { title: 'Address', dataIndex: 'email', key: 'email' },
            {
              title: 'Kind',
              key: 'kind',
              render: (_: unknown, b) => (
                <Tooltip title={KIND_HELP[b.kind]}>
                  <Tag color={KIND_COLORS[b.kind]} style={{ marginInlineEnd: 0 }}>
                    {KIND_LABELS[b.kind]}
                  </Tag>
                </Tooltip>
              ),
            },
            {
              title: 'From domain',
              key: 'domain',
              render: (_: unknown, b) => b.fromDomain ?? '–',
            },
            {
              title: 'What the server said',
              key: 'why',
              render: (_: unknown, b) => (
                <Typography.Text
                  ellipsis={{ tooltip: b.diagnostic ?? undefined }}
                  style={{ maxWidth: 360 }}
                >
                  {[b.statusCode, b.diagnostic].filter(Boolean).join(' · ') || '–'}
                </Typography.Text>
              ),
            },
            {
              title: 'Suppressed',
              key: 'suppressed',
              render: (_: unknown, b) =>
                b.suppressed ? <Tag color="red">Suppressed</Tag> : <Tag>Kept</Tag>,
            },
            {
              title: 'Found',
              key: 'source',
              render: (_: unknown, b) =>
                b.source === 'SMTP'
                  ? 'While sending'
                  : b.source === 'MAILBOX'
                    ? 'Mailbox'
                    : 'Webhook',
            },
          ]}
        />
      )}
    </Card>
  );
}

export function BouncesPage() {
  const { hasPermission } = useAuth();
  return (
    <>
      <PageHeader
        title="Bounces and complaints"
        subtitle="Addresses that bounce for good, or whose owners mark your email as spam, are suppressed automatically, so your domains keep a good name with Gmail and Outlook."
      />
      {hasPermission(PROVIDER_PERMS.view) && <Mailboxes />}
      <Rates />
      <Latest />
    </>
  );
}
