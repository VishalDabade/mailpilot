import { Avatar, Button, Dropdown, Flex, Layout, Menu, Tag } from 'antd';
import { BrandMark } from '@/shared/ui/BrandMark';
import { WorkspaceSwitcher } from './WorkspaceSwitcher';
import { LogoutOutlined, UserOutlined } from '@ant-design/icons';
import { useAuth } from '@/auth/AuthContext';
import type { MenuProps } from 'antd';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { BUILT_PHASE, isAvailable, tenantNavigation } from '../navigation';

const { Sider, Header, Content } = Layout;

function menuItems(): MenuProps['items'] {
  return tenantNavigation.map((section) => ({
    type: 'group' as const,
    key: section.key,
    label: section.label,
    children: section.items.map((i) => ({
      key: i.path,
      disabled: !isAvailable(i),
      label: (
        <span>
          {i.label}
          {!isAvailable(i) && (
            <Tag style={{ marginLeft: 8 }} bordered={false}>
              {i.phase > BUILT_PHASE ? `Phase ${i.phase}` : 'Soon'}
            </Tag>
          )}
        </span>
      ),
    })),
  }));
}

/** Tenant application layout with the sidebar from the scope's navigation sections. */
export function TenantShell() {
  const navigate = useNavigate();
  const location = useLocation();
  const { user, signOut } = useAuth();

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider width={260} theme="light" style={{ borderRight: '1px solid #f0f0f0', overflow: 'auto' }}>
        <div style={{ padding: 16 }}>
          <BrandMark size={28} />
        </div>
        <Menu
          mode="inline"
          selectedKeys={[location.pathname]}
          items={menuItems()}
          onClick={({ key }) => navigate(key)}
        />
      </Sider>
      <Layout>
        <Header style={{ background: 'transparent', borderBottom: '1px solid #f0f0f0', paddingInline: 24 }}>
          <Flex justify="space-between" align="center" style={{ height: '100%' }}>
            <WorkspaceSwitcher />
            <Dropdown
              trigger={['click']}
              menu={{
                items: [
                  { key: 'account', icon: <UserOutlined />, label: 'Your account' },
                  { type: 'divider' },
                  { key: 'signout', icon: <LogoutOutlined />, label: 'Sign out' },
                ],
                onClick: ({ key }) => (key === 'signout' ? void signOut() : navigate('/account')),
              }}
            >
              <Button type="text" aria-label="Account menu">
                <Avatar size="small" icon={<UserOutlined />} />
                <span style={{ marginLeft: 8 }}>{user?.name}</span>
              </Button>
            </Dropdown>
          </Flex>
        </Header>
        <Content style={{ padding: 24 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
