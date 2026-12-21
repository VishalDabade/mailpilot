import {
  CheckCircleOutlined,
  DeleteOutlined,
  EditOutlined,
  ExclamationCircleOutlined,
  GlobalOutlined,
  MinusCircleOutlined,
  MoreOutlined,
  PlusOutlined,
  ReloadOutlined,
  RollbackOutlined,
  StarFilled,
  StarOutlined,
  StopOutlined,
  SyncOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Dropdown,
  Flex,
  Form,
  Input,
  Modal,
  Space,
  Switch,
  Table,
  Tag,
  Tooltip,
  Typography,
  type MenuProps,
  theme,
} from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { InitialsAvatar } from '@/shared/ui/PersonCell';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  DOMAIN_PERMS,
  domainsApi,
  SENDER_PERMS,
  sendersApi,
  SETTINGS_PERM,
  sendingRulesApi,
  type Sender,
} from './domainApi';

interface Values {
  email: string;
  name: string;
  replyTo: string;
}

/**
 * Adds a sender, or changes its name and reply-to. While domain verification is optional, any address the
 * email provider accepts; required, an address on a verified domain.
 */
function SenderDialog({
  sender,
  verifiedDomains,
  required,
  onSaved,
  onClose,
}: {
  sender: Sender | null;
  verifiedDomains: string[];
  required: boolean;
  onSaved: (s: Sender) => void;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Values>();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const save = async (v: Values) => {
    setBusy(true);
    setError(null);
    const replyTo = v.replyTo?.trim() || null;
    try {
      const r = sender
        ? await sendersApi.update(sender.id, sender.version, v.name, replyTo)
        : await sendersApi.create(v.email, v.name, replyTo);
      onSaved(r.data);
    } catch (err) {
      if (err instanceof ApiError) {
        form.setFields(
          err.details
            .filter((d) => ['email', 'name', 'replyTo'].includes(d.field))
            .map((d) => ({ name: d.field as keyof Values, errors: [d.message] })),
        );
      }
      setError(err instanceof ApiError ? err.message : 'The sender could not be saved.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={sender ? `Edit ${sender.email}` : 'Add a sender'}
      okText={sender ? 'Save' : 'Add sender'}
      okButtonProps={{ loading: busy }}
      onOk={() => form.submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={480}
    >
      {!sender && required && verifiedDomains.length === 0 && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title="No verified domain yet."
          description={
            <>
              Senders need an address on a verified domain. Verify one under{' '}
              <Link to="/deliverability/domains">Domains</Link> first.
            </>
          }
        />
      )}
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark={false}
        onFinish={(v) => void save(v)}
        initialValues={{
          email: sender?.email ?? '',
          name: sender?.name ?? '',
          replyTo: sender?.replyTo ?? '',
        }}
      >
        <Form.Item
          name="email"
          label="From address"
          extra={
            sender
              ? 'The address cannot change; add another sender instead.'
              : required
                ? verifiedDomains.length > 0
                  ? `On a verified domain: ${verifiedDomains.join(', ')}`
                  : undefined
                : 'An address your email provider lets you send from (with Hostinger, Gmail or Zoho: your mailbox or one of its aliases). Verifying its domain is recommended.'
          }
          rules={[
            { required: true, message: 'Enter the address emails come from.' },
            { type: 'email', message: 'Not a valid address.' },
          ]}
        >
          <Input disabled={!!sender} maxLength={320} placeholder="news@yourcompany.com" />
        </Form.Item>
        <Form.Item
          name="name"
          label="From name"
          extra="What people see in their inbox, for example Acme News."
          rules={[{ required: true, whitespace: true, message: 'Enter the name people see.' }]}
        >
          <Input maxLength={100} />
        </Form.Item>
        <Form.Item
          name="replyTo"
          label="Reply-to address"
          extra="Optional: where replies go, if not to the From address."
          rules={[{ type: 'email', message: 'Not a valid address.' }]}
        >
          <Input maxLength={320} />
        </Form.Item>
      </Form>
    </Modal>
  );
}

/** Whether senders need a verified domain: optional (the default) or required. */
function RulesCard({ onChanged }: { onChanged: () => void }) {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const rules = useApiQuery('sending-rules', (s) => sendingRulesApi.get(s));
  const [busy, setBusy] = useState(false);
  const canChange = hasPermission(SETTINGS_PERM);
  const required = rules.data?.requireVerifiedDomain ?? false;

  const change = async (on: boolean) => {
    setBusy(true);
    try {
      await sendingRulesApi.change(on);
      toast.success(
        on ? 'Senders now need a verified domain.' : 'Domain verification is optional now.',
      );
      rules.reload();
      onChanged();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The sending rule could not be changed.');
    } finally {
      setBusy(false);
    }
  };
  const ask = async (on: boolean) => {
    if (!on) {
      void change(false);
      return;
    }
    // the latest count: senders may have been added since the page opened
    let affected = rules.data?.sendersAffected ?? 0;
    try {
      affected = (await sendingRulesApi.get()).data.sendersAffected;
    } catch {
      // keep the count shown
    }
    if (affected === 0) {
      void change(true);
      return;
    }
    const one = affected === 1;
    void modal.confirm({
      title: 'Require verified domains?',
      content: `${affected} ${one ? 'sender is' : 'senders are'} not on a verified domain and will stop sending until ${one ? 'its domain is' : 'their domains are'} verified.`,
      okText: 'Require',
      onOk: () => change(true),
    });
  };

  return (
    <Card size="small" style={{ marginBottom: 16 }}>
      {modalHolder}
      <Flex gap={16} align="flex-start" wrap>
        <Flex vertical style={{ flex: 1, minWidth: 260 }}>
          <Flex gap={8} align="center">
            <Typography.Text strong>Domain verification for senders</Typography.Text>
            {rules.data && (
              <Tag color={required ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
                {required ? 'Required' : 'Optional'}
              </Tag>
            )}
          </Flex>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {required
              ? 'Only senders on verified domains can be added and can send. Safest: nobody can send in the name of a domain that is not proven yours.'
              : 'Any address your email provider accepts can send. Verifying domains is still recommended: it helps emails reach inboxes.'}
          </Typography.Text>
        </Flex>
        {canChange && (
          <Flex gap={8} align="center">
            <Switch
              checked={required}
              loading={busy || rules.isLoading}
              aria-label="Require a verified domain"
              onChange={(on) => void ask(on)}
            />
            <Typography.Text>Require a verified domain</Typography.Text>
          </Flex>
        )}
      </Flex>
    </Card>
  );
}

/** Open and click tracking for the whole company (T-02); campaigns can switch it off for themselves. */
function TrackingRulesCard() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const rules = useApiQuery('sending-rules', (s) => sendingRulesApi.get(s));
  const [busy, setBusy] = useState<'opens' | 'clicks' | null>(null);
  const canChange = hasPermission(SETTINGS_PERM);
  const change = async (part: 'opens' | 'clicks', on: boolean) => {
    setBusy(part);
    try {
      await sendingRulesApi.changeTracking(
        part === 'opens' ? { trackOpens: on } : { trackClicks: on },
      );
      toast.success(
        `${part === 'opens' ? 'Open' : 'Click'} tracking is ${on ? 'on' : 'off'} for new campaigns.`,
      );
      rules.reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Tracking could not be changed.');
    } finally {
      setBusy(null);
    }
  };
  const row = (part: 'opens' | 'clicks', label: string, help: string) => (
    <Flex gap={8} align="flex-start">
      <Switch
        checked={
          part === 'opens' ? (rules.data?.trackOpens ?? true) : (rules.data?.trackClicks ?? true)
        }
        disabled={!canChange}
        loading={busy === part || rules.isLoading}
        aria-label={label}
        onChange={(on) => void change(part, on)}
      />
      <Flex vertical>
        <Typography.Text>{label}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {help}
        </Typography.Text>
      </Flex>
    </Flex>
  );
  return (
    <Card size="small" style={{ marginBottom: 16 }}>
      <Flex vertical gap={12}>
        <Flex vertical>
          <Typography.Text strong>Open and click tracking</Typography.Text>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            For campaigns sent from now on; each campaign can also switch it off. Opens and clicks
            are recorded only when the tracking address is reachable from the internet.
          </Typography.Text>
        </Flex>
        <Flex gap={32} wrap>
          {row('opens', 'Track opens', 'A tiny invisible image in each email.')}
          {row('clicks', 'Track clicks', 'Links go through MailPilot, then on to their page.')}
        </Flex>
      </Flex>
    </Card>
  );
}

/** Sending accounts, Senders tab (D-01): From names and addresses; one is the default. */
export function SendersTab() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery('senders', (s) =>
    sendersApi.list(s),
  );
  const canSeeDomains = hasPermission(DOMAIN_PERMS.view);
  const domains = useApiQuery(canSeeDomains ? 'sending-domains' : null, (s) => domainsApi.list(s));
  const [editing, setEditing] = useState<Sender | 'new' | null>(null);
  const canCreate = hasPermission(SENDER_PERMS.create);
  const canEdit = hasPermission(SENDER_PERMS.update);
  const canDelete = hasPermission(SENDER_PERMS.delete);
  const verified = (domains.data ?? []).filter((d) => d.status === 'VERIFIED').map((d) => d.name);
  const rules = useApiQuery('sending-rules', (s) => sendingRulesApi.get(s));
  const required = rules.data?.requireVerifiedDomain ?? false;

  const act = async (work: () => Promise<unknown>, done: string) => {
    try {
      await work();
      toast.success(done);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work. Try again.');
    } finally {
      reload();
    }
  };

  const menuFor = (s: Sender): MenuProps['items'] => [
    ...(canEdit
      ? [
          { key: 'edit', icon: <EditOutlined />, label: 'Edit', onClick: () => setEditing(s) },
          ...(!s.isDefault
            ? [
                {
                  key: 'default',
                  icon: <StarOutlined />,
                  label: 'Make default',
                  onClick: () =>
                    void act(() => sendersApi.makeDefault(s.id), `${s.email} is the default now.`),
                },
              ]
            : []),
        ]
      : []),
    ...(canDelete
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete',
            onClick: () =>
              void modal.confirm({
                title: `Delete ${s.email}?`,
                okText: 'Delete',
                okButtonProps: { danger: true },
                onOk: () => act(() => sendersApi.remove(s.id), `${s.email} deleted.`),
              }),
          },
        ]
      : []),
  ];

  return (
    <>
      {modalHolder}
      <RulesCard
        onChanged={() => {
          rules.reload();
          reload();
        }}
      />
      <TrackingRulesCard />
      <Card styles={{ body: { padding: 0 } }}>
        <Flex justify="space-between" align="center" gap={12} style={{ padding: '12px 16px' }}>
          <Typography.Text type="secondary">
            The From names and addresses your emails can come from. Add more addresses here that
            send through an account you already have.
          </Typography.Text>
          <Space>
            {canCreate && (
              <Button icon={<PlusOutlined />} onClick={() => setEditing('new')}>
                Add sender
              </Button>
            )}
            <Tooltip title="Refresh">
              <Button
                aria-label="Refresh"
                icon={<ReloadOutlined />}
                onClick={reload}
                loading={isRefreshing}
              />
            </Tooltip>
          </Space>
        </Flex>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Sender>
            rowKey="id"
            dataSource={data ?? []}
            loading={isLoading}
            pagination={false}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title="No senders yet.">
                  {canCreate && (
                    <Button
                      type="primary"
                      icon={<PlusOutlined />}
                      onClick={() => setEditing('new')}
                    >
                      Add sender
                    </Button>
                  )}
                </EmptyState>
              ),
            }}
            columns={[
              {
                title: 'Sender',
                key: 'sender',
                render: (_: unknown, s) => (
                  <Flex gap={12} align="center">
                    <InitialsAvatar name={s.name || s.email} />
                    <Flex vertical gap={2}>
                      <Flex gap={6} align="center" wrap>
                        <Typography.Text strong>{s.name}</Typography.Text>
                        {s.isDefault && (
                          <Tag variant="filled" color="green" icon={<StarFilled />}>
                            Default
                          </Tag>
                        )}
                        {s.warning && (
                          <Tooltip title={s.warning}>
                            <Tag
                              variant="filled"
                              color="warning"
                              icon={<ExclamationCircleOutlined />}
                              aria-label={`Delivery warning: ${s.warning}`}
                            >
                              Check delivery
                            </Tag>
                          </Tooltip>
                        )}
                        {!s.canSend && (
                          <Tooltip title="Domain verification is required and its domain is not verified.">
                            <Tag variant="filled" color="error" icon={<StopOutlined />}>
                              Can&apos;t send
                            </Tag>
                          </Tooltip>
                        )}
                      </Flex>
                      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                        {s.email}
                      </Typography.Text>
                    </Flex>
                  </Flex>
                ),
              },
              {
                title: 'Reply-to',
                key: 'replyTo',
                render: (_: unknown, s) =>
                  s.replyTo ? (
                    <Typography.Text>
                      <RollbackOutlined style={{ color: token.colorTextTertiary }} /> {s.replyTo}
                    </Typography.Text>
                  ) : (
                    <Typography.Text type="secondary">Same address</Typography.Text>
                  ),
              },
              {
                title: 'Domain',
                key: 'domain',
                render: (_: unknown, s) => (
                  <Flex gap={8} align="center" wrap>
                    <GlobalOutlined style={{ color: token.colorTextTertiary }} />
                    {canSeeDomains && s.domainId ? (
                      <Link to={`/deliverability/domains/${s.domainId}`}>{s.domainName}</Link>
                    ) : (
                      <span>{s.domainName}</span>
                    )}
                    {s.domainStatus === 'VERIFIED' ? (
                      <Tag
                        variant="filled"
                        color="success"
                        icon={<CheckCircleOutlined />}
                        style={{ marginInlineEnd: 0 }}
                      >
                        Verified
                      </Tag>
                    ) : (
                      <Tag
                        variant="filled"
                        color={s.domainStatus === 'NOT_ADDED' ? 'default' : 'processing'}
                        icon={
                          s.domainStatus === 'NOT_ADDED' ? (
                            <MinusCircleOutlined />
                          ) : (
                            <SyncOutlined />
                          )
                        }
                        style={{ marginInlineEnd: 0 }}
                      >
                        {s.domainStatus === 'NOT_ADDED' ? 'Not verified' : 'Verifying'}
                      </Tag>
                    )}
                  </Flex>
                ),
              },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_: unknown, s) =>
                  (canEdit || canDelete) && (
                    <Dropdown trigger={['click']} menu={{ items: menuFor(s) }}>
                      <Button
                        size="small"
                        icon={<MoreOutlined />}
                        aria-label={`More for ${s.email}`}
                      />
                    </Dropdown>
                  ),
              },
            ]}
          />
        )}
      </Card>
      {editing !== null && (
        <SenderDialog
          sender={editing === 'new' ? null : editing}
          verifiedDomains={verified}
          required={required}
          onClose={() => setEditing(null)}
          onSaved={(s) => {
            toast.success(`${s.email} saved.`);
            setEditing(null);
            reload();
          }}
        />
      )}
    </>
  );
}
