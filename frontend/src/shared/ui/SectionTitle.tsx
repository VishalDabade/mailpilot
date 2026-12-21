import { Flex, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { brandTone } from './tones';

/** A card title with a soft coloured icon and an optional one-line hint (tone: an Ant Design colour name). */
export function SectionTitle({
  icon,
  title,
  hint,
  tone: wanted = 'green',
}: {
  icon: ReactNode;
  title: string;
  hint?: string;
  tone?: string;
}) {
  const { token } = theme.useToken();
  const tone = brandTone(wanted);
  const t = token as unknown as Record<string, string>;
  return (
    <Flex align="center" gap={12} style={{ padding: '4px 0' }}>
      <span
        aria-hidden
        style={{
          display: 'grid',
          placeItems: 'center',
          flex: 'none',
          width: 34,
          height: 34,
          borderRadius: 9,
          background: t[`${tone}-1`],
          color: t[`${tone}-6`],
          border: `1px solid ${t[`${tone}-3`]}`,
          fontSize: 16,
        }}
      >
        {icon}
      </span>
      <div style={{ minWidth: 0, lineHeight: 1.3 }}>
        <div style={{ fontWeight: 600 }}>{title}</div>
        {hint && (
          <Typography.Text type="secondary" style={{ fontSize: 12, fontWeight: 400 }}>
            {hint}
          </Typography.Text>
        )}
      </div>
    </Flex>
  );
}
