import {
  ApiOutlined,
  CheckCircleFilled,
  CloudOutlined,
  CloudServerOutlined,
  DashboardOutlined,
  LockOutlined,
  StarFilled,
  UnlockOutlined,
  CloseCircleFilled,
  DeleteOutlined,
  EditOutlined,
  InboxOutlined,
  MinusCircleOutlined,
  MoreOutlined,
  PoweroffOutlined,
  ReloadOutlined,
  SendOutlined,
  StarOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Dropdown,
  Flex,
  Modal,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { IconTile } from '@/shared/ui/IconTile';
import { formatDateTime } from '@/shared/ui/format';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { AddAccountButton } from './AddAccountButton';
import { BounceMailboxDialog } from './BounceMailboxDialog';
import { bounceApi } from './bounceApi';
import { ProviderDialog } from './ProviderDialog';
import {
  KIND_LABELS,
  PROVIDER_PERMS,
  providersApi,
  SAMPLE_EMAIL_HTML,
  SECURITY_OPTIONS,
  TEST_EMAIL_PERM,
  type EmailProvider,
  type ProviderInput,
} from './providerApi';
import { SendTestDialog } from './SendTestDialog';

function limits(p: EmailProvider): string[] {
  return [
    p.perSecond && `${p.perSecond.toLocaleString()} a second`,
    p.perHour && `${p.perHour.toLocaleString()} an hour`,
    p.perDay && `${p.perDay.toLocaleString()} a day`,
  ].filter((x): x is string => Boolean(x));
}

/** The last connection test, as a pill with a word and an icon (never color alone). */
function TestStatus({ p }: { p: EmailProvider }) {
  if (p.lastTestOk === null || !p.lastTestAt) {
    return (
      <Tag variant="filled" icon={<MinusCircleOutlined />} style={{ marginInlineEnd: 0 }}>
        Not tested
      </Tag>
    );
  }
  return (
    <Flex vertical gap={4} style={{ maxWidth: 320 }}>
      <Flex gap={8} align="center" wrap>
        <Tag
          variant="filled"
          color={p.lastTestOk ? 'success' : 'error'}
          icon={p.lastTestOk ? <CheckCircleFilled /> : <CloseCircleFilled />}
          style={{ marginInlineEnd: 0 }}
        >
          {p.lastTestOk ? 'Connected' : 'Failed'}
        </Tag>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {formatDateTime(p.lastTestAt)}
        </Typography.Text>
      </Flex>
      {!p.lastTestOk && p.lastTestMessage && (
        <Typography.Text type="danger" style={{ fontSize: 13 }}>
          {p.lastTestMessage}
        </Typography.Text>
      )}
    </Flex>
  );
}

/**
 * Sending accounts, Accounts tab (D-02): the SMTP servers (or Amazon SES) emails go out through. Added with
 * Add sending account (provider, sender and inbox together); here edit, test the connection, send a test
 * email, read its inbox for replies and bounces, choose the default, turn on or off, delete.
 */
export function ProvidersTab({ onAdded }: { onAdded?: () => void }) {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery('email-providers', (s) =>
    providersApi.list(s),
  );
  const [editing, setEditing] = useState<EmailProvider | null>(null);
  const [inboxFor, setInboxFor] = useState<EmailProvider | null>(null);
  const [testing, setTesting] = useState<string | null>(null);
  const [sendingFrom, setSendingFrom] = useState<EmailProvider | null>(null);
  const canCreate = hasPermission(PROVIDER_PERMS.create);
  const canEdit = hasPermission(PROVIDER_PERMS.update);
  const canDelete = hasPermission(PROVIDER_PERMS.delete);
  const canSendTest = hasPermission(TEST_EMAIL_PERM);
  const rows = data ?? [];

  const runTest = async (p: { id: string; name: string }) => {
    setTesting(p.id);
    try {
      const r = await providersApi.test(p.id);
      if (r.data.ok) toast.success(`${p.name}: connected and signed in.`);
      else toast.error(`${p.name}: ${r.data.message}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The test could not run.');
    } finally {
      setTesting(null);
      reload();
    }
  };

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

  const save = async (input: ProviderInput) => {
    if (!editing) return;
    const r = await providersApi.update(editing.id, editing.version, input);
    setEditing(null);
    toast.success(`${r.data.name} saved. Testing the connection…`);
    await runTest(r.data);
  };

  const remove = (p: EmailProvider) => {
    void modal.confirm({
      title: `Delete ${p.name}?`,
      content: 'Its settings and saved password are deleted for good.',
      okText: 'Delete',
      okButtonProps: { danger: true },
      onOk: () => act(() => providersApi.remove(p.id), `${p.name} deleted.`),
    });
  };

  const menuFor = (p: EmailProvider): MenuProps['items'] => [
    ...(canEdit
      ? [{ key: 'edit', icon: <EditOutlined />, label: 'Edit', onClick: () => setEditing(p) }]
      : []),
    ...(canSendTest && p.enabled
      ? [
          {
            key: 'send',
            icon: <SendOutlined />,
            label: 'Send a test email',
            onClick: () => setSendingFrom(p),
          },
        ]
      : []),
    ...(canCreate
      ? [
          {
            key: 'inbox',
            icon: <InboxOutlined />,
            label: 'Read its inbox for replies and bounces',
            onClick: () => setInboxFor(p),
          },
        ]
      : []),
    ...(canEdit && !p.isDefault && p.enabled
      ? [
          {
            key: 'default',
            icon: <StarOutlined />,
            label: 'Make default',
            onClick: () =>
              void act(() => providersApi.makeDefault(p.id), `${p.name} is the default now.`),
          },
        ]
      : []),
    ...(canEdit && !p.isDefault
      ? [
          {
            key: 'enable',
            icon: <PoweroffOutlined />,
            label: p.enabled ? 'Turn off' : 'Turn on',
            onClick: () =>
              void act(
                () => providersApi.enable(p.id, !p.enabled),
                p.enabled ? `${p.name} is off.` : `${p.name} is on.`,
              ),
          },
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
            onClick: () => remove(p),
          },
        ]
      : []),
  ];

  return (
    <>
      {modalHolder}
      <Card styles={{ body: { padding: 0 } }}>
        <Flex justify="space-between" align="center" gap={12} style={{ padding: '12px 16px' }}>
          <Typography.Text type="secondary">
            The SMTP servers or Amazon SES accounts your emails go out through. The default sends
            test emails, and campaigns whose domain has no provider of its own.
          </Typography.Text>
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
          <Table<EmailProvider>
            rowKey="id"
            dataSource={rows}
            loading={isLoading}
            pagination={false}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState title="No email providers yet.">
                  <Typography.Paragraph
                    type="secondary"
                    style={{ maxWidth: 420, margin: '0 auto 12px' }}
                  >
                    Add the address your emails come from: how it sends, and the inbox where replies
                    and bounces arrive, in one form.
                  </Typography.Paragraph>
                  <AddAccountButton
                    primary
                    onSaved={() => {
                      reload();
                      onAdded?.();
                    }}
                  />
                </EmptyState>
              ),
            }}
            columns={[
              {
                title: 'Name',
                key: 'name',
                render: (_: unknown, p) => (
                  <Flex gap={12} align="center">
                    <IconTile
                      icon={p.kind === 'AMAZON_SES' ? <CloudOutlined /> : <CloudServerOutlined />}
                      tone={!p.enabled ? 'gray' : p.kind === 'AMAZON_SES' ? 'orange' : 'blue'}
                    />
                    <Flex vertical gap={2}>
                      <Typography.Text strong>{p.name}</Typography.Text>
                      {(p.isDefault || !p.enabled) && (
                        <Flex gap={4}>
                          {p.isDefault && (
                            <Tag variant="filled" color="blue" icon={<StarFilled />}>
                              Default
                            </Tag>
                          )}
                          {!p.enabled && (
                            <Tag variant="filled" icon={<PoweroffOutlined />}>
                              Off
                            </Tag>
                          )}
                        </Flex>
                      )}
                    </Flex>
                  </Flex>
                ),
              },
              {
                title: 'Kind',
                key: 'kind',
                render: (_: unknown, p) => (
                  <Tag
                    variant="filled"
                    color={p.kind === 'AMAZON_SES' ? 'orange' : 'geekblue'}
                    style={{ marginInlineEnd: 0 }}
                  >
                    {KIND_LABELS[p.kind]}
                  </Tag>
                ),
              },
              {
                title: 'Server',
                key: 'server',
                render: (_: unknown, p) => (
                  <Flex vertical gap={2}>
                    <span
                      className="tabular"
                      style={{ fontFamily: token.fontFamilyCode, fontSize: 13 }}
                    >
                      {p.host}:{p.port}
                    </span>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {p.security === 'NONE' ? <UnlockOutlined /> : <LockOutlined />}{' '}
                      {SECURITY_OPTIONS.find((o) => o.value === p.security)?.label}
                      {p.username ? ` · ${p.username}` : ' · no sign-in'}
                    </Typography.Text>
                  </Flex>
                ),
              },
              {
                title: 'Limits',
                key: 'limits',
                render: (_: unknown, p) => {
                  const parts = limits(p);
                  return parts.length ? (
                    <Flex gap={4} wrap>
                      {parts.map((l) => (
                        <Tag
                          key={l}
                          variant="filled"
                          color="purple"
                          icon={<DashboardOutlined />}
                          className="tabular"
                          style={{ marginInlineEnd: 0 }}
                        >
                          {l}
                        </Tag>
                      ))}
                    </Flex>
                  ) : (
                    <Typography.Text type="secondary">No limits</Typography.Text>
                  );
                },
              },
              {
                title: 'Connection',
                key: 'test',
                render: (_: unknown, p) => <TestStatus p={p} />,
              },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_: unknown, p) => (
                  <Flex gap={4} justify="flex-end">
                    {canEdit && (
                      <Button
                        size="small"
                        icon={<ApiOutlined />}
                        loading={testing === p.id}
                        onClick={() => void runTest(p)}
                      >
                        Test
                      </Button>
                    )}
                    <Dropdown trigger={['click']} menu={{ items: menuFor(p) }}>
                      <Button
                        size="small"
                        icon={<MoreOutlined />}
                        aria-label={`More for ${p.name}`}
                      />
                    </Dropdown>
                  </Flex>
                ),
              },
            ]}
          />
        )}
      </Card>
      {inboxFor && (
        <BounceMailboxDialog
          mailbox={null}
          onSave={async (input) => {
            const added = await bounceApi.addMailbox(input);
            setInboxFor(null);
            onAdded?.();
            toast.success(`${added.data.name} added. Reading it now…`);
            try {
              const r = await bounceApi.read(added.data);
              if (r.data.ok) toast.success(`${added.data.name}: ${r.data.message}.`);
              else toast.error(`${added.data.name}: ${r.data.message}`);
            } catch (err) {
              toast.error(err instanceof ApiError ? err.message : 'The mailbox could not be read.');
            }
          }}
          onClose={() => setInboxFor(null)}
        />
      )}
      {editing !== null && (
        <ProviderDialog provider={editing} onSave={save} onClose={() => setEditing(null)} />
      )}
      {sendingFrom && (
        <SendTestDialog
          subject={`MailPilot test through ${sendingFrom.name}`}
          html={() => SAMPLE_EMAIL_HTML}
          providerId={sendingFrom.id}
          onClose={() => setSendingFrom(null)}
        />
      )}
    </>
  );
}
