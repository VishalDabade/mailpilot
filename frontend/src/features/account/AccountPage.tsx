import { Alert, Button, Card, Descriptions, Space, Spin, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { accountApi } from './api';
import { SecurityCard } from './SecurityCard';
import { SessionsCard } from './SessionsCard';
import { config } from '@/shared/config';

/** The signed-in user as identity-service sees it (GET /api/v1/identity/me through the gateway). */
export function AccountPage() {
  const { data, error, isLoading, reload } = useApiQuery('identity-me', (s) => accountApi.me(s));

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3}>Your account</Typography.Title>
      <Card>
        {isLoading && <Spin aria-label="Loading your account" />}
        {!isLoading && error && (
          <Alert
            type="error"
            showIcon
            title="Your account could not be loaded"
            description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
            action={<Button onClick={reload}>Try again</Button>}
          />
        )}
        {!isLoading && data && (
          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="Name">{data.name}</Descriptions.Item>
            <Descriptions.Item label="Email">{data.email}</Descriptions.Item>
            <Descriptions.Item label="Roles">
              {data.roles.map((r) => (
                <Tag key={r}>{r}</Tag>
              ))}
            </Descriptions.Item>
            <Descriptions.Item label="Permissions">{data.permissions.length + data.permissionScopes.length}</Descriptions.Item>
            <Descriptions.Item label="Workspaces">{data.workspaceIds.length}</Descriptions.Item>
            <Descriptions.Item label="Time zone">{data.timeZone}</Descriptions.Item>
            <Descriptions.Item label="Last sign-in">
              {data.lastLoginAt ? dayjs(data.lastLoginAt).format('D MMM YYYY, HH:mm') : 'First sign-in'}
            </Descriptions.Item>
          </Descriptions>
        )}
      </Card>
      {config.features.mfa && <SecurityCard />}
      <SessionsCard />
    </Space>
  );
}
