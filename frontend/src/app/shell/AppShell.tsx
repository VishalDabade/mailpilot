import {
  AimOutlined,
  ApartmentOutlined,
  ApiOutlined,
  AppstoreOutlined,
  AuditOutlined,
  BarChartOutlined,
  ClockCircleOutlined,
  CloudUploadOutlined,
  DashboardOutlined,
  DownOutlined,
  EditOutlined,
  ExperimentOutlined,
  FileTextOutlined,
  FilterOutlined,
  FormOutlined,
  GlobalOutlined,
  HistoryOutlined,
  IdcardOutlined,
  KeyOutlined,
  LinkOutlined,
  LockOutlined,
  LogoutOutlined,
  MailOutlined,
  MenuFoldOutlined,
  MenuOutlined,
  MenuUnfoldOutlined,
  PictureOutlined,
  PlusOutlined,
  RollbackOutlined,
  InboxOutlined,
  SafetyCertificateOutlined,
  SafetyOutlined,
  SendOutlined,
  SettingOutlined,
  TagsOutlined,
  StopOutlined,
  TeamOutlined,
  ToolOutlined,
  UnorderedListOutlined,
  UserOutlined,
  CloudServerOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Avatar,
  Badge,
  Button,
  Drawer,
  Dropdown,
  Flex,
  Grid,
  Layout,
  Menu,
  Space,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { NotificationBell } from '@/features/notifications/NotificationBell';
import { useUnreadReplies } from '@/features/replies/useUnreadReplies';
import { useAuth } from '@/shared/auth/useAuth';
import { ThemeSwitch } from './ThemeSwitch';
import { BrandMark } from '@/shared/ui/BrandMark';
import { humanize } from '@/shared/ui/format';
import { activeNavItem, visibleNavItems, type NavIcon, type NavItem } from './navigation';

const ICONS: Record<NavIcon, ReactNode> = {
  dashboard: <DashboardOutlined />,
  contacts: <TeamOutlined />,
  import: <CloudUploadOutlined />,
  lists: <UnorderedListOutlined />,
  groups: <AppstoreOutlined />,
  segments: <FilterOutlined />,
  recipients: <AimOutlined />,
  tags: <TagsOutlined />,
  campaigns: <SendOutlined />,
  create: <PlusOutlined />,
  scheduled: <ClockCircleOutlined />,
  drafts: <EditOutlined />,
  abtest: <ExperimentOutlined />,
  templates: <FileTextOutlined />,
  media: <PictureOutlined />,
  workflows: <ApartmentOutlined />,
  history: <HistoryOutlined />,
  forms: <FormOutlined />,
  pages: <GlobalOutlined />,
  reports: <BarChartOutlined />,
  domains: <SafetyCertificateOutlined />,
  senders: <MailOutlined />,
  providers: <CloudServerOutlined />,
  suppression: <StopOutlined />,
  bounces: <RollbackOutlined />,
  replies: <InboxOutlined />,
  apps: <ApiOutlined />,
  apiKeys: <KeyOutlined />,
  webhooks: <LinkOutlined />,
  users: <UserOutlined />,
  roles: <IdcardOutlined />,
  permissions: <LockOutlined />,
  security: <SafetyOutlined />,
  settings: <SettingOutlined />,
  audit: <AuditOutlined />,
  system: <ToolOutlined />,
};

const COLLAPSED_KEY = 'mailpilot.sider.collapsed';

function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  const letters =
    parts.length > 1 ? [parts[0]?.[0], parts[parts.length - 1]?.[0]] : [parts[0]?.[0]];
  return letters.join('').toUpperCase() || '?';
}

/** `badges`: a count to show beside an item, by its path. */
function menuItems(items: NavItem[], badges: Record<string, number>): MenuProps['items'] {
  const sections = new Map<string, NavItem[]>();
  for (const item of items)
    sections.set(item.section, [...(sections.get(item.section) ?? []), item]);
  return [...sections.entries()].map(([section, entries]) => ({
    type: 'group' as const,
    key: `section-${section}`,
    label: section,
    children: entries.map((e) => ({
      key: e.to,
      icon: ICONS[e.icon],
      label: badges[e.to] ? (
        <Flex align="center" justify="space-between" gap={8}>
          <span>{e.label}</span>
          <Badge
            count={badges[e.to]}
            overflowCount={99}
            size="small"
            aria-label={`${badges[e.to]} unread`}
          />
        </Flex>
      ) : (
        e.label
      ),
    })),
  }));
}

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(COLLAPSED_KEY) === '1';
  } catch {
    return false;
  }
}

