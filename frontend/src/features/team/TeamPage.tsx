import { Tabs, Typography, Space } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { PeopleTab } from './PeopleTab';
import { RolesTab } from './RolesTab';
import { TeamsTab } from './TeamsTab';

/** Module 4: people, roles and teams of the company. Each tab shows only with its view permission. */
export function TeamPage() {
  const { hasPermission } = useAuth();
  const items = [
    hasPermission('user.view') && { key: 'people', label: 'People', children: <PeopleTab /> },
    hasPermission('role.view') && { key: 'roles', label: 'Roles', children: <RolesTab /> },
    hasPermission('team.view') && { key: 'teams', label: 'Teams', children: <TeamsTab /> },
  ].filter((i): i is { key: string; label: string; children: React.JSX.Element } => Boolean(i));

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3} style={{ margin: 0 }}>
        Team & Permissions
      </Typography.Title>
      {items.length === 0 ? (
        <Typography.Text type="secondary">You don't have access to people, roles or teams.</Typography.Text>
      ) : (
        <Tabs items={items} destroyOnHidden />
      )}
    </Space>
  );
}
