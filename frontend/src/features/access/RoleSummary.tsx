import {
  CheckCircleFilled,
  ClockCircleOutlined,
  CopyOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { Card, Flex, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import type { Permission, Scope } from './api';

/** Beside the role form: what the role gives so far (live), and what happens once it is saved. */
export function RoleSummary({
  catalog,
  grants,
  isNew,
}: {
  catalog: Permission[];
  grants: Record<string, Scope>;
  isNew: boolean;
}) {
  const { token } = theme.useToken();
  const modules = new Map(catalog.map((p) => [p.code, p.module]));
  const codes = Object.keys(grants);
  const areas = new Set(codes.map((c) => modules.get(c) ?? c.split('.')[0]));
  const own = codes.filter((c) => grants[c] === 'OWN').length;
  const share = catalog.length ? Math.round((codes.length / catalog.length) * 100) : 0;

  const figure = (label: string, value: number) => (
    <div style={{ flex: 1 }}>
      <div className="tabular" style={{ fontSize: 22, fontWeight: 700, lineHeight: 1.2 }}>
        {value}
      </div>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {label}
      </Typography.Text>
    </div>
  );
  const tip = (icon: ReactNode, text: string) => (
    <Flex gap={10} align="flex-start">
      <span style={{ color: token.colorPrimary, marginTop: 2 }}>{icon}</span>
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        {text}
      </Typography.Text>
    </Flex>
  );

  return (
    <Card
      title="This role gives"
      style={{
        height: '100%',
        background: `linear-gradient(180deg, ${token.colorPrimaryBg} 0%, ${token.colorBgContainer} 45%)`,
      }}
    >
      <Flex gap={12} style={{ marginBottom: 12 }}>
        {figure('permissions', codes.length)}
        {figure('areas', areas.size)}
        {figure('own records only', own)}
      </Flex>
      <div
        aria-hidden
        style={{
          height: 8,
          borderRadius: 999,
          background: token.colorFillSecondary,
          overflow: 'hidden',
        }}
      >
        <div
          style={{
            width: `${share}%`,
            height: '100%',
            borderRadius: 999,
            background: 'linear-gradient(90deg, #15803d, #4ade80)',
            transition: 'width 0.2s',
          }}
        />
      </div>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {share}% of all permissions
      </Typography.Text>
      <Flex vertical gap={10} style={{ marginTop: 16 }}>
        {isNew &&
          tip(
            <CheckCircleFilled />,
            'Tick the permissions below; Own means only their own records.',
          )}
        {tip(<TeamOutlined />, 'People get the permissions of every role they hold.')}
        {tip(<ClockCircleOutlined />, 'Changes reach signed-in people within 15 minutes.')}
        {isNew &&
          tip(<CopyOutlined />, 'Close to a default role? Copy it from the Roles list instead.')}
      </Flex>
    </Card>
  );
}