/** Layout for every signed-in page: sidebar menu, top bar with the user menu, and the page. */
export function AppShell() {
  const { user, expired, login, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();
  const screens = Grid.useBreakpoint();
  const { token } = theme.useToken();
  const mobile = screens.md === false;
  const [collapsed, setCollapsed] = useState(readCollapsed);
  const [drawerOpen, setDrawerOpen] = useState(false);

  useEffect(() => setDrawerOpen(false), [location.pathname]);
  useEffect(() => {
    try {
      localStorage.setItem(COLLAPSED_KEY, collapsed ? '1' : '0');
    } catch {
      // a remembered sidebar is a convenience only
    }
  }, [collapsed]);

  const visible = useMemo(() => (user ? visibleNavItems(user) : []), [user]);
  const unreadReplies = useUnreadReplies(visible.some((i) => i.to === '/replies'));
  if (!user) return null; // RequireAuth renders the shell only for a signed-in user

  const selected = activeNavItem(location.pathname, visible)?.to;
  const menu = (
    <Menu
      mode="inline"
      theme="light"
      className="mp-nav"
      items={menuItems(visible, { '/replies': unreadReplies })}
      selectedKeys={selected ? [selected] : []}
      onClick={({ key }) => navigate(key)}
      style={{ borderInlineEnd: 0 }}
      aria-label="Main"
    />
  );

  const userMenu: MenuProps['items'] = [
    {
      key: 'who',
      disabled: true,
      label: (
        <div style={{ lineHeight: 1.35, padding: '2px 0' }}>
          <Typography.Text strong>{user.name}</Typography.Text>
          <br />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {user.email ?? 'Signed in'}
          </Typography.Text>
        </div>
      ),
    },
    { type: 'divider' },
    {
      key: 'profile',
      icon: <UserOutlined />,
      label: 'My profile',
      onClick: () => navigate('/profile'),
    },
    { key: 'logout', icon: <LogoutOutlined />, label: 'Sign out', danger: true, onClick: logout },
  ];

  return (
    <Layout style={{ minHeight: 'var(--mp-vh, 100vh)' }}>
      <a className="skip-link" href="#main">
        Skip to content
      </a>

      {mobile ? (
        <Drawer
          placement="left"
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
          size={264}
          title={<BrandMark />}
          styles={{
            body: { padding: '8px 0' },
          }}
        >
          <nav aria-label="Main">{menu}</nav>
        </Drawer>
      ) : (
        <Layout.Sider
          className="mp-sider"
          width={240}
          collapsedWidth={72}
          collapsed={collapsed}
          trigger={null}
          style={{
            position: 'sticky',
            top: 0,
            height: 'var(--mp-vh, 100vh)',
            overflow: 'auto',
            borderInlineEnd: `1px solid ${token.colorBorderSecondary}`,
          }}
        >
          <Flex
            align="center"
            justify={collapsed ? 'center' : 'flex-start'}
            style={{
              height: 72,
              padding: collapsed ? 0 : '0 20px',
              borderBottom: `1px solid ${token.colorBorderSecondary}`,
            }}
          >
            <BrandMark collapsed={collapsed} />
          </Flex>
          <nav aria-label="Main" style={{ paddingTop: 4 }}>
            {menu}
          </nav>
        </Layout.Sider>
      )}

      <Layout className="mp-main">
        <Layout.Header
          style={{
            position: 'sticky',
            top: 0,
            zIndex: 10,
            display: 'flex',
            alignItems: 'center',
            gap: 12,
            borderBottom: `1px solid ${token.colorBorderSecondary}`,
            lineHeight: 1.4,
          }}
        >
          <Button
            type="text"
            aria-label={mobile ? 'Open menu' : collapsed ? 'Expand menu' : 'Collapse menu'}
            aria-expanded={mobile ? drawerOpen : !collapsed}
            icon={
              mobile ? <MenuOutlined /> : collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />
            }
            onClick={() => (mobile ? setDrawerOpen(true) : setCollapsed((c) => !c))}
          />
          {mobile && <BrandMark />}
          <div style={{ flex: 1 }} />
          <ThemeSwitch />
          <NotificationBell />
          <Dropdown menu={{ items: userMenu }} trigger={['click']} placement="bottomRight">
            <Button type="text" style={{ height: 44, paddingInline: 8 }} aria-label="Account menu">
              <Space size={10}>
                <Avatar style={{ background: token.colorPrimary }} size={32}>
                  {initials(user.name)}
                </Avatar>
                {!mobile && (
                  <span style={{ textAlign: 'left', lineHeight: 1.2 }}>
                    <Typography.Text strong style={{ display: 'block' }}>
                      {user.name}
                    </Typography.Text>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {user.roles[0] ? humanize(user.roles[0]) : 'User'}
                    </Typography.Text>
                  </span>
                )}
                <DownOutlined style={{ fontSize: 10, color: token.colorTextTertiary }} />
              </Space>
            </Button>
          </Dropdown>
        </Layout.Header>

        {expired && (
          <Alert
            type="warning"
            showIcon
            banner
            role="alert"
            title="Your session has expired. Sign in again to continue; you stay on this page."
            action={
              <Button size="small" type="primary" onClick={() => void login()}>
                Sign in again
              </Button>
            }
          />
        )}

        <Layout.Content
          id="main"
          className="mp-content"
          tabIndex={-1}
          style={{
            padding: mobile ? 16 : 24,
            outline: 'none',
            width: '100%',
            maxWidth: 1440,
            margin: '0 auto',
          }}
        >
          <Outlet />
        </Layout.Content>
      </Layout>
    </Layout>
  );
}
