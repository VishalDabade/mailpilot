import {
  CheckCircleFilled,
  CloseCircleFilled,
  DeleteOutlined,
  GlobalOutlined,
  MinusCircleOutlined,
  PlusOutlined,
  ReloadOutlined,
  SyncOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Flex,
  Input,
  Modal,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  DOMAIN_PERMS,
  domainsApi,
  RECORD_LABELS,
  VERDICT_LABELS,
  type DnsRecord,
  type HealthVerdict,
  type SendingDomain,
} from './domainApi';

const VERDICT_COLOR: Record<HealthVerdict, string | undefined> = {
  GOOD: 'success',
  AT_RISK: 'warning',
  SPAM: 'error',
  NOT_CHECKED: undefined,
  NO_PROVIDER: 'warning',
};

/** Will the domain's emails reach the inbox (the summary as its tooltip)? */
function VerdictTag({ domain }: { domain: SendingDomain }) {
  const h = domain.health;
  return (
    <Tooltip title={h.summary}>
      <Tag color={VERDICT_COLOR[h.verdict]} style={{ marginInlineEnd: 0 }}>
        {VERDICT_LABELS[h.verdict]}
      </Tag>
    </Tooltip>
  );
}

/** One record's last check, as an icon and its name (never color alone). */
export function RecordCheck({ record }: { record: DnsRecord }) {
  const { token } = theme.useToken();
  const name = RECORD_LABELS[record.key].name;
  const icon =
    record.ok === null ? (
      <MinusCircleOutlined style={{ color: token.colorTextTertiary }} />
    ) : record.ok ? (
      <CheckCircleFilled style={{ color: token.colorSuccess }} />
    ) : (
      <CloseCircleFilled
        style={{ color: record.required ? token.colorError : token.colorWarning }}
      />
    );
  const state = record.ok === null ? 'not checked' : record.ok ? 'found' : 'missing or wrong';
  return (
    <Tooltip title={`${name}: ${state}`}>
      <Flex gap={4} align="center" aria-label={`${name}: ${state}`}>
        {icon}
        <span style={{ fontSize: 13 }}>{name}</span>
      </Flex>
    </Tooltip>
  );
}

