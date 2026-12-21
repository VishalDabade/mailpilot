import { Card, Flex, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { brandTone } from './tones';

/** A figure in a card, with a soft coloured icon (tone: an Ant Design colour name such as blue). */
export function StatCard({
  label,
  value,
  hint,
  icon,
  tone: wanted = 'green',
}: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  icon: ReactNode;
  tone?: string;
}) {
  const { token } = theme.useToken();
  const tone = brandTone(wanted);
  const t = token as unknown as Record<string, string>;
  return (
    <Card styles={{ body: { padding: '16px 18px' } }} style={{ height: '100%' }}>
      <Flex justify="space-between" align="flex-start" gap={12}>
        <div style={{ minWidth: 0 }}>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {label}
          </Typography.Text>
          <div className="tabular" style={{ fontSize: 22, fontWeight: 700, lineHeight: 1.3 }}>
            {value}
          </div>
          {hint && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {hint}
            </Typography.Text>
          )}
        </div>
        <span
          aria-hidden
          style={{
            display: 'grid',
            placeItems: 'center',
            flex: 'none',
            width: 42,
            height: 42,
            borderRadius: 10,
            background: t[`${tone}-1`],
            color: t[`${tone}-6`],
            border: `1px solid ${t[`${tone}-3`]}`,
            fontSize: 18,
          }}
        >
          {icon}
        </span>
      </Flex>
    </Card>
  );
}
