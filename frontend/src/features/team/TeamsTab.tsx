import { useState } from 'react';
import { Alert, App, Button, Flex, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { peopleApi, teamsApi, type Team } from './api';
import { LoadError } from './LoadError';

interface TeamForm {
  name: string;
  description?: string;
  memberIds: string[];
  leadIds: string[];
}

/** Teams of the company (module 4.4). TEAM-scoped permissions apply to a team's records. */
export function TeamsTab() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const teams = useApiQuery('teams', (s) => teamsApi.list(s));
  const canManage = hasPermission('team.manage');
  const canListPeople = hasPermission('user.view');
  const people = useApiQuery(`team-people:${canListPeople}`, (s) =>
    canListPeople ? peopleApi.list({ status: 'ACTIVE', page: 0, size: 100 }, s) : Promise.resolve({ data: [] }),
  );
  const [open, setOpen] = useState<Team | 'new' | null>(null);
  const [form] = Form.useForm<TeamForm>();
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');

  const personOptions = (people.data ?? []).map((p) => ({ value: p.id, label: `${p.name} (${p.email})` }));

  const show = (target: Team | 'new') => {
    setFormError('');
    form.resetFields();
    form.setFieldsValue(
      target === 'new'
        ? { memberIds: [], leadIds: [] }
        : {
            name: target.name,
            description: target.description ?? undefined,
            memberIds: target.members.map((m) => m.userId),
            leadIds: target.members.filter((m) => m.roleInTeam === 'LEAD').map((m) => m.userId),
          },
    );
    setOpen(target);
  };

  const save = async () => {
    const values = await form.validateFields();
    setSaving(true);
    setFormError('');
    try {
      const input = { name: values.name, description: values.description };
      const team = open === 'new' ? (await teamsApi.create(input)).data : open ? (await teamsApi.update(open.id, input)).data : null;
      if (team && canListPeople) {
        const members = Array.from(new Set([...(values.memberIds ?? []), ...(values.leadIds ?? [])]));
        await teamsApi.setMembers(
          team.id,
          members.map((userId) => ({ userId, roleInTeam: values.leadIds?.includes(userId) ? 'LEAD' : 'MEMBER' })),
        );
      }
      message.success(open === 'new' ? 'Team created' : 'Team saved');
      setOpen(null);
      teams.reload();
    } catch (e) {
      setFormError(applyFieldErrors(form, e));
    } finally {
      setSaving(false);
    }
  };

  const remove = async (t: Team) => {
    try {
      await teamsApi.remove(t.id);
      message.success(`${t.name} deleted`);
      teams.reload();
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'The team could not be deleted.');
    }
  };

  return (
    <Space orientation="vertical" size="middle" style={{ width: '100%' }}>
      <Flex justify="space-between" align="center">
        <Typography.Text type="secondary">Group people so roles with team scope cover their shared work.</Typography.Text>
        {canManage && (
          <Button type="primary" onClick={() => show('new')}>
            New team
          </Button>
        )}
      </Flex>
      {teams.error && <LoadError what="Teams" error={teams.error} retry={teams.reload} />}
      <Table<Team>
        rowKey="id"
        loading={teams.isLoading}
        dataSource={teams.data ?? []}
        pagination={false}
        locale={{ emptyText: 'No teams yet' }}
        columns={[
          {
            title: 'Team',
            dataIndex: 'name',
            render: (name: string, t) => (
              <Space orientation="vertical" size={0}>
                {name}
                {t.description && <Typography.Text type="secondary">{t.description}</Typography.Text>}
              </Space>
            ),
          },
          {
            title: 'Members',
            key: 'members',
            render: (_, t) =>
              t.members.length === 0 ? (
                <Typography.Text type="secondary">No members</Typography.Text>
              ) : (
                t.members.map((m) => (
                  <Tag key={m.userId} color={m.roleInTeam === 'LEAD' ? 'blue' : undefined}>
                    {m.name}
                    {m.roleInTeam === 'LEAD' ? ' · Lead' : ''}
                  </Tag>
                ))
              ),
          },
          {
            title: 'Actions',
            key: 'actions',
            hidden: !canManage,
            render: (_, t) => (
              <Space>
                <Button size="small" onClick={() => show(t)}>
                  Edit
                </Button>
                <Popconfirm
                  title={`Delete ${t.name}?`}
                  description="Members keep their accounts and roles."
                  okText="Delete"
                  okButtonProps={{ danger: true }}
                  onConfirm={() => remove(t)}
                >
                  <Button size="small" danger>
                    Delete
                  </Button>
                </Popconfirm>
              </Space>
            ),
          },
        ]}
      />
      <Modal
        open={open !== null}
        title={open === 'new' ? 'New team' : 'Edit team'}
        okText={open === 'new' ? 'Create' : 'Save'}
        confirmLoading={saving}
        onOk={save}
        onCancel={() => setOpen(null)}
        destroyOnHidden
      >
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item name="name" label="Name" rules={[{ required: true, whitespace: true, message: 'Enter a team name.' }, { max: 100 }]}>
            <Input autoFocus />
          </Form.Item>
          <Form.Item name="description" label="Description" rules={[{ max: 500 }]}>
            <Input.TextArea autoSize={{ minRows: 1, maxRows: 3 }} />
          </Form.Item>
          {canListPeople && (
            <>
              <Form.Item name="memberIds" label="Members">
                <Select mode="multiple" options={personOptions} loading={people.isLoading} optionFilterProp="label" />
              </Form.Item>
              <Form.Item name="leadIds" label="Leads">
                <Select mode="multiple" options={personOptions} optionFilterProp="label" />
              </Form.Item>
            </>
          )}
        </Form>
        {formError && <Alert type="error" showIcon title={formError} />}
      </Modal>
    </Space>
  );
}
