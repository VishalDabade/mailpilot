import { EditOutlined, KeyOutlined, LogoutOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Flex,
  Popconfirm,
  Row,
  Skeleton,
  Table,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import { useState } from 'react';
import { meApi, type SignInSession } from '@/features/access/api';
import { NotificationPreferencesCard } from '@/features/notifications/NotificationPreferencesCard';
import { PreferencesCard } from '@/features/settings/PreferencesCard';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { config } from '@/shared/config';
import { formatDateTime, humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { deviceName } from './device';
import { RenameDialog } from './RenameDialog';
import { SignInTable } from './SignInTable';

/** The change-password page of identity-service: passwords never pass through the web app. */
export const CHANGE_PASSWORD_URL = `${config.identityUrl}/account/password`;

/** The signed-in person's own account: profile, password, sessions and sign-in history. */
export function ProfilePage() {
  const toast = useToast();
  const me = useApiQuery('me', (signal) => meApi.me(signal));
  const sessions = useApiQuery('me:sessions', (signal) => meApi.sessions(signal));
  const [ending, setEnding] = useState<string | null>(null);
  const [renaming, setRenaming] = useState(false);

  const end = async (s: SignInSession) => {
    if (ending) return;
    setEnding(s.id);
    try {
      await meApi.endSession(s.id);
      toast.success('Session ended.');
      sessions.reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not end the session.');
    } finally {
      setEnding(null);
    }
  };

  return (
    <>
      <PageHeader
        title="My profile"
        subtitle="Your account, formats, notifications, password and where you are signed in."
        breadcrumb={[{ label: 'My profile' }]}
        extra={
          <Button type="primary" icon={<KeyOutlined />} href={CHANGE_PASSWORD_URL}>
            Change password
          </Button>
        }
      />

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={10}>
          <Card
            title="Account"
            extra={
              me.data && (
                <Button size="small" icon={<EditOutlined />} onClick={() => setRenaming(true)}>
                  Change name
                </Button>
              )
            }
          >
            {me.error && !me.data ? (
              <ErrorState error={me.error} onRetry={me.reload} />
            ) : !me.data ? (
              <Skeleton active paragraph={{ rows: 4 }} />
            ) : (
              <Descriptions column={1} size="small">
                <Descriptions.Item label="Name">{me.data.name}</Descriptions.Item>
                <Descriptions.Item label="Email">{me.data.email}</Descriptions.Item>
                <Descriptions.Item label="Roles">
                  <Flex gap={4} wrap>
                    {me.data.roles.map((r) => (
                      <Tag key={r} color="green" style={{ marginInlineEnd: 0 }}>
                        {humanize(r)}
                      </Tag>
                    ))}
                  </Flex>
                </Descriptions.Item>
                <Descriptions.Item label="Last sign-in">
                  {me.data.lastLoginAt ? formatDateTime(me.data.lastLoginAt) : 'Never'}
                </Descriptions.Item>
                <Descriptions.Item label="Password changed">
                  {me.data.passwordChangedAt ? formatDateTime(me.data.passwordChangedAt) : '—'}
                </Descriptions.Item>
              </Descriptions>
            )}
          </Card>
          <div style={{ marginTop: 16 }}>
            <PreferencesCard />
          </div>
          <div style={{ marginTop: 16 }}>
            <NotificationPreferencesCard />
          </div>
        </Col>
        <Col xs={24} lg={14}>
          <Card title="Where you are signed in">
            <Typography.Paragraph type="secondary">
              Ending a session signs that browser out; an app already open there stops working
              within 15 minutes. Changing your password ends every other session.
            </Typography.Paragraph>
            {sessions.error && !sessions.data ? (
              <ErrorState error={sessions.error} onRetry={sessions.reload} />
            ) : (
              <Table<SignInSession>
                rowKey="id"
                size="middle"
                pagination={false}
                loading={sessions.isLoading || sessions.isRefreshing}
                dataSource={sessions.data ?? []}
                scroll={{ x: 'max-content' }}
                locale={{
                  emptyText: sessions.isLoading ? (
                    <div style={{ height: 80 }} />
                  ) : (
                    <EmptyState title="No open sessions." />
                  ),
                }}
                columns={[
                  {
                    title: 'Device',
                    key: 'device',
                    render: (_: unknown, s) => (
                      <Flex vertical>
                        <Tooltip title={s.userAgent ?? undefined}>
                          <span>{deviceName(s.userAgent)}</span>
                        </Tooltip>
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          {s.ip ?? 'Unknown address'}
                        </Typography.Text>
                      </Flex>
                    ),
                  },
                  {
                    title: 'Signed in',
                    dataIndex: 'signedInAt',
                    key: 'signedInAt',
                    render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
                  },
                  {
                    title: 'Last active',
                    dataIndex: 'lastActiveAt',
                    key: 'lastActiveAt',
                    render: (iso: string) => <span className="tabular">{formatDateTime(iso)}</span>,
                  },
                  {
                    title: <span className="sr-only">Actions</span>,
                    key: 'actions',
                    align: 'right',
                    render: (_: unknown, s) => (
                      <Popconfirm
                        title="End this session?"
                        description="That browser is signed out."
                        okText="End session"
                        okButtonProps={{ danger: true }}
                        onConfirm={() => void end(s)}
                      >
                        <Button
                          size="small"
                          icon={<LogoutOutlined />}
                          loading={ending === s.id}
                          aria-label={`End session on ${deviceName(s.userAgent)}`}
                        >
                          End
                        </Button>
                      </Popconfirm>
                    ),
                  },
                ]}
              />
            )}
          </Card>
        </Col>
      </Row>

      <Card title="My sign-ins" style={{ marginTop: 16 }}>
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="Something you do not recognise? Change your password and tell your administrator. Kept for 180 days."
        />
        <SignInTable id="me" load={meApi.signIns} />
      </Card>

      {renaming && me.data && (
        <RenameDialog
          name={me.data.name}
          onClose={() => setRenaming(false)}
          onDone={() => {
            setRenaming(false);
            me.reload();
          }}
        />
      )}
    </>
  );
}
