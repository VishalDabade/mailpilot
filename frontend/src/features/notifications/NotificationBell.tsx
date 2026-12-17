import { BellOutlined } from '@ant-design/icons';
import { Badge, Button, Divider, Empty, Flex, Popover, Skeleton, Typography } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  notificationsApi,
  notificationsChanged,
  onNotificationsChanged,
  type AppNotification,
} from './api';
import { NotificationRow } from './NotificationList';
import { useOpenNotification } from './useOpenNotification';

/** How often the bell asks for the unread count while the tab is open and visible. */
export const POLL_MS = 60_000;

/** The unread count, asked every minute and whenever the tab comes back into view. */
function useUnreadCount(): [number, () => void] {
  const [count, setCount] = useState(0);
  const refresh = useCallback(() => {
    if (document.visibilityState === 'hidden') return;
    notificationsApi
      .unreadCount()
      .then((r) => setCount(r.data.count))
      .catch(() => {
        // the bell stays quiet: the page itself shows connection problems
      });
  }, []);

  useEffect(() => {
    refresh();
    const timer = window.setInterval(refresh, POLL_MS);
    const onVisible = () => document.visibilityState === 'visible' && refresh();
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', refresh);
    const stop = onNotificationsChanged(refresh);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', refresh);
      stop();
    };
  }, [refresh]);

  return [count, refresh];
}

const LATEST = 8;

/** The top bar's bell: the unread count and, when opened, the latest notifications. */
export function NotificationBell() {
  const [count] = useUnreadCount();
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<AppNotification[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [marking, setMarking] = useState(false);
  const openItem = useOpenNotification(() => setOpen(false));

  const load = useCallback(() => {
    setFailed(false);
    notificationsApi
      .list({ size: LATEST })
      .then((r) => setItems(r.data.items))
      .catch(() => setFailed(true));
  }, []);

  useEffect(() => {
    if (open) load();
  }, [open, load]);

  const markAll = async () => {
    setMarking(true);
    try {
      await notificationsApi.markAllRead();
      notificationsChanged();
      load();
    } catch {
      setFailed(true);
    } finally {
      setMarking(false);
    }
  };

  const content = (
    <div style={{ width: 360, maxWidth: 'calc(100vw - 32px)' }}>
      <Flex justify="space-between" align="center" style={{ padding: '0 4px 8px' }}>
        <Typography.Text strong>Notifications</Typography.Text>
        <Button
          size="small"
          type="link"
          onClick={() => void markAll()}
          loading={marking}
          disabled={count === 0}
        >
          Mark all as read
        </Button>
      </Flex>
      <div style={{ maxHeight: 420, overflowY: 'auto' }}>
        {failed ? (
          <Flex vertical align="center" gap={8} style={{ padding: 16 }}>
            <Typography.Text type="secondary">Notifications could not be loaded.</Typography.Text>
            <Button size="small" onClick={load}>
              Try again
            </Button>
          </Flex>
        ) : items === null ? (
          <Skeleton active paragraph={{ rows: 3 }} style={{ padding: 8 }} />
        ) : items.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="You have no notifications." />
        ) : (
          items.map((item) => (
            <NotificationRow key={item.id} item={item} onOpen={(i) => void openItem(i)} />
          ))
        )}
      </div>
      <Divider style={{ margin: '8px 0' }} />
      <Flex justify="center">
        <Link to="/notifications" onClick={() => setOpen(false)}>
          See all notifications
        </Link>
      </Flex>
    </div>
  );

  return (
    <Popover
      content={content}
      trigger="click"
      placement="bottomRight"
      open={open}
      onOpenChange={setOpen}
      arrow={false}
    >
      <Button
        type="text"
        aria-label={count > 0 ? `Notifications, ${count} unread` : 'Notifications'}
        icon={
          <Badge count={count} overflowCount={99} size="small">
            <BellOutlined style={{ fontSize: 18 }} />
          </Badge>
        }
        style={{ height: 40, width: 44 }}
      />
    </Popover>
  );
}
