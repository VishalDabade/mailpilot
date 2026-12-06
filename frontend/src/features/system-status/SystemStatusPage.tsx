import { Alert, Button, Card, Descriptions, Space, Spin, Typography } from 'antd';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { systemStatusApi } from './api';

/** Phase 0 check that the app reaches the gateway and a service. */
export function SystemStatusPage() {
  const { data, error, isLoading, reload } = useApiQuery('system-status', (s) => systemStatusApi.ping(s));

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3}>System status</Typography.Title>
      <Card>
        {isLoading && <Spin aria-label="Checking" />}
        {!isLoading && error && (
          <Alert
            type="error"
            showIcon
            title="The API is not reachable"
            description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
            action={<Button onClick={reload}>Try again</Button>}
          />
        )}
        {!isLoading && data && (
          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="Gateway → hello-service">{data.status === 'ok' ? 'Connected' : data.status}</Descriptions.Item>
          </Descriptions>
        )}
      </Card>
    </Space>
  );
}
