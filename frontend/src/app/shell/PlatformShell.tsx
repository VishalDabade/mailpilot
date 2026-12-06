import { Avatar, Button, Dropdown, Flex, Layout, Menu, Result, Tag, Typography } from 'antd';
import { LogoutOutlined, UserOutlined } from '@ant-design/icons';
import type { MenuProps } from 'antd';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '@/auth/AuthContext';
import { BrandMark } from '@/shared/ui/BrandMark';
import { consoleNavigation, roleLabel } from '../platformNavigation';

const { Sider, Header, Content } = Layout;

/** Layout of the platform console (module 1), separate from the company app. */
export function PlatformShell() {
  const navigate = useNavigate();
  const location = useLocation();
  const { user, signOut, hasPermission } = useAuth();
  const isStaff = (user?.permissions ?? []).some((p) => p.startsWith('platform.'));

  if (!isStaff) {
    return (
      <Result
        status="403"
        title="This console is for MailPilot staff"
        subTitle="Your account has no platform access."
        extra={<Button onClick={() => void signOut()}>Sign out</Button>}
      />
    );
  }

  const items: MenuProps['items'] = consoleNavigation
    .filter((i) => hasPermission(i.permission))
    .map((i) => ({ key: i.path, label: i.label }));
  const selected = consoleNavigation.find((i) => location.pathname.startsWith(i.path))?.path ?? '';

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider width={240} theme="light" style={{ borderRight: '1px solid #f0f0f0' }}>
        <Flex vertical gap={4} style={{ padding: 16 }}>
          <BrandMark size={28} />
          <Tag color="purple" bordered={false} style={{ width: 'fit-content' }}>
            Platform console
          </Tag>
        </Flex>
        <Menu mode="inline" selectedKeys={[selected]} items={items} onClick={({ key }) => navigate(key)} />
      </Sider>
      <Layout>
        <Header style={{ background: 'transparent', borderBottom: '1px solid #f0f0f0', paddingInline: 24 }}>
          <Flex justify="space-between" align="center" style={{ height: '100%' }}>
            <Typography.Text type="secondary">{user?.roles.map(roleLabel).join(', ')}</Typography.Text>
            <Dropdown
              trigger={['click']}
              menu={{
                items: [{ key: 'signout', icon: <LogoutOutlined />, label: 'Sign out' }],
                onClick: () => void signOut(),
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
