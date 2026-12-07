import { useState } from 'react';
import { Alert, Button, Card, Flex, Typography, theme } from 'antd';
import { BrandMark } from '@/shared/ui/BrandMark';
import { useAuth } from './AuthContext';

/**
 * Entry page for signed-out people. Same layout as identity-service's sign-in page
 * (templates/login.html), where the button leads, so both read as one screen.
 */
export function SignInPage({ error, signedOut = false }: { error?: string; signedOut?: boolean }) {
  const { signIn } = useAuth();
  const { token } = theme.useToken();
  const [starting, setStarting] = useState(false);
  const [startError, setStartError] = useState<string>();

  const start = () => {
    setStarting(true);
    setStartError(undefined);
    // On success the browser leaves the page; only a failure comes back here.
    signIn().catch(() => {
      setStarting(false);
      setStartError('Could not start sign-in. Check your connection and try again.');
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
        style={{ minHeight: '100vh', padding: '32px 16px', background: token.colorBgLayout }}
      >
        <BrandMark />
        <Card variant="outlined" style={{ width: '100%', maxWidth: 400 }} styles={{ body: { padding: 32 } }}>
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
          {!message && signedOut && (
            <Alert type="info" showIcon title="You have signed out." style={{ marginBottom: 20 }} />
          )}
          <Button type="primary" size="large" block loading={starting} onClick={start}>
            {starting ? 'Redirecting…' : 'Sign in'}
          </Button>
        </Card>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          © MailPilot · Email marketing
        </Typography.Text>
      </Flex>
    </main>
  );
}
