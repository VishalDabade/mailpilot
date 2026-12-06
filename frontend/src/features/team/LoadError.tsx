import { Alert, Button } from 'antd';
import type { ApiError } from '@/shared/api/client';

export function LoadError({ what, error, retry }: { what: string; error: ApiError; retry: () => void }) {
  return (
    <Alert
      type="error"
      showIcon
      title={`${what} could not be loaded`}
      description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
      action={<Button onClick={retry}>Try again</Button>}
    />
  );
}
