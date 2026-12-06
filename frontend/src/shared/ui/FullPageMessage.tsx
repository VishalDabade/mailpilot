import { Flex, Spin, Typography, theme } from 'antd';

/** Centred status message for whole-page states such as "Signing you in…". */
export function FullPageMessage({ title, busy = false }: { title: string; busy?: boolean }) {
  const { token } = theme.useToken();
  return (
    <Flex vertical align="center" justify="center" gap={16} style={{ minHeight: '100vh', background: token.colorBgLayout }}>
      {busy && <Spin size="large" />}
      <Typography.Text type="secondary" role="status">
        {title}
      </Typography.Text>
    </Flex>
  );
}
