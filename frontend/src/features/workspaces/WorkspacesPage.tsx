import { useState } from 'react';
import { Alert, App, Button, Flex, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { workspacesApi, type Workspace, type WorkspaceInput } from './api';

const TIME_ZONES = ['Asia/Kolkata', 'UTC', 'Asia/Dubai', 'Asia/Singapore', 'Europe/London', 'America/New_York'];
const LOCALES = [
  { value: 'en', label: 'English' },
  { value: 'en-IN', label: 'English (India)' },
  { value: 'hi', label: 'Hindi' },
];

/** Module 2.2: workspaces of the company. Changes need workspace.manage; the plan limits how many. */
export function WorkspacesPage() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const { data, error, isLoading, reload } = useApiQuery('workspaces', (s) => workspacesApi.list(s));
  const [editing, setEditing] = useState<Workspace | 'new' | null>(null);
  const [form] = Form.useForm<WorkspaceInput>();
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');
  const canManage = hasPermission('workspace.manage');

  const open = (target: Workspace | 'new') => {
    setFormError('');
    form.resetFields();
    form.setFieldsValue(target === 'new' ? { timeZone: 'Asia/Kolkata', locale: 'en' } : target);
    setEditing(target);
  };

  const save = async () => {
    const values = await form.validateFields();
    setSaving(true);
    setFormError('');
    try {
      if (editing === 'new') await workspacesApi.create(values);
      else if (editing) await workspacesApi.update(editing.id, values);
      message.success(editing === 'new' ? 'Workspace created' : 'Workspace saved');
      setEditing(null);
      reload();
    } catch (e) {
      setFormError(applyFieldErrors(form, e));
    } finally {
      setSaving(false);
    }
  };

  const remove = async (w: Workspace) => {
    try {
      await workspacesApi.remove(w.id);
      message.success(`${w.name} deleted`);
      reload();
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'The workspace could not be deleted.');
    }
  };

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Flex justify="space-between" align="center">
        <Typography.Title level={3} style={{ margin: 0 }}>
          Workspaces
        </Typography.Title>
        {canManage && (
          <Button type="primary" onClick={() => open('new')}>
            New workspace
          </Button>
        )}
      </Flex>
      {error && (
        <Alert
          type="error"
          showIcon
          title="Workspaces could not be loaded"
          description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
          action={<Button onClick={reload}>Try again</Button>}
        />
      )}
      <Table<Workspace>
        rowKey="id"
        loading={isLoading}
        dataSource={data ?? []}
        pagination={false}
        columns={[
          {
            title: 'Name',
            dataIndex: 'name',
            render: (name: string, w) => (
              <span>
                {name}
                {w.defaultWorkspace && (
                  <Tag style={{ marginLeft: 8 }} color="blue">
                    Default
                  </Tag>
                )}
              </span>
            ),
          },
          { title: 'Time zone', dataIndex: 'timeZone' },
          { title: 'Language', dataIndex: 'locale' },
          {
            title: 'Actions',
            key: 'actions',
            hidden: !canManage,
            render: (_, w) => (
              <Space>
                <Button size="small" onClick={() => open(w)}>
                  Edit
                </Button>
                {!w.defaultWorkspace && (
                  <Popconfirm
                    title={`Delete ${w.name}?`}
                    description="People lose access to this workspace."
                    okText="Delete"
                    okButtonProps={{ danger: true }}
                    onConfirm={() => remove(w)}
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
        open={editing !== null}
        title={editing === 'new' ? 'New workspace' : 'Edit workspace'}
        okText={editing === 'new' ? 'Create' : 'Save'}
        confirmLoading={saving}
        onOk={save}
        onCancel={() => setEditing(null)}
        destroyOnHidden
      >
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item
            name="name"
            label="Name"
            rules={[{ required: true, whitespace: true, message: 'Enter a workspace name.' }, { max: 120 }]}
          >
            <Input autoFocus />
          </Form.Item>
          <Form.Item name="timeZone" label="Time zone" rules={[{ required: true, message: 'Choose a time zone.' }]}>
            <Select showSearch options={TIME_ZONES.map((z) => ({ value: z, label: z }))} />
          </Form.Item>
          <Form.Item name="locale" label="Language" rules={[{ required: true, message: 'Choose a language.' }]}>
            <Select options={LOCALES} />
          </Form.Item>
        </Form>
        {formError && <Alert type="error" showIcon title={formError} />}
      </Modal>
    </Space>
  );
}
