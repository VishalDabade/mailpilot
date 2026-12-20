import {
  CrownOutlined,
  EditOutlined,
  KeyOutlined,
  LockOutlined,
  PlusOutlined,
  SafetyCertificateOutlined,
  TeamOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { Button, Card, Col, Flex, Row, Table, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { ACCESS_PERMS, accessApi, type Role } from './api';

/** A colour and icon per role, so the list reads at a glance; custom roles share one. */
const ROLE_LOOKS: Record<string, { tone: string; icon: ReactNode }> = {
  SUPER_ADMIN: { tone: 'gold', icon: <CrownOutlined /> },
  ADMIN: { tone: 'blue', icon: <SafetyCertificateOutlined /> },
  MANAGER: { tone: 'purple', icon: <TeamOutlined /> },
  CAMPAIGN_MANAGER: { tone: 'cyan', icon: <TeamOutlined /> },
  VIEWER: { tone: 'green', icon: <UserOutlined /> },
};
const CUSTOM_LOOK = { tone: 'magenta', icon: <KeyOutlined /> };

export function RoleIcon({
  role,
  size = 40,
}: {
  role: Pick<Role, 'code' | 'systemRole'>;
  size?: number;
}) {
  const { token } = theme.useToken();
  const t = token as unknown as Record<string, string>;
  const look = (role.systemRole && ROLE_LOOKS[role.code]) || CUSTOM_LOOK;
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
        background: t[`${look.tone}-1`],
        color: t[`${look.tone}-6`],
        border: `1px solid ${t[`${look.tone}-3`]}`,
        fontSize: Math.round(size * 0.45),
      }}
    >
      {look.icon}
    </span>
  );
}

/** Default or Custom, as a pill. */
export function RoleTypePill({ systemRole }: { systemRole: boolean }) {
  const { token } = theme.useToken();
  const [bg, fg, icon] = systemRole
    ? [token.colorPrimaryBg, token.colorPrimaryText, <LockOutlined key="i" />]
    : [token['purple-1'], token['purple-7'], <EditOutlined key="i" />];
  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: 6,
        padding: '2px 10px',
        borderRadius: 999,
        background: bg,
        color: fg,
        fontSize: 12,
        fontWeight: 500,
        whiteSpace: 'nowrap',
      }}
    >
      {icon}
      {systemRole ? 'Default' : 'Custom'}
    </span>
  );
}

function Stat({
  label,
  value,
  icon,
  tone,
}: {
  label: string;
  value: number;
  icon: ReactNode;
  tone: string;
}) {
  const { token } = theme.useToken();
  const t = token as unknown as Record<string, string>;
  return (
    <Card styles={{ body: { padding: 16 } }}>
      <Flex align="center" gap={14}>
        <span
          aria-hidden
          style={{
            display: 'grid',
            placeItems: 'center',
            width: 44,
            height: 44,
            borderRadius: 12,
            background: t[`${tone}-1`],
            color: t[`${tone}-6`],
            fontSize: 20,
          }}
        >
          {icon}
        </span>
        <div>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {label}
          </Typography.Text>
          <div className="tabular" style={{ fontSize: 24, fontWeight: 700, lineHeight: 1.2 }}>
            {value.toLocaleString()}
          </div>
        </div>
      </Flex>
    </Card>
  );
}

/** Every role: the five defaults first, then custom roles by name. */
export function RolesPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const navigate = useNavigate();
  const { data, error, isLoading, reload } = useApiQuery('roles', (signal) =>
    accessApi.listRoles(signal),
  );
  const roles = data ?? [];
  const most = Math.max(1, ...roles.map((r) => Object.keys(r.permissions).length));

  return (
    <>
      <PageHeader
        title="Roles"
        subtitle="What each role may do. Users get the permissions of all their roles."
        breadcrumb={[{ label: 'Team & roles' }, { label: 'Roles' }]}
        extra={
          hasPermission(ACCESS_PERMS.roleCreate) && (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('new')}>
              New role
            </Button>
          )
        }
      />
      {data && (
        <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
          <Col xs={12} lg={6}>
            <Stat
              label="All roles"
              value={roles.length}
              icon={<SafetyCertificateOutlined />}
              tone="blue"
            />
          </Col>
          <Col xs={12} lg={6}>
            <Stat
              label="Default roles"
              value={roles.filter((r) => r.systemRole).length}
              icon={<LockOutlined />}
              tone="geekblue"
            />
          </Col>
          <Col xs={12} lg={6}>
            <Stat
              label="Custom roles"
              value={roles.filter((r) => !r.systemRole).length}
              icon={<EditOutlined />}
              tone="purple"
            />
          </Col>
          <Col xs={12} lg={6}>
            <Stat
              label="Role assignments"
              value={roles.reduce((n, r) => n + r.userCount, 0)}
              icon={<TeamOutlined />}
              tone="green"
            />
          </Col>
        </Row>
      )}
      <Card styles={{ body: { padding: 0 } }}>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Role>
            rowKey="id"
            loading={isLoading}
            dataSource={roles}
            pagination={false}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 80 }} />
              ) : (
                <EmptyState title="No roles." />
              ),
            }}
            columns={[
              {
                title: 'Role',
                key: 'name',
                render: (_, r) => (
                  <Flex align="center" gap={12}>
                    <RoleIcon role={r} />
                    <div style={{ minWidth: 0 }}>
                      <Link to={r.id} style={{ fontWeight: 600 }}>
                        {r.name}
                      </Link>
                      {r.description && (
                        <Typography.Paragraph
                          type="secondary"
                          style={{ margin: 0, maxWidth: 520, fontSize: 13 }}
                          ellipsis={{ rows: 1, tooltip: r.description }}
                        >
                          {r.description}
                        </Typography.Paragraph>
                      )}
                    </div>
                  </Flex>
                ),
              },
              {
                title: 'Type',
                key: 'type',
                render: (_, r) => <RoleTypePill systemRole={r.systemRole} />,
              },
              {
                title: 'Permissions',
                key: 'permissions',
                align: 'right',
                render: (_, r) => {
                  const n = Object.keys(r.permissions).length;
                  return (
                    <Flex align="center" justify="flex-end" gap={10}>
                      <span
                        aria-hidden
                        style={{
                          width: 80,
                          height: 6,
                          borderRadius: 999,
                          background: token.colorFillSecondary,
                          overflow: 'hidden',
                        }}
                      >
                        <span
                          style={{
                            display: 'block',
                            width: `${Math.round((n / most) * 100)}%`,
                            height: '100%',
                            borderRadius: 999,
                            background: 'linear-gradient(90deg, #2f5bd3, #8b5cf6)',
                          }}
                        />
                      </span>
                      <span className="tabular" style={{ minWidth: 28, fontWeight: 600 }}>
                        {n}
                      </span>
                    </Flex>
                  );
                },
              },
              {
                title: 'Users',
                dataIndex: 'userCount',
                key: 'users',
                align: 'right',
                render: (n: number) => (
                  <span
                    className="tabular"
                    style={{
                      display: 'inline-flex',
                      alignItems: 'center',
                      gap: 6,
                      padding: '2px 10px',
                      borderRadius: 999,
                      background: n ? token.colorSuccessBg : token.colorFillTertiary,
                      color: n ? token.colorSuccessText : token.colorTextSecondary,
                      fontWeight: 500,
                    }}
                  >
                    <UserOutlined />
                    {n}
                  </span>
                ),
              },
            ]}
          />
        )}
      </Card>
    </>
  );
}
