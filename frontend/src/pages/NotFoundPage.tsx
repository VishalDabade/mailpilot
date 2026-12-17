import { Button, Result } from 'antd';
import { useNavigate } from 'react-router-dom';

export function NotFoundPage() {
  const navigate = useNavigate();
  return (
    <Result
      status="404"
      title="Page not found"
      subTitle="The page you opened does not exist or has moved."
      extra={
        <Button type="primary" onClick={() => navigate('/')}>
          Go to Home
        </Button>
      }
    />
  );
}
