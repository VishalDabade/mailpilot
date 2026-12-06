import { Flex, Typography, theme } from 'antd';

/** The MailPilot mark and name, as on identity-service's sign-in page. */
export function BrandMark({ size = 32 }: { size?: number }) {
  const { token } = theme.useToken();
  return (
    <Flex align="center" gap={10} aria-label="MailPilot">
      <span
        aria-hidden="true"
        style={{
          display: 'inline-grid',
          placeItems: 'center',
          width: size,
          height: size,
          borderRadius: token.borderRadius,
          background: token.colorPrimary,
          color: '#fff',
          fontWeight: 700,
          fontSize: size / 2,
        }}
      >
        M
      </span>
      <Typography.Text strong style={{ fontSize: 18 }}>
        MailPilot
      </Typography.Text>
    </Flex>
  );
}
