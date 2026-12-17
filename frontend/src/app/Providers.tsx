import { App as AntApp, ConfigProvider } from 'antd';
import { DEFAULT_ANTD_LOCALE } from '@/shared/settings/locale';
import type { ReactNode } from 'react';
import { AuthProvider } from '@/shared/auth/AuthProvider';
import { ToastProvider } from '@/shared/ui/ToastProvider';
import { mailpilotTheme, usePrefersDark } from './theme';

/** Theme, locale, notifications and auth: everything a page needs, for the app and for tests. */
export function Providers({ children }: { children: ReactNode }) {
  const dark = usePrefersDark();
  return (
    <ConfigProvider theme={mailpilotTheme(dark)} locale={DEFAULT_ANTD_LOCALE}>
      <AntApp>
        <AuthProvider>
          <ToastProvider>{children}</ToastProvider>
        </AuthProvider>
      </AntApp>
    </ConfigProvider>
  );
}
