import { useState } from 'react';
import { Alert, App, Button, Collapse, Flex, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { rolesApi, type Grant, type Role } from './api';
import { LoadError } from './LoadError';

type Scope = Grant['scope'] | 'NONE';

const SCOPES: { value: Scope; label: string }[] = [
  { value: 'NONE', label: 'Not allowed' },
  { value: 'ALL', label: 'All records' },
  { value: 'TEAM', label: "Their team's records" },
  { value: 'OWN', label: 'Own records' },
];

const scopeLabel = (s: Scope) => SCOPES.find((o) => o.value === s)?.label ?? s;

/** Built-in and custom roles with their permissions (module 4.2). */
export function RolesTab() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const roles = useApiQuery('roles', (s) => rolesApi.list(s));
  const groups = useApiQuery('permission-groups', (s) => rolesApi.permissions(s));
  const canManage = hasPermission('role.manage');

  const [open, setOpen] = useState<Role | 'new' | null>(null);
  const [grants, setGrants] = useState<Record<string, Scope>>({});
  const [form] = Form.useForm<{ name: string; description?: string }>();
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');

  const readOnly = open !== null && open !== 'new' && (open.system || !canManage);

  const show = (target: Role | 'new') => {
    setFormError('');
    form.resetFields();
    if (target === 'new') {
      setGrants({});
    } else {
      form.setFieldsValue({ name: target.name, description: target.description ?? undefined });
      setGrants(Object.fromEntries(target.grants.map((g) => [g.permission, g.scope])));
    }
    setOpen(target);
  };

  const save = async () => {
    const values = await form.validateFields();
    const chosen = Object.entries(grants)
      .filter(([, s]) => s !== 'NONE')
      .map(([permission, scope]) => ({ permission, scope }) as Grant);
    if (chosen.length === 0) {
      setFormError('Choose at least one permission.');
      return;
    }
    setSaving(true);
    setFormError('');
    try {
      const input = { name: values.name, description: values.description, grants: chosen };
      if (open === 'new') await rolesApi.create(input);
      else if (open) await rolesApi.update(open.id, input);
      message.success(open === 'new' ? 'Role created' : 'Role saved');
      setOpen(null);
      roles.reload();
    } catch (e) {
      setFormError(applyFieldErrors(form, e));
    } finally {
      setSaving(false);
    }
  };

  const remove = async (r: Role) => {
    try {
      await rolesApi.remove(r.id);
      message.success(`${r.name} deleted`);
      roles.reload();
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'The role could not be deleted.');
    }
  };

  const count = (group: string[]) => group.filter((p) => (grants[p] ?? 'NONE') !== 'NONE').length;

  return (
    <Space orientation="vertical" size="middle" style={{ width: '100%' }}>
      <Flex justify="space-between" align="center">
        <Typography.Text type="secondary">
          Built-in roles cover most needs. Custom roles combine exactly the permissions you choose.
        </Typography.Text>
        {canManage && (
          <Button type="primary" onClick={() => show('new')}>
            New role
          </Button>
        )}
      </Flex>
      {roles.error && <LoadError what="Roles" error={roles.error} retry={roles.reload} />}
      <Table<Role>
        rowKey="id"
        loading={roles.isLoading}
        dataSource={roles.data ?? []}
        pagination={false}
        columns={[
          {
            title: 'Role',
            dataIndex: 'name',
            render: (name: string, r) => (
              <Space orientation="vertical" size={0}>
                <span>
                  {name}
                  <Tag style={{ marginLeft: 8 }} bordered={false} color={r.system ? 'default' : 'purple'}>
                    {r.system ? 'Built-in' : 'Custom'}
                  </Tag>
                </span>
                {r.description && <Typography.Text type="secondary">{r.description}</Typography.Text>}
              </Space>
            ),
          },
          { title: 'Permissions', key: 'grants', render: (_, r) => r.grants.length },
          { title: 'People', dataIndex: 'users' },
          {
            title: 'Actions',
            key: 'actions',
            render: (_, r) => (
              <Space>
                <Button size="small" onClick={() => show(r)}>
                  {r.system || !canManage ? 'View' : 'Edit'}
                </Button>
                {canManage && !r.system && (
                  <Popconfirm
                    title={`Delete ${r.name}?`}
                    description={r.users > 0 ? 'People still have this role; remove it from them first.' : undefined}
                    okText="Delete"
                    okButtonProps={{ danger: true, disabled: r.users > 0 }}
                    onConfirm={() => remove(r)}
                  >
                    <Button size="small" danger>
                      Delete
                    </Button>
                  </Popconfirm>
                )}
              </Space>
            ),
          },
        ]}
      />

      <Modal
        open={open !== null}
        width={720}
        title={open === 'new' ? 'New role' : open ? open.name : ''}
        okText={open === 'new' ? 'Create' : 'Save'}
        confirmLoading={saving}
        onOk={save}
        onCancel={() => setOpen(null)}
        footer={readOnly ? (_, { CancelBtn }) => <CancelBtn /> : undefined}
        cancelText={readOnly ? 'Close' : 'Cancel'}
        destroyOnHidden
      >
        {!readOnly && (
          <Form form={form} layout="vertical" preserve={false}>
            <Form.Item name="name" label="Name" rules={[{ required: true, whitespace: true, message: 'Enter a role name.' }, { max: 100 }]}>
              <Input autoFocus />
            </Form.Item>
            <Form.Item name="description" label="Description" rules={[{ max: 500 }]}>
              <Input.TextArea autoSize={{ minRows: 1, maxRows: 3 }} />
            </Form.Item>
          </Form>
        )}
        {groups.error && <LoadError what="Permissions" error={groups.error} retry={groups.reload} />}
        <Collapse
          size="small"
          items={(groups.data ?? []).map((g) => ({
            key: g.label,
            label: (
              <span>
                {g.label}
                <Tag style={{ marginLeft: 8 }} bordered={false}>
                  {count(g.permissions)} / {g.permissions.length}
                </Tag>
              </span>
            ),
            children: (
              <Space orientation="vertical" style={{ width: '100%' }}>
                {g.permissions.map((p) => {
                  const value = grants[p] ?? 'NONE';
                  return (
                    <Flex key={p} justify="space-between" align="center">
                      <Typography.Text code>{p}</Typography.Text>
                      {readOnly ? (
                        <Typography.Text type={value === 'NONE' ? 'secondary' : undefined}>{scopeLabel(value)}</Typography.Text>
                      ) : (
                        <Select<Scope>
                          size="small"
                          aria-label={p}
                          style={{ width: 200 }}
                          value={value}
                          disabled={!hasPermission(p) && value === 'NONE'}
                          title={!hasPermission(p) ? 'You can only give permissions you have.' : undefined}
                          onChange={(s) => setGrants((all) => ({ ...all, [p]: s }))}
                          options={SCOPES}
                        />
                      )}
                    </Flex>
                  );
                })}
              </Space>
            ),
          }))}
        />
        {formError && <Alert type="error" showIcon title={formError} style={{ marginTop: 12 }} />}
      </Modal>
    </Space>
  );
}
