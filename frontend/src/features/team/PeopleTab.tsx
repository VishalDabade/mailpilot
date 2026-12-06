import { useState } from 'react';
import { Alert, App, Button, Flex, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { peopleApi, rolesApi, type AssignmentInput, type Person, type UserStatus } from './api';
import { LoadError } from './LoadError';
import { config } from '@/shared/config';

const STATUS: Record<UserStatus, { label: string; color: string }> = {
  ACTIVE: { label: 'Active', color: 'green' },
  INVITED: { label: 'Invited', color: 'blue' },
  DISABLED: { label: 'Deactivated', color: 'default' },
  LOCKED: { label: 'Locked', color: 'orange' },
  PENDING_VERIFICATION: { label: 'Unverified', color: 'gold' },
};

const PAGE_SIZE = 25;

interface InviteForm {
  email: string;
  name: string;
  roleIds: string[];
}

/** People of the company: invite, change roles, deactivate (module 4.1). */
export function PeopleTab() {
  const { user, hasPermission } = useAuth();
  const { message } = App.useApp();
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<string>();
  const [page, setPage] = useState(0);
  const people = useApiQuery(`people:${search}:${status ?? ''}:${page}`, (s) =>
    peopleApi.list({ search: search || undefined, status, page, size: PAGE_SIZE }, s),
  );
  const canSeeRoles = hasPermission('role.view');
  const roles = useApiQuery(`roles:${canSeeRoles}`, (s) =>
    canSeeRoles ? rolesApi.list(s) : Promise.resolve({ data: [] }),
  );
  const canManage = hasPermission('user.manage');
  const canAssign = hasPermission('role.manage');

  const [inviting, setInviting] = useState(false);
  const [editingRoles, setEditingRoles] = useState<Person | null>(null);
  const [inviteForm] = Form.useForm<InviteForm>();
  const [rolesForm] = Form.useForm<{ roleIds: string[] }>();
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');

  const roleOptions = (roles.data ?? []).map((r) => ({ value: r.id, label: r.name }));
  const toAssignments = (ids: string[]): AssignmentInput[] => ids.map((roleId) => ({ roleId }));

  const act = async (work: () => Promise<unknown>, done: string) => {
    try {
      await work();
      message.success(done);
      people.reload();
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'That did not work. Try again.');
    }
  };

  const invite = async () => {
    const values = await inviteForm.validateFields();
    setSaving(true);
    setFormError('');
    try {
      await peopleApi.invite({ email: values.email, name: values.name, roles: toAssignments(values.roleIds) });
      message.success(`Invitation sent to ${values.email}`);
      setInviting(false);
      people.reload();
    } catch (e) {
      setFormError(applyFieldErrors(inviteForm, e));
    } finally {
      setSaving(false);
    }
  };

  const saveRoles = async () => {
    if (!editingRoles) return;
    const values = await rolesForm.validateFields();
    setSaving(true);
    setFormError('');
    try {
      // Company-wide assignments are edited here; workspace-limited ones are kept as they are.
      const kept = editingRoles.roles
        .filter((a) => a.workspaceId)
        .map((a) => ({ roleId: a.roleId, workspaceId: a.workspaceId, expiresAt: a.expiresAt }));
      await peopleApi.setRoles(editingRoles.id, [...toAssignments(values.roleIds), ...kept]);
      message.success('Roles saved');
      setEditingRoles(null);
      people.reload();
    } catch (e) {
      setFormError(applyFieldErrors(rolesForm, e));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Space orientation="vertical" size="middle" style={{ width: '100%' }}>
      <Flex justify="space-between" gap="small" wrap>
        <Space wrap>
          <Input.Search
            allowClear
            placeholder="Search name or email"
            aria-label="Search people"
            onSearch={(v) => {
              setSearch(v.trim());
              setPage(0);
            }}
            style={{ width: 260 }}
          />
          <Select
            allowClear
            placeholder="Any status"
            aria-label="Filter by status"
            style={{ width: 160 }}
            value={status}
            onChange={(v) => {
              setStatus(v);
              setPage(0);
            }}
            options={(['ACTIVE', 'INVITED', 'DISABLED'] as UserStatus[]).map((s) => ({ value: s, label: STATUS[s].label }))}
          />
        </Space>
        {canManage && (
          <Button
            type="primary"
            onClick={() => {
              setFormError('');
              inviteForm.resetFields();
              setInviting(true);
            }}
          >
            Invite people
          </Button>
        )}
      </Flex>
      {people.error && <LoadError what="People" error={people.error} retry={people.reload} />}
      <Table<Person>
        rowKey="id"
        loading={people.isLoading}
        dataSource={people.data ?? []}
        pagination={{
          current: page + 1,
          pageSize: PAGE_SIZE,
          total: people.meta?.totalElements ?? 0,
          showSizeChanger: false,
          onChange: (p) => setPage(p - 1),
        }}
        columns={[
          {
            title: 'Name',
            dataIndex: 'name',
            render: (name: string, p) => (
              <Space orientation="vertical" size={0}>
                <span>
                  {name}
                  {p.id === user?.id && (
                    <Tag style={{ marginLeft: 8 }} bordered={false}>
                      You
                    </Tag>
                  )}
                </span>
                <Typography.Text type="secondary">{p.email}</Typography.Text>
              </Space>
            ),
          },
          {
            title: 'Roles',
            key: 'roles',
            render: (_, p) =>
              p.roles.map((a) => (
                <Tag key={a.id}>
                  {a.roleName}
                  {a.workspaceId ? ' (one workspace)' : ''}
                </Tag>
              )),
          },
          {
            title: 'Status',
            dataIndex: 'status',
            render: (s: UserStatus) => <Tag color={STATUS[s]?.color}>{STATUS[s]?.label ?? s}</Tag>,
          },
          {
            title: 'Two-step',
            dataIndex: 'mfaEnabled',
            hidden: !config.features.mfa,
            render: (on: boolean, p) => (p.status === 'INVITED' ? null : on ? <Tag color="green">On</Tag> : <Tag>Off</Tag>),
          },
          {
            title: 'Last sign-in',
            dataIndex: 'lastLoginAt',
            render: (v: string | null, p) =>
              v ? new Date(v).toLocaleString() : p.status === 'INVITED' ? 'Not joined yet' : 'Never',
          },
          {
            title: 'Actions',
            key: 'actions',
            hidden: !canManage && !canAssign,
            render: (_, p) => (
              <Space wrap>
                {canAssign && p.status !== 'INVITED' && (
                  <Button
                    size="small"
                    onClick={() => {
                      setFormError('');
                      rolesForm.setFieldsValue({ roleIds: p.roles.filter((a) => !a.workspaceId).map((a) => a.roleId) });
                      setEditingRoles(p);
                    }}
                  >
                    Roles
                  </Button>
                )}
                {canManage && p.status === 'INVITED' && (
                  <>
                    <Button size="small" onClick={() => act(() => peopleApi.resend(p.id), `Invitation sent again to ${p.email}`)}>
                      Resend
                    </Button>
                    <Popconfirm
                      title={`Cancel the invitation for ${p.email}?`}
                      okText="Cancel invitation"
                      cancelText="Keep"
                      okButtonProps={{ danger: true }}
                      onConfirm={() => act(() => peopleApi.revoke(p.id), 'Invitation cancelled')}
                    >
                      <Button size="small" danger>
                        Cancel invitation
                      </Button>
                    </Popconfirm>
                  </>
                )}
                {canManage && p.id !== user?.id && (p.status === 'ACTIVE' || p.status === 'LOCKED') && (
                  <Popconfirm
                    title={`Deactivate ${p.name}?`}
                    description="They can no longer sign in. Their work stays."
                    okText="Deactivate"
                    okButtonProps={{ danger: true }}
                    onConfirm={() => act(() => peopleApi.deactivate(p.id), `${p.name} deactivated`)}
                  >
                    <Button size="small" danger>
                      Deactivate
                    </Button>
                  </Popconfirm>
                )}
                {config.features.mfa && canManage && p.mfaEnabled && p.id !== user?.id && (
                  <Popconfirm
                    title={`Reset two-step sign-in for ${p.name}?`}
                    description="Their authenticator app and recovery codes stop working. We email them."
                    okText="Reset"
                    okButtonProps={{ danger: true }}
                    onConfirm={() => act(() => peopleApi.resetMfa(p.id), `Two-step sign-in reset for ${p.name}`)}
                  >
                    <Button size="small">Reset two-step</Button>
                  </Popconfirm>
                )}
                {canManage && p.status === 'DISABLED' && (
                  <Button size="small" onClick={() => act(() => peopleApi.activate(p.id), `${p.name} activated`)}>
                    Activate
                  </Button>
                )}
              </Space>
            ),
          },
        ]}
      />

      <Modal
        open={inviting}
        title="Invite people"
        okText="Send invitation"
        confirmLoading={saving}
        onOk={invite}
        onCancel={() => setInviting(false)}
        destroyOnHidden
      >
        <Typography.Paragraph type="secondary">
          They get an email with a link to choose a password. The link works for 7 days.
        </Typography.Paragraph>
        <Form form={inviteForm} layout="vertical" preserve={false}>
          <Form.Item
            name="email"
            label="Work email"
            rules={[
              { required: true, message: 'Enter an email address.' },
              { type: 'email', message: 'Enter a valid email address.' },
              { max: 254 },
            ]}
          >
            <Input autoFocus />
          </Form.Item>
          <Form.Item name="name" label="Name" rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 120 }]}>
            <Input />
          </Form.Item>
          <Form.Item name="roleIds" label="Roles" rules={[{ required: true, message: 'Choose at least one role.' }]}>
            <Select mode="multiple" options={roleOptions} loading={roles.isLoading} placeholder="Choose roles" />
          </Form.Item>
        </Form>
        {formError && <Alert type="error" showIcon title={formError} />}
      </Modal>

      <Modal
        open={editingRoles !== null}
        title={editingRoles ? `Roles of ${editingRoles.name}` : 'Roles'}
        okText="Save"
        confirmLoading={saving}
        onOk={saveRoles}
        onCancel={() => setEditingRoles(null)}
        destroyOnHidden
      >
        <Form form={rolesForm} layout="vertical" preserve={false}>
          <Form.Item
            name="roleIds"
            label="Company-wide roles"
            rules={[{ required: true, message: 'Choose at least one role.' }]}
          >
            <Select mode="multiple" options={roleOptions} />
          </Form.Item>
        </Form>
        <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>
          You can only give roles whose permissions you have yourself. Only an Owner can give or remove the Owner role.
        </Typography.Paragraph>
        {formError && <Alert type="error" showIcon title={formError} style={{ marginTop: 12 }} />}
      </Modal>
    </Space>
  );
}
