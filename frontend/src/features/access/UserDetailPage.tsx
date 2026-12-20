import {
  CalendarOutlined,
  CheckCircleOutlined,
  ClockCircleOutlined,
  DeleteOutlined,
  KeyOutlined,
  SafetyCertificateOutlined,
  EditOutlined,
  LinkOutlined,
  LockOutlined,
  MailOutlined,
  StopOutlined,
  UnlockOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Empty,
  Flex,
  Modal,
  Popconfirm,
  Row,
  Skeleton,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { SignInTable } from '@/features/me/SignInTable';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDate, formatDateTime, moduleLabel } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { InitialsAvatar } from '@/shared/ui/PersonCell';
import { StatCard } from '@/shared/ui/StatCard';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { ACCESS_PERMS, accessApi, type Invited, type UserDetail } from './api';
import { InvitationLink } from './InvitationLink';
import { AssignRolesDialog, ExceptionsDialog } from './AccessDialogs';
import { DeactivateUserDialog, EditUserDialog } from './UserDialogs';

type Dialog = 'edit' | 'deactivate' | 'roles' | 'exceptions' | null;
const CRUMBS = [{ label: 'Team & roles' }, { label: 'Users', to: '/team/users' }];

export function UserDetailPage() {
  const { id = '' } = useParams();
  const { user: me, hasPermission } = useAuth();
  const toast = useToast();
  const { token } = theme.useToken();
  const navigate = useNavigate();
  const [dialog, setDialog] = useState<Dialog>(null);
  const [updated, setUpdated] = useState<UserDetail | null>(null);
  const [busy, setBusy] = useState(false);
  const [link, setLink] = useState<Invited | null>(null);

  const [round, setRound] = useState(0);
  const query = useApiQuery(`user:${id}:${round}`, (signal) => accessApi.getUser(id, signal));
  // The query keeps the previous user while the next loads: never show one under another's address.
  const user = updated?.id === id ? updated : query.data?.id === id ? query.data : undefined;
  const seesExceptions = hasPermission(ACCESS_PERMS.exceptionView);
  const access = useApiQuery(seesExceptions ? `user-access:${id}:${round}` : null, (signal) =>
    accessApi.accessOf(id, signal),
  );
  const catalog = useApiQuery(seesExceptions ? 'permissions' : null, (signal) =>
    accessApi.listPermissions(signal),
  );
  /** After a change of roles or exceptions: load the user and their access again. */
  const accessChanged = () => {
    setUpdated(null);
    setDialog(null);
    setRound((n) => n + 1);
  };

  if (query.error && !user) {
    return (
      <>
        <PageHeader title="User" breadcrumb={CRUMBS} />
        <Card>
          <ErrorState error={query.error} onRetry={query.reload} />
        </Card>
      </>
    );
  }
  if (!user) {
    return (
      <>
        <PageHeader title={<Skeleton.Input active size="small" />} breadcrumb={CRUMBS} />
        <Card>
          <Skeleton active paragraph={{ rows: 6 }} />
        </Card>
      </>
    );
  }

  const isMe = me?.id === user.id;
  const ownScope = new Set(user.permissionScopes.map((e) => e.slice(0, e.indexOf('@'))));
  // Effective permissions grouped by area (the first part of the code), areas by name.
  const byArea = new Map<string, string[]>();
  for (const p of user.permissions) {
    const area = p.split('.')[0] ?? p;
    byArea.set(area, [...(byArea.get(area) ?? []), p]);
  }
  const areas = [...byArea.entries()].sort(([a], [b]) =>
    moduleLabel(a).localeCompare(moduleLabel(b)),
  );

  const done = (u: UserDetail) => {
    setUpdated(u);
    setDialog(null);
  };

  const act = async <T,>(run: () => Promise<T>, after: (result: T) => void) => {
    if (busy) return;
    setBusy(true);
    try {
      after(await run());
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The action failed.');
    } finally {
      setBusy(false);
    }
  };

  const canInvite = hasPermission(ACCESS_PERMS.userInvite);
  const actions = (
    <>
      {user.status === 'INVITED' && canInvite && (
        <>
          <Popconfirm
            title="Send a new invitation?"
            description={`${user.email} gets a new link. Earlier links stop working.`}
            okText="Send"
            onConfirm={() =>
              void act(
                () => accessApi.resendInvitation(user.id),
                ({ data }) => {
                  setUpdated(data.user);
                  toast.success(`New invitation sent to ${data.user.email}.`);
                },
              )
            }
          >
            <Button icon={<MailOutlined />} disabled={busy}>
              Resend invitation
            </Button>
          </Popconfirm>
          <Popconfirm
            title="Copy a new invitation link?"
            description="Nothing is emailed. Earlier links, also the emailed one, stop working."
            okText="Make link"
            onConfirm={() =>
              void act(
                () => accessApi.invitationLink(user.id),
                ({ data }) => {
                  setUpdated(data.user);
                  setLink(data);
                },
              )
            }
          >
            <Button icon={<LinkOutlined />} disabled={busy}>
              Copy invitation link
            </Button>
          </Popconfirm>
          <Popconfirm
            title="Cancel this invitation?"
            description="The link stops working and the person is removed. You can invite the address again later."
            okText="Cancel invitation"
            okButtonProps={{ danger: true }}
            cancelText="Keep"
            onConfirm={() =>
              void act(
                () => accessApi.cancelInvitation(user.id),
                () => {
                  toast.success(`Invitation for ${user.email} cancelled.`);
                  navigate('/team/users');
                },
              )
            }
          >
            <Button danger icon={<DeleteOutlined />} disabled={busy}>
              Cancel invitation
            </Button>
          </Popconfirm>
        </>
      )}
      {user.locked && hasPermission(ACCESS_PERMS.userUpdate) && (
        <Popconfirm
          title="Unlock this account?"
          description="They can try to sign in again straight away."
          okText="Unlock"
          onConfirm={() =>
            void act(
              () => accessApi.unlock(user.id),
              ({ data }) => {
                setUpdated(data);
                toast.success(`${data.name} is unlocked.`);
              },
            )
          }
        >
          <Button icon={<UnlockOutlined />} disabled={busy}>
            Unlock
          </Button>
        </Popconfirm>
      )}
      {hasPermission(ACCESS_PERMS.userUpdate) && (
        <Button icon={<EditOutlined />} onClick={() => setDialog('edit')}>
          Edit
        </Button>
      )}
      {hasPermission(ACCESS_PERMS.userDeactivate) &&
        user.status !== 'INVITED' &&
        (user.status === 'DISABLED' ? (
          <Popconfirm
            title={`Reactivate ${user.name}?`}
            description="They can sign in again."
            okText="Reactivate"
            onConfirm={() =>
              void act(
                () => accessApi.reactivate(user.id),
                ({ data }) => {
                  setUpdated(data);
                  toast.success(`${data.name} is active again.`);
                },
              )
            }
          >
            <Button icon={<CheckCircleOutlined />} disabled={busy}>
              Reactivate
            </Button>
          </Popconfirm>
        ) : (
          <Tooltip
            title={isMe ? 'You cannot deactivate yourself; ask another administrator.' : undefined}
          >
            <Button
              danger
              icon={<StopOutlined />}
              onClick={() => setDialog('deactivate')}
              disabled={isMe}
            >
              Deactivate
            </Button>
          </Tooltip>
        ))}
    </>
  );

  return (
    <>
      <PageHeader
        title={
          <span style={{ display: 'inline-flex', alignItems: 'center', gap: 14 }}>
            <InitialsAvatar name={user.name} size={52} />
            {user.name}
          </span>
        }
        subtitle={
          <Typography.Text
            type="secondary"
            copyable={{ text: user.email, tooltips: ['Copy email', 'Copied'] }}
            style={{ marginInlineStart: 66 }}
          >
            {user.email}
          </Typography.Text>
        }
        breadcrumb={[...CRUMBS, { label: user.name }]}
        tags={
          <>
            <StatusBadge status={user.status} />
            {user.locked && (
              <Tag color="warning" icon={<LockOutlined />}>
                Locked
              </Tag>
            )}
            {isMe && <Tag color="blue">You</Tag>}
          </>
        }
        extra={actions}
      />

      {user.status === 'INVITED' && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="Waiting for this person to set a password from their invitation link."
        />
      )}
      {user.locked && user.lockedUntil && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title={`Locked after repeated wrong passwords until ${formatDateTime(user.lockedUntil)}.`}
        />
      )}

      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} xl={6}>
          <StatCard
            label="Last sign-in"
            value={user.lastLoginAt ? formatDate(user.lastLoginAt) : 'Never'}
            hint={user.lastLoginAt ? formatDateTime(user.lastLoginAt) : 'Has not signed in yet'}
            icon={<ClockCircleOutlined />}
            tone="blue"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Roles"
            value={user.roles.length}
            hint={user.roles.map((r) => r.name).join(', ') || 'No role yet'}
            icon={<SafetyCertificateOutlined />}
            tone="purple"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Permissions"
            value={user.permissions.length}
            hint={`In ${areas.length} ${areas.length === 1 ? 'area' : 'areas'}`}
            icon={<KeyOutlined />}
            tone="green"
          />
        </Col>
        <Col xs={12} xl={6}>
          <StatCard
            label="Member since"
            value={formatDate(user.createdAt)}
            hint={`Changed ${formatDate(user.updatedAt)}`}
            icon={<CalendarOutlined />}
            tone="gold"
          />
        </Col>
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={10}>
          <Card title="Account">
            <Descriptions
              column={1}
              size="small"
              styles={{
                label: { color: token.colorTextSecondary, width: 150 },
                content: { fontWeight: 500 },
              }}
            >
              <Descriptions.Item label="Email">{user.email}</Descriptions.Item>
              <Descriptions.Item label="Status">
                <StatusBadge status={user.status} />
              </Descriptions.Item>
              <Descriptions.Item label="Last sign-in">
                {user.lastLoginAt ? formatDateTime(user.lastLoginAt) : 'Never'}
              </Descriptions.Item>
              <Descriptions.Item label="Password changed">
                {user.passwordChangedAt ? formatDateTime(user.passwordChangedAt) : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="Added">{formatDateTime(user.createdAt)}</Descriptions.Item>
              <Descriptions.Item label="Last changed">
                {formatDateTime(user.updatedAt)}
              </Descriptions.Item>
            </Descriptions>
          </Card>
          <Card
            title="Roles"
            style={{ marginTop: 16 }}
            extra={
              hasPermission(ACCESS_PERMS.roleAssign) && (
                <Tooltip title={isMe ? 'You cannot change your own access.' : undefined}>
                  <Button size="small" onClick={() => setDialog('roles')} disabled={isMe}>
                    Change roles
                  </Button>
                </Tooltip>
              )
            }
          >
            <Flex gap={8} wrap>
              {user.roles.length === 0 && (
                <Typography.Text type="secondary">No role yet.</Typography.Text>
              )}
              {user.roles.map((r) => (
                <span
                  key={r.id}
                  style={{
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: 8,
                    padding: '6px 12px',
                    borderRadius: 10,
                    background: token.colorPrimaryBg,
                    border: `1px solid ${token.colorPrimaryBorder}`,
                    color: token.colorPrimaryText,
                    fontWeight: 500,
                  }}
                >
                  <SafetyCertificateOutlined />
                  {r.name}
                </span>
              ))}
            </Flex>
          </Card>
          {seesExceptions && (
            <Card
              title="Exceptions"
              style={{ marginTop: 16 }}
              extra={
                hasPermission(ACCESS_PERMS.exceptionAssign) && (
                  <Tooltip title={isMe ? 'You cannot change your own access.' : undefined}>
                    <Button
                      size="small"
                      onClick={() => setDialog('exceptions')}
                      disabled={isMe || !access.data || !catalog.data}
                    >
                      Edit exceptions
                    </Button>
                  </Tooltip>
                )
              }
            >
              {access.error && !access.data ? (
                <ErrorState error={access.error} onRetry={access.reload} />
              ) : !access.data ? (
                <Skeleton active paragraph={{ rows: 1 }} />
              ) : access.data.overrides.length === 0 ? (
                <Typography.Text type="secondary">None: only the roles count.</Typography.Text>
              ) : (
                <Flex vertical gap={8}>
                  {access.data.overrides.map((o) => {
                    const p = catalog.data?.find((c) => c.code === o.permission);
                    return (
                      <div key={o.permission}>
                        <Tag color={o.effect === 'GRANT' ? 'success' : 'error'}>
                          {o.effect === 'GRANT' ? 'Allowed' : 'Refused'}
                        </Tag>
                        {p?.name ?? o.permission}
                        {o.effect === 'GRANT' && o.scope === 'OWN' && (
                          <Typography.Text type="secondary"> · own records</Typography.Text>
                        )}
                        <br />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          {o.grantedByName ?? 'Someone'} · {formatDateTime(o.grantedAt)}
                        </Typography.Text>
                      </div>
                    );
                  })}
                </Flex>
              )}
            </Card>
          )}
        </Col>
        <Col xs={24} lg={14}>
          <Card
            title="Effective permissions"
            extra={
              <Typography.Text type="secondary">
                {user.permissions.length} from {user.roles.length}{' '}
                {user.roles.length === 1 ? 'role' : 'roles'}
                {access.data && access.data.overrides.length > 0 && ' and exceptions'}
              </Typography.Text>
            }
          >
            {user.permissions.length === 0 ? (
              <Empty description="No permissions yet" image={Empty.PRESENTED_IMAGE_SIMPLE} />
            ) : (
              <Flex vertical gap={14}>
                {areas.map(([area, codes]) => (
                  <div key={area}>
                    <Flex align="center" gap={8} style={{ marginBottom: 8 }}>
                      <Typography.Text strong>{moduleLabel(area)}</Typography.Text>
                      <span
                        className="tabular"
                        style={{
                          padding: '0 8px',
                          borderRadius: 999,
                          fontSize: 12,
                          background: token.colorFillSecondary,
                          color: token.colorTextSecondary,
                        }}
                      >
                        {codes.length}
                      </span>
                    </Flex>
                    <Flex gap={6} wrap>
                      {codes.map((p) => (
                        <Tag
                          key={p}
                          color={ownScope.has(p) ? 'gold' : 'geekblue'}
                          style={{
                            marginInlineEnd: 0,
                            fontFamily: token.fontFamilyCode,
                            fontSize: 12,
                          }}
                        >
                          {p}
                          {ownScope.has(p) && (
                            <span style={{ fontFamily: token.fontFamily }}> · own records</span>
                          )}
                        </Tag>
                      ))}
                    </Flex>
                  </div>
                ))}
              </Flex>
            )}
          </Card>
        </Col>
      </Row>

      {hasPermission(ACCESS_PERMS.signInView) && (
        <Card title="Sign-in history" style={{ marginTop: 16 }}>
          <SignInTable
            id={user.id}
            size={10}
            load={(page, size, signal) => accessApi.signInsOf(user.id, page, size, signal)}
          />
        </Card>
      )}

      {dialog === 'edit' && (
        <EditUserDialog user={user} onDone={done} onClose={() => setDialog(null)} />
      )}
      {dialog === 'deactivate' && (
        <DeactivateUserDialog user={user} onDone={done} onClose={() => setDialog(null)} />
      )}
      {dialog === 'roles' && (
        <AssignRolesDialog user={user} onDone={accessChanged} onClose={() => setDialog(null)} />
      )}
      {dialog === 'exceptions' && access.data && catalog.data && (
        <ExceptionsDialog
          user={user}
          access={access.data}
          catalog={catalog.data}
          onDone={accessChanged}
          onClose={() => setDialog(null)}
        />
      )}
      {link && (
        <Modal
          open
          title="Invitation link"
          okText="Done"
          cancelButtonProps={{ style: { display: 'none' } }}
          onOk={() => setLink(null)}
          onCancel={() => setLink(null)}
          destroyOnHidden
        >
          <Typography.Paragraph>
            Send this link to {link.user.name} ({link.user.email}) yourself. Nothing was emailed.
          </Typography.Paragraph>
          <InvitationLink link={link.invitationLink} expiresAt={link.linkExpiresAt} />
        </Modal>
      )}
    </>
  );
}
