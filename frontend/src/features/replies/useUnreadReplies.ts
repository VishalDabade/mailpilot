import { useCallback, useEffect, useState } from 'react';
import { onRepliesChanged, replyApi } from './replyApi';

/** How often the menu asks for unread replies while the tab is open and visible. */
export const REPLIES_POLL_MS = 60_000;

/**
 * Replies the signed-in person has not opened yet (automatic ones left out), for the menu badge: asked every
 * minute, when the tab comes back into view and when read state changes. 0 without `enabled`.
 */
export function useUnreadReplies(enabled: boolean): number {
  const [count, setCount] = useState(0);
  const refresh = useCallback(() => {
    if (!enabled || document.visibilityState === 'hidden') return;
    replyApi
      .summary()
      .then((r) => setCount(r.data.unread))
      .catch(() => {
        // the badge stays as it was: the replies page shows connection problems
      });
  }, [enabled]);

  useEffect(() => {
    if (!enabled) {
      setCount(0);
      return undefined;
    }
    refresh();
    const timer = window.setInterval(refresh, REPLIES_POLL_MS);
    const onVisible = () => document.visibilityState === 'visible' && refresh();
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', refresh);
    const stop = onRepliesChanged(refresh);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', refresh);
      stop();
    };
  }, [enabled, refresh]);

  return count;
}
