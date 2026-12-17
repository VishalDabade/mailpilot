import { useNavigate } from 'react-router-dom';
import { notificationsApi, notificationsChanged, type AppNotification } from './api';

/** Opening a notification marks it read and goes to its page, if it has one. */
export function useOpenNotification(after?: () => void) {
  const navigate = useNavigate();
  return async (item: AppNotification) => {
    if (item.readAt === null) {
      try {
        await notificationsApi.markRead(item.id);
        notificationsChanged();
      } catch {
        // still go where it points; it stays unread
      }
    }
    after?.();
    if (item.link) navigate(item.link);
  };
}
