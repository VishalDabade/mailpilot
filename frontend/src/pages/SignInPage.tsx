import { Alert, Button, Card, Divider, Flex, Typography, theme } from 'antd';
import { useState } from 'react';
import { useAuth } from '@/shared/auth/useAuth';
import { BrandMark } from '@/shared/ui/BrandMark';

/**
 * Entry page for signed-out users. Same layout as identity-service's sign-in page
 * (templates/login.html), where the button leads, so both read as one screen.
 */
export function SignInPage({ error }: { error?: string }) {
  const { login } = useAuth();
  const { token } = theme.useToken();
  const [starting, setStarting] = useState(false);
  const [startError, setStartError] = useState<string | null>(null);

  const signIn = () => {
    setStarting(true);
    setStartError(null);
    // On success the browser leaves the page; only a failure comes back here.
    login().catch(() => {
      setStarting(false);
      setStartError('Could not start sign-in. Please try again.');
    });
  };
  const message = startError ?? error;

  return (
    <main>
      <Flex
        vertical
        align="center"
        justify="center"
        gap={24}
        style={{
          minHeight: 'var(--mp-vh, 100vh)',
          padding: '32px 16px',
          background: token.colorBgLayout,
        }}
      >
        <BrandMark />
        <Card
          variant="outlined"
          style={{ width: '100%', maxWidth: 400 }}
          styles={{ body: { padding: 32 } }}
        >
          <Typography.Title level={4} style={{ marginTop: 0, marginBottom: 4 }}>
            Sign in to MailPilot
          </Typography.Title>
          <Typography.Paragraph type="secondary" style={{ marginBottom: 24 }}>
            Use your work email and password.
          </Typography.Paragraph>
          {message && (
            <Alert
              type="error"
              showIcon
              title={message}
              role="alert"
              style={{ marginBottom: 20 }}
            />
          )}
          <Button type="primary" size="large" block loading={starting} onClick={signIn}>
            {starting ? 'Redirecting…' : 'Sign in'}
          </Button>
          <Divider style={{ margin: '24px 0 16px' }} />
          <Typography.Paragraph type="secondary" style={{ fontSize: 13, marginBottom: 0 }}>
            New to MailPilot? Your administrator sends you an invitation to set your password.
          </Typography.Paragraph>
        </Card>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          © MailPilot · Email marketing
        </Typography.Text>
      </Flex>
    </main>
  );
}
