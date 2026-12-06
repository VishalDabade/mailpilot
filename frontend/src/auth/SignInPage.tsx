import { useState, type ReactNode } from 'react';
import { Alert, Button, Card, Divider, Flex, Typography, theme } from 'antd';
import { config } from '@/shared/config';
import { BrandMark } from '@/shared/ui/BrandMark';
import { useAuth } from './AuthContext';
import { areaOf } from './oidc';

/**
 * Entry page for signed-out people. Same layout as identity-service's sign-in page
 * (templates/login.html), where the button leads, so both read as one screen.
 */
export function SignInPage({
  error,
  signedOut = false,
  action,
}: {
  error?: string;
  signedOut?: boolean;
  /** Shown under the error, e.g. a link to the right app. */
  action?: ReactNode;
}) {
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
  const platform = areaOf() === 'platform';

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
            {platform ? 'MailPilot platform console' : 'Sign in to MailPilot'}
          </Typography.Title>
          <Typography.Paragraph type="secondary" style={{ marginBottom: 24 }}>
            {platform ? 'For MailPilot staff. Use your platform account.' : 'Use your work email and password.'}
          </Typography.Paragraph>
          {message && (
            <Alert
              type="error"
              showIcon
              title={message}
              description={startError ? undefined : action}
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
          {!platform && (
            <>
              <Divider style={{ margin: '24px 0 16px' }} />
              <Typography.Paragraph type="secondary" style={{ fontSize: 13, marginBottom: 0 }}>
                New to MailPilot?{' '}
                <Typography.Link href={`${config.identityUrl}/signup`}>Create a company account</Typography.Link> with a
                free trial, or ask your administrator for an invitation.
              </Typography.Paragraph>
            </>
          )}
        </Card>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          © MailPilot · Email marketing
        </Typography.Text>
      </Flex>
    </main>
  );
}
