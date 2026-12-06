import { useState } from 'react';
import { App, Button, Flex, Form, Input, Modal, Popconfirm, Select, Space, Table, Tabs, Tag, Typography } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { useAuth } from '@/auth/AuthContext';
import { roleLabel } from '@/app/platformNavigation';
import { LoadError } from '@/features/team/LoadError';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime, staffApi, statusColor, type StaffMember } from './api';
import { SignInTable } from './TenantDetailPage';

/** Module 1.4: MailPilot staff with access to this console. */
export function PlatformUsersPage() {
  const { user } = useAuth();
  const { message } = App.useApp();
  const [attempt, setAttempt] = useState(0);
  const [page, setPage] = useState(0);
  const people = useApiQuery(`staff:${page}:${attempt}`, (s) => staffApi.list({ page, size: 25 }, s));
  const roles = useApiQuery('platform-roles', (s) => staffApi.roles(s));
  const [inviting, setInviting] = useState(false);
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<{ email: string; name: string; role: string }>();
  const roleOptions = (roles.data ?? []).map((r) => ({ value: r.code, label: r.name, title: r.description ?? undefined }));

  const act = async (action: () => Promise<unknown>, done: string) => {
    try {
      await action();
      message.success(done);
      setAttempt((n) => n + 1);
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'That did not work. Try again.');
    }
  };

  const invite = async () => {
    const values = await form.validateFields();
    setBusy(true);
    try {
      await staffApi.invite(values);
      message.success(`Invitation sent to ${values.email}`);
      setInviting(false);
      form.resetFields();
      setAttempt((n) => n + 1);
    } catch (e) {
      const rest = applyFieldErrors(form, e);
      if (rest) message.error(rest);
    } finally {
      setBusy(false);
    }
  };

  const list = people.error ? (
    <LoadError what="Platform users" error={people.error} retry={people.reload} />
  ) : (
    <Table<StaffMember>
      rowKey="id"
      loading={people.isLoading}
      dataSource={people.data ?? []}
      pagination={{ current: page + 1, pageSize: 25, total: people.meta?.totalElements ?? 0, onChange: (p) => setPage(p - 1) }}
      columns={[
        {
          title: 'Person',
          dataIndex: 'name',
          render: (name: string, p) => (
            <Space orientation="vertical" size={0}>
              <Typography.Text strong>
                {name}
                {p.id === user?.id ? ' (you)' : ''}
              </Typography.Text>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {p.email}
              </Typography.Text>
            </Space>
          ),
        },
        {
          title: 'Role',
          dataIndex: 'roles',
          render: (r: string[], p) =>
            p.id === user?.id ? (
              r.map(roleLabel).join(', ')
            ) : (
              <Select
                aria-label={`Role of ${p.name}`}
                size="small"
                style={{ minWidth: 200 }}
                value={r[0]}
                options={roleOptions}
                onChange={(role: string) => void act(() => staffApi.changeRole(p.id, role), 'Role changed')}
              />
            ),
        },
        { title: 'Status', dataIndex: 'status', render: (s: string) => <Tag color={statusColor[s]}>{s}</Tag> },
        { title: 'Last sign-in', dataIndex: 'lastLoginAt', render: formatDateTime },
        {
          title: '',
          key: 'actions',
          render: (_, p) =>
            p.id === user?.id ? null : (
              <Space>
                {p.status === 'INVITED' && (
                  <Button size="small" onClick={() => void act(() => staffApi.resend(p.id), 'Invitation sent again')}>
                    Resend
                  </Button>
                )}
                {p.status === 'DISABLED' ? (
                  <Button size="small" onClick={() => void act(() => staffApi.activate(p.id), 'Access restored')}>
                    Activate
                  </Button>
                ) : (
                  <Popconfirm
                    title={`Deactivate ${p.name}?`}
                    description="They can no longer sign in to the console."
                    onConfirm={() => void act(() => staffApi.deactivate(p.id), 'Deactivated')}
                  >
                    <Button size="small" danger>
                      Deactivate
                    </Button>
                  </Popconfirm>
                )}
              </Space>
            ),
        },
      ]}
    />
  );

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Flex justify="space-between" align="center">
        <Typography.Title level={3} style={{ margin: 0 }}>
          Platform users
        </Typography.Title>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setInviting(true)}>
          Invite
        </Button>
      </Flex>
      <Tabs
        items={[
          { key: 'people', label: 'People', children: list },
          { key: 'signins', label: 'Sign-in history', children: <StaffSignIns /> },
        ]}
      />
      <Modal
        open={inviting}
        title="Invite a platform user"
        okText="Send invitation"
        okButtonProps={{ loading: busy }}
        onOk={() => void invite()}
        onCancel={() => setInviting(false)}
        destroyOnHidden
      >
        <Typography.Paragraph type="secondary">
          They get an email to set a password, then sign in to this console. Platform users do not belong to a company.
        </Typography.Paragraph>
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item name="email" label="Work email" rules={[{ required: true, type: 'email', message: 'Enter a valid email.' }]}>
            <Input autoComplete="off" />
          </Form.Item>
          <Form.Item name="name" label="Name" rules={[{ required: true, whitespace: true, max: 120 }]}>
            <Input />
          </Form.Item>
          <Form.Item name="role" label="Role" rules={[{ required: true, message: 'Choose a role.' }]}>
            <Select options={roleOptions} loading={roles.isLoading} />
          </Form.Item>
        </Form>
      </Modal>
    </Space>
  );
}

function StaffSignIns() {
  const { data, error, isLoading, reload } = useApiQuery('staff-signins', (s) => staffApi.signIns(s));
  if (error) return <LoadError what="Sign-ins" error={error} retry={reload} />;
  return <SignInTable rows={data ?? []} loading={isLoading} />;
}
