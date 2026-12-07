import { useState } from 'react';
import { Button, Card, Descriptions, Flex, Typography, theme } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { BrandMark } from '@/shared/ui/BrandMark';

/** The page after sign-in: who is signed in, and a way out. The product is built on from here. */
export function HomePage() {
  const { user, signOut } = useAuth();
  const { token } = theme.useToken();
  const [leaving, setLeaving] = useState(false);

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
        <Card variant="outlined" style={{ width: '100%', maxWidth: 480 }} styles={{ body: { padding: 32 } }}>
          <Typography.Title level={4} style={{ marginTop: 0 }}>
            Welcome, {user?.name}
          </Typography.Title>
          <Descriptions column={1} size="small" style={{ marginBottom: 24 }}>
            <Descriptions.Item label="Email">{user?.email}</Descriptions.Item>
            <Descriptions.Item label="Account">
              {user?.userType === 'PLATFORM' ? 'MailPilot staff' : 'Company account'}
            </Descriptions.Item>
          </Descriptions>
          <Button
            block
            loading={leaving}
            onClick={() => {
              setLeaving(true);
              void signOut().catch(() => setLeaving(false));
            }}
          >
            Sign out
          </Button>
        </Card>
      </Flex>
    </main>
  );
}
