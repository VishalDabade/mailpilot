import { ReloadOutlined } from '@ant-design/icons';
import { Button, Empty, Result, Typography } from 'antd';
import type { ReactNode } from 'react';
import type { ApiError } from '@/shared/api/client';

const STATUS: Partial<Record<ApiError['kind'], '403' | '404' | '500' | 'warning' | 'error'>> = {
  forbidden: '403',
  notFound: '404',
  server: '500',
  network: 'warning',
  timeout: 'warning',
};

const TITLES: Partial<Record<ApiError['kind'], string>> = {
  forbidden: 'No access',
  notFound: 'Not found',
  server: 'Something went wrong',
  network: 'Cannot reach the server',
  timeout: 'The server is taking too long',
};

/** An API failure with a retry action; the reference lets support find the request in the logs. */
export function ErrorState({
  error,
  onRetry,
  compact = false,
}: {
  error: ApiError;
  onRetry?: () => void;
  compact?: boolean;
}) {
  const retryable = error.kind !== 'forbidden' && error.kind !== 'notFound';
  const action =
    onRetry && retryable ? (
      <Button icon={<ReloadOutlined />} onClick={onRetry}>
        Try again
      </Button>
    ) : undefined;
  const reference = error.traceId ? (
    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
      Reference: {error.traceId}
    </Typography.Text>
  ) : undefined;

  return (
    <div role="alert">
      <Result
        status={compact ? 'warning' : (STATUS[error.kind] ?? 'error')}
        title={compact ? error.message : (TITLES[error.kind] ?? 'Request failed')}
        subTitle={
          <>
            {!compact && <div>{error.message}</div>}
            {reference}
          </>
        }
        extra={action}
        style={compact ? { padding: '16px 0' } : undefined}
      />
    </div>
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={title} style={{ padding: '24px 0' }}>
      {children}
    </Empty>
  );
}
