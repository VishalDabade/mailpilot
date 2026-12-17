import { ContactsOutlined, LockOutlined, TeamOutlined } from '@ant-design/icons';
import { Badge, Flex, Typography, theme } from 'antd';
import { formatDateTime } from '@/shared/ui/format';
import { timeAgo, type AppNotification } from './api';

/** One notification as a clickable row: unread ones are bold with a dot. */
export function NotificationRow({
  item,
  onOpen,
}: {
  item: AppNotification;
  onOpen: (item: AppNotification) => void;
}) {
  const { token } = theme.useToken();
  const unread = item.readAt === null;
  return (
    <button
      type="button"
      className="notification-row"
      onClick={() => onOpen(item)}
      aria-label={`${unread ? 'Unread: ' : ''}${item.title}`}
      style={{
        display: 'flex',
        gap: 12,
        width: '100%',
        textAlign: 'left',
        padding: '10px 12px',
        border: 0,
        borderRadius: token.borderRadius,
        background: unread ? token.colorPrimaryBg : 'transparent',
        cursor: 'pointer',
        font: 'inherit',
        color: 'inherit',
      }}
    >
      <span style={{ color: token.colorTextSecondary, paddingTop: 2 }} aria-hidden>
        {item.category === 'SECURITY' ? (
          <LockOutlined />
        ) : item.category === 'AUDIENCE' ? (
          <ContactsOutlined />
        ) : (
          <TeamOutlined />
        )}
      </span>
      <Flex vertical style={{ flex: 1, minWidth: 0 }}>
        <Typography.Text strong={unread}>{item.title}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {item.body}
        </Typography.Text>
        <Typography.Text
          type="secondary"
          style={{ fontSize: 12 }}
          title={formatDateTime(item.createdAt)}
        >
          {timeAgo(item.createdAt, formatDateTime)}
        </Typography.Text>
      </Flex>
      {unread && <Badge status="processing" aria-hidden />}
    </button>
  );
}
