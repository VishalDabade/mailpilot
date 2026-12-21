import { App as AntApp, ConfigProvider } from 'antd';
import { DEFAULT_ANTD_LOCALE } from '@/shared/settings/locale';
import { useLayoutEffect, useMemo, useState, type ReactNode } from 'react';
import { AuthProvider } from '@/shared/auth/AuthProvider';
import { ToastProvider } from '@/shared/ui/ToastProvider';
import { mailpilotTheme } from './theme';
import { savedMode, saveMode, ThemeModeContext, type ThemeMode } from './themeMode';

/** Theme, locale, notifications and auth: everything a page needs, for the app and for tests. */
export function Providers({ children }: { children: ReactNode }) {
  const [mode, setMode] = useState<ThemeMode>(savedMode);
  // global.css reads the mode from the page itself
  useLayoutEffect(() => {
    document.documentElement.dataset.theme = mode;
  }, [mode]);
  const themeMode = useMemo(
    () => ({
      mode,
      setMode: (next: ThemeMode) => {
        saveMode(next);
        setMode(next);
      },
    }),
    [mode],
  );
  const config = useMemo(() => mailpilotTheme(mode === 'dark'), [mode]);
  return (
    <ThemeModeContext.Provider value={themeMode}>
      <ConfigProvider theme={config} locale={DEFAULT_ANTD_LOCALE}>
        <AntApp>
          <AuthProvider>
            <ToastProvider>{children}</ToastProvider>
          </AuthProvider>
        </AntApp>
      </ConfigProvider>
    </ThemeModeContext.Provider>
  );
}
