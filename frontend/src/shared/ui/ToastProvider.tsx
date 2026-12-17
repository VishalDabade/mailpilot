import { App } from 'antd';
import { useMemo, type ReactNode } from 'react';
import { ToastContext } from './toast';

/**
 * Short confirmations after an action ("Contact saved"), using Ant Design's message API so
 * they match the rest of the UI. Must sit inside antd's <App>.
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const { message } = App.useApp();
  const api = useMemo(
    () => ({
      success: (m: string) => void message.success({ content: m, duration: 5 }),
      error: (m: string) => void message.error({ content: m, duration: 7 }),
    }),
    [message],
  );
  return <ToastContext.Provider value={api}>{children}</ToastContext.Provider>;
}
