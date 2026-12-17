import { PlusOutlined } from '@ant-design/icons';
import { Button, Card, Table, Tag, Typography } from 'antd';
import { Link, useNavigate } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { ACCESS_PERMS, accessApi, type Role } from './api';

/** Every role: the five defaults first, then custom roles by name. */
export function RolesPage() {
  const { hasPermission } = useAuth();
  const navigate = useNavigate();
  const { data, error, isLoading, reload } = useApiQuery('roles', (signal) =>
    accessApi.listRoles(signal),
  );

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
      <Card>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Role>
            rowKey="id"
            loading={isLoading}
            dataSource={data ?? []}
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
                  <div>
                    <Link to={r.id}>{r.name}</Link>
                    {r.description && (
                      <Typography.Paragraph
                        type="secondary"
                        style={{ margin: 0, maxWidth: 520 }}
                        ellipsis={{ rows: 1, tooltip: r.description }}
                      >
                        {r.description}
                      </Typography.Paragraph>
                    )}
                  </div>
                ),
              },
              {
                title: 'Type',
                key: 'type',
                render: (_, r) =>
                  r.systemRole ? <Tag>Default</Tag> : <Tag color="purple">Custom</Tag>,
              },
              {
                title: 'Permissions',
                key: 'permissions',
                align: 'right',
                render: (_, r) => (
                  <span className="tabular">{Object.keys(r.permissions).length}</span>
                ),
              },
              {
                title: 'Users',
                dataIndex: 'userCount',
                key: 'users',
                align: 'right',
                render: (n: number) => <span className="tabular">{n}</span>,
              },
            ]}
          />
        )}
      </Card>
    </>
  );
}