/** Adds a domain, then opens it to show the records to add. */
function AddDomainDialog({ onClose }: { onClose: () => void }) {
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const add = async () => {
    if (!name.trim()) {
      setError('Enter your domain, for example yourcompany.com.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const r = await domainsApi.add(name);
      navigate(`/deliverability/domains/${r.data.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The domain could not be added.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Add a sending domain"
      okText="Add domain"
      okButtonProps={{ loading: busy }}
      onOk={() => void add()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={460}
    >
      <Typography.Paragraph type="secondary">
        The domain your emails come from, for example{' '}
        <Typography.Text code>acme.com</Typography.Text> or{' '}
        <Typography.Text code>news.acme.com</Typography.Text>. You need access to its DNS settings.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
      )}
      <label htmlFor="domain-name" style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}>
        Domain
      </label>
      <Input
        id="domain-name"
        autoFocus
        maxLength={253}
        placeholder="yourcompany.com"
        value={name}
        onChange={(e) => setName(e.target.value)}
        onPressEnter={() => void add()}
      />
    </Modal>
  );
}

/** Sending domains (D-01): each with the DNS records it needs and whether they were found. */
export function DomainsPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery('sending-domains', (s) =>
    domainsApi.list(s),
  );
  const [adding, setAdding] = useState(false);
  const [checking, setChecking] = useState<string | null>(null);
  const canAdd = hasPermission(DOMAIN_PERMS.create);
  const canDelete = hasPermission(DOMAIN_PERMS.delete);

  const check = async (d: SendingDomain) => {
    setChecking(d.id);
    try {
      const r = await domainsApi.check(d.id);
      if (r.data.status === 'VERIFIED') toast.success(`${d.name} is verified.`);
      else toast.error(`${d.name}: ${r.data.checkProblem ?? 'not verified yet.'}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The check could not run.');
    } finally {
      setChecking(null);
      reload();
    }
  };

  const remove = (d: SendingDomain) => {
    void modal.confirm({
      title: `Delete ${d.name}?`,
      content: 'Its DKIM key is deleted for good. You can remove its DNS records afterwards.',
      okText: 'Delete',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          await domainsApi.remove(d.id);
          toast.success(`${d.name} deleted.`);
        } catch (err) {
          toast.error(err instanceof ApiError ? err.message : 'The domain could not be deleted.');
        } finally {
          reload();
        }
      },
    });
  };

  return (
    <>
      {modalHolder}
      <PageHeader
        title="Domains"
        subtitle="The domains your emails come from. Verifying them with DNS records helps inboxes trust your emails; whether senders need it is set under Senders."
        extra={
          canAdd && (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setAdding(true)}>
              Add domain
            </Button>
          )
        }
      />
      <Card styles={{ body: { padding: 0 } }}>
        <Flex justify="flex-end" style={{ padding: '12px 16px' }}>
          <Tooltip title="Refresh">
            <Button
              aria-label="Refresh"
              icon={<ReloadOutlined />}
              onClick={reload}
              loading={isRefreshing}
            />
          </Tooltip>
        </Flex>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<SendingDomain>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading}
            pagination={false}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title="No sending domains yet.">
                  <Typography.Paragraph
                    type="secondary"
                    style={{ maxWidth: 440, margin: '0 auto 12px' }}
                  >
                    Add the domain of your email addresses, then add the DNS records MailPilot gives
                    you.
                  </Typography.Paragraph>
                  {canAdd && (
                    <Button type="primary" icon={<PlusOutlined />} onClick={() => setAdding(true)}>
                      Add domain
                    </Button>
                  )}
                </EmptyState>
              ),
            }}
            columns={[
              {
                title: 'Domain',
                key: 'name',
                render: (_: unknown, d) => (
                  <Flex gap={8} align="center">
                    <GlobalOutlined />
                    <Link to={`/deliverability/domains/${d.id}`} style={{ fontWeight: 600 }}>
                      {d.name}
                    </Link>
                  </Flex>
                ),
              },
              {
                title: 'Status',
                key: 'status',
                render: (_: unknown, d) => <StatusBadge status={d.status} />,
              },
              {
                title: 'Sends through',
                key: 'provider',
                render: (_: unknown, d) =>
                  d.health.providerName ? (
                    <Flex vertical>
                      <span>{d.health.providerName}</span>
                      {!d.health.providerChosen && (
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          Default
                        </Typography.Text>
                      )}
                    </Flex>
                  ) : (
                    <Typography.Text type="secondary">No provider</Typography.Text>
                  ),
              },
              {
                title: 'Inbox',
                key: 'inbox',
                render: (_: unknown, d) => <VerdictTag domain={d} />,
              },
              {
                title: 'Records',
                key: 'records',
                render: (_: unknown, d) => (
                  <Flex gap={12} wrap>
                    {d.records.map((r) => (
                      <RecordCheck key={r.key} record={r} />
                    ))}
                  </Flex>
                ),
              },
              {
                title: 'Senders',
                key: 'senders',
                align: 'right',
                render: (_: unknown, d) => <span className="tabular">{d.senders}</span>,
              },
              {
                title: 'Last checked',
                key: 'checked',
                render: (_: unknown, d) =>
                  d.lastCheckedAt ? (
                    <span className="tabular">{formatDateTime(d.lastCheckedAt)}</span>
                  ) : (
                    <Typography.Text type="secondary">Never</Typography.Text>
                  ),
              },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_: unknown, d) => (
                  <Flex gap={4} justify="flex-end">
                    <Button
                      size="small"
                      icon={<SyncOutlined />}
                      loading={checking === d.id}
                      onClick={() => void check(d)}
                    >
                      Check now
                    </Button>
                    {canDelete && (
                      <Tooltip
                        title={d.senders > 0 ? 'Delete its senders first' : `Delete ${d.name}`}
                      >
                        <Button
                          size="small"
                          danger
                          icon={<DeleteOutlined />}
                          aria-label={`Delete ${d.name}`}
                          disabled={d.senders > 0}
                          onClick={() => remove(d)}
                        />
                      </Tooltip>
                    )}
                  </Flex>
                ),
              },
            ]}
          />
        )}
      </Card>
      {adding && <AddDomainDialog onClose={() => setAdding(false)} />}
    </>
  );
}
