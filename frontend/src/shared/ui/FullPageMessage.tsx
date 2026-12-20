import { Card, Flex, Spin, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { BrandMark } from './BrandMark';

interface Props {
  title: string;
  children?: ReactNode;
  /** Shows a spinner and marks the region busy for screen readers. */
  busy?: boolean;
}

/** Centered card for loading and fatal-error screens outside the app shell. */
export function FullPageMessage({ title, children, busy = false }: Props) {
  const { token } = theme.useToken();
  return (
    <Flex
      component="main"
      align="center"
      justify="center"
      style={{ minHeight: 'var(--mp-vh, 100vh)', padding: 16, background: token.colorBgLayout }}
    >
      <Card style={{ width: '100%', maxWidth: 420, textAlign: 'center' }} aria-busy={busy}>
        <BrandMark size="large" />
        {busy && (
          <div style={{ margin: '20px 0 4px' }}>
            <Spin size="large" aria-label={title} />
          </div>
        )}
        <Typography.Title level={4} style={{ marginTop: 16 }}>
          {title}
        </Typography.Title>
        {children}
      </Card>
    </Flex>
  );
}
