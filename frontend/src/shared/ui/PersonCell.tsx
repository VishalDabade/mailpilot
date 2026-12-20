import { Avatar, Flex, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

/** Soft avatar tones; a person keeps the same one (picked from their name). */
const TONES = [
  'green',
  'purple',
  'blue',
  'cyan',
  'magenta',
  'gold',
  'geekblue',
  'volcano',
] as const;

function initialsOf(name: string): string {
  const parts = name
    .replace(/@.*/, '')
    .split(/[\s._-]+/)
    .filter(Boolean);
  const letters =
    parts.length > 1
      ? [parts[0]?.[0], parts[parts.length - 1]?.[0]]
      : [parts[0]?.[0], parts[0]?.[1]];
  return letters.join('').toUpperCase() || '?';
}

function toneOf(name: string) {
  let h = 0;
  for (const ch of name) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return TONES[h % TONES.length] ?? 'blue';
}

/** Initials in a soft coloured circle. */
export function InitialsAvatar({ name, size = 36 }: { name: string; size?: number }) {
  const { token } = theme.useToken();
  const tone = toneOf(name);
  const t = token as unknown as Record<string, string>;
  return (
    <Avatar
      size={size}
      style={{
        flex: 'none',
        background: t[`${tone}-1`],
        color: t[`${tone}-7`],
        border: `1px solid ${t[`${tone}-3`]}`,
        fontSize: Math.round(size * 0.36),
        fontWeight: 600,
      }}
      aria-hidden
    >
      {initialsOf(name)}
    </Avatar>
  );
}

/** A person in a table: avatar, name (a link when `to` is given) and a second line, usually the email. */
export function PersonCell({
  name,
  detail,
  to,
}: {
  name: string;
  detail?: ReactNode;
  to?: string;
}) {
  return (
    <Flex align="center" gap={12} style={{ minWidth: 0 }}>
      <InitialsAvatar name={name} />
      <Flex vertical style={{ minWidth: 0 }}>
        {to ? (
          <Link to={to} style={{ fontWeight: 600 }}>
            {name}
          </Link>
        ) : (
          <Typography.Text strong>{name}</Typography.Text>
        )}
        {detail && (
          <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
            {detail}
          </Typography.Text>
        )}
      </Flex>
    </Flex>
  );
}

/** Who owns a record, as a small blue pill with a dot. */
export function OwnerPill({ name }: { name: string | null | undefined }) {
  const { token } = theme.useToken();
  if (!name) return <Typography.Text type="secondary">—</Typography.Text>;
  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: 6,
        padding: '2px 10px',
        borderRadius: 999,
        background: token.colorPrimaryBg,
        color: token.colorPrimaryText,
        fontSize: 13,
        fontWeight: 500,
        whiteSpace: 'nowrap',
      }}
    >
      <span
        aria-hidden
        style={{ width: 5, height: 5, borderRadius: '50%', background: token.colorPrimary }}
      />
      {name}
    </span>
  );
}
