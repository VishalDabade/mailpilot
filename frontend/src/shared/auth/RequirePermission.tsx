import { Button, Result } from 'antd';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from './useAuth';

/** Shows a page only to users with one of the permissions; others see a clear 403 page. */
export function RequirePermission({ anyOf, children }: { anyOf: string[]; children: ReactNode }) {
  const { hasPermission } = useAuth();
  const navigate = useNavigate();
  if (hasPermission(...anyOf)) return <>{children}</>;
  return (
    <Result
      status="403"
      title="No access"
      subTitle="You do not have permission to open this page. Ask an administrator if you need it."
      extra={
        <Button type="primary" onClick={() => navigate('/')}>
          Go to Home
        </Button>
      }
    />
  );
}
