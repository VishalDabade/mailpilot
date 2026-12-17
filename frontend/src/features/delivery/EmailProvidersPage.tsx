import {
  ApiOutlined,
  CheckCircleFilled,
  CloseCircleFilled,
  DeleteOutlined,
  EditOutlined,
  MinusCircleOutlined,
  MoreOutlined,
  PlusOutlined,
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
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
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

function limits(p: EmailProvider): string {
  const parts = [
    p.perSecond && `${p.perSecond.toLocaleString()} a second`,
    p.perHour && `${p.perHour.toLocaleString()} an hour`,
    p.perDay && `${p.perDay.toLocaleString()} a day`,
  ].filter(Boolean);
  return parts.length ? parts.join(' · ') : 'No limits';
}

/** The last connection test, in a word and an icon (never color alone). */
function TestStatus({ p }: { p: EmailProvider }) {
  const { token } = theme.useToken();
  if (p.lastTestOk === null || !p.lastTestAt) {
    return (
      <Flex gap={6} align="center">
        <MinusCircleOutlined style={{ color: token.colorTextTertiary }} />
        <Typography.Text type="secondary">Not tested</Typography.Text>
      </Flex>
    );
  }
  return (
    <Flex vertical gap={2} style={{ maxWidth: 320 }}>
      <Flex gap={6} align="center">
        {p.lastTestOk ? (
          <CheckCircleFilled style={{ color: token.colorSuccess }} />
        ) : (
          <CloseCircleFilled style={{ color: token.colorError }} />
        )}
        <Typography.Text strong>{p.lastTestOk ? 'Connected' : 'Failed'}</Typography.Text>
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
 * Email providers (D-02): the SMTP servers (or Amazon SES) emails go out through. Add, edit, test the
 * connection, send a test email, choose the default, turn on or off, delete.
 */
export function EmailProvidersPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery('email-providers', (s) =>
    providersApi.list(s),
  );
  const [editing, setEditing] = useState<EmailProvider | 'new' | null>(null);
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
    const r =
      editing === 'new' || editing === null
        ? await providersApi.create(input)
        : await providersApi.update(editing.id, editing.version, input);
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
      <PageHeader
        title="Email providers"
        subtitle="The SMTP servers or Amazon SES accounts your emails go out through. The default sends test emails, and later campaigns."
        extra={
          canCreate && (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing('new')}>
              Add provider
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
                    Add the SMTP server your emails go out through, or an Amazon SES account.
                  </Typography.Paragraph>
                  {canCreate && (
                    <Button
                      type="primary"
                      icon={<PlusOutlined />}
                      onClick={() => setEditing('new')}
                    >
                      Add provider
                    </Button>
                  )}
                </EmptyState>
              ),
            }}
            columns={[
              {
                title: 'Name',
                key: 'name',
                render: (_: unknown, p) => (
                  <Flex gap={6} align="center" wrap>
                    <Typography.Text strong>{p.name}</Typography.Text>
                    {p.isDefault && <Tag color="blue">Default</Tag>}
                    {!p.enabled && <Tag icon={<PoweroffOutlined />}>Off</Tag>}
                  </Flex>
                ),
              },
              {
                title: 'Kind',
                key: 'kind',
                render: (_: unknown, p) => <Tag>{KIND_LABELS[p.kind]}</Tag>,
              },
              {
                title: 'Server',
                key: 'server',
                render: (_: unknown, p) => (
                  <Flex vertical>
                    <span className="tabular">
                      {p.host}:{p.port}
                    </span>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {SECURITY_OPTIONS.find((o) => o.value === p.security)?.label}
                      {p.username ? ` · ${p.username}` : ' · no sign-in'}
                    </Typography.Text>
                  </Flex>
                ),
              },
              {
                title: 'Limits',
                key: 'limits',
                render: (_: unknown, p) => <span className="tabular">{limits(p)}</span>,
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
      {editing !== null && (
        <ProviderDialog
          provider={editing === 'new' ? null : editing}
          onSave={save}
          onClose={() => setEditing(null)}
        />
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
