import { theme } from 'antd';
import type { ReactNode } from 'react';
import { brandTone } from './tones';

/** An icon on a soft coloured square, for the first column of a table (tone: an Ant Design colour name). */
export function IconTile({
  icon,
  tone: wanted = 'green',
  size = 36,
}: {
  icon: ReactNode;
  tone?: string;
  size?: number;
}) {
  const { token } = theme.useToken();
  const tone = brandTone(wanted);
  const t = token as unknown as Record<string, string>;
  return (
    <span
      aria-hidden
      style={{
        display: 'grid',
        placeItems: 'center',
        flex: 'none',
        width: size,
        height: size,
        borderRadius: 10,
        background: t[`${tone}-1`],
        color: t[`${tone}-6`],
        border: `1px solid ${t[`${tone}-3`]}`,
        fontSize: Math.round(size * 0.44),
      }}
    >
      {icon}
    </span>
  );
}
