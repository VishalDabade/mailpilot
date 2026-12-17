import { CheckOutlined } from '@ant-design/icons';
import { Button, Card, Flex, Segmented, Skeleton } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  notificationsApi,
  notificationsChanged,
  onNotificationsChanged,
  type AppNotification,
} from './api';
import { NotificationRow } from './NotificationList';
import { useOpenNotification } from './useOpenNotification';

const PAGE = 20;

type Show = 'all' | 'unread';

interface Loaded {
  items: AppNotification[];
  nextBefore: string | null;
  unreadCount: number;
}

/** All your notifications, newest first, with "Load more". Read ones go after 90 days. */
export function NotificationsPage() {
  const toast = useToast();
  const [show, setShow] = useState<Show>('all');
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [more, setMore] = useState(false);
  const [marking, setMarking] = useState(false);
  const openItem = useOpenNotification();

  const firstPage = useCallback(
    (signal?: AbortSignal) => {
      setError(null);
      notificationsApi
        .list({ unreadOnly: show === 'unread', size: PAGE }, signal)
        .then((r) => setLoaded(r.data))
        .catch((err: unknown) => {
          if (signal?.aborted) return;
          setError(err instanceof ApiError ? err : new ApiError('server', 'Unexpected error.'));
        });
    },
    [show],
  );

  useEffect(() => {
    const controller = new AbortController();
    setLoaded(null);
    firstPage(controller.signal);
    return () => controller.abort();
  }, [firstPage]);

  useEffect(() => onNotificationsChanged(() => firstPage()), [firstPage]);

  const loadMore = async () => {
    if (!loaded?.nextBefore) return;
    setMore(true);
    try {
      const r = await notificationsApi.list({
        before: loaded.nextBefore,
        unreadOnly: show === 'unread',
        size: PAGE,
      });
      setLoaded({ ...r.data, items: [...loaded.items, ...r.data.items] });
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not load more.');
    } finally {
      setMore(false);
    }
  };

  const markAll = async () => {
    setMarking(true);
    try {
      await notificationsApi.markAllRead();
      notificationsChanged();
      toast.success('All notifications marked as read.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not mark them as read.');
    } finally {
      setMarking(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Notifications"
        subtitle="What happened to your account and your team. Read notifications are kept for 90 days."
        breadcrumb={[{ label: 'Notifications' }]}
        extra={
          <Button
            icon={<CheckOutlined />}
            onClick={() => void markAll()}
            loading={marking}
            disabled={!loaded || loaded.unreadCount === 0}
          >
            Mark all as read
          </Button>
        }
      />
      <Card>
        <Segmented<Show>
          value={show}
          onChange={setShow}
          options={[
            { value: 'all', label: 'All' },
            {
              value: 'unread',
              label: loaded && loaded.unreadCount > 0 ? `Unread (${loaded.unreadCount})` : 'Unread',
            },
          ]}
          aria-label="Show"
          style={{ marginBottom: 16 }}
        />
        {error && !loaded ? (
          <ErrorState error={error} onRetry={() => firstPage()} />
        ) : !loaded ? (
          <Skeleton active paragraph={{ rows: 6 }} />
        ) : loaded.items.length === 0 ? (
          <EmptyState
            title={show === 'unread' ? 'Nothing unread.' : 'You have no notifications.'}
          />
        ) : (
          <Flex vertical gap={4} role="list" aria-label="Notifications">
            {loaded.items.map((item) => (
              <div role="listitem" key={item.id}>
                <NotificationRow item={item} onOpen={(i) => void openItem(i)} />
              </div>
            ))}
            {loaded.nextBefore && (
              <Flex justify="center" style={{ marginTop: 12 }}>
                <Button onClick={() => void loadMore()} loading={more}>
                  Load more
                </Button>
              </Flex>
            )}
          </Flex>
        )}
      </Card>
    </>
  );
}
