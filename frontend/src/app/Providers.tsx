import type { ReactNode } from 'react';
import { App as AntApp, ConfigProvider } from 'antd';
import { AuthProvider } from '@/auth/AuthProvider';
import { mailpilotTheme } from './theme';

/** ConfigProvider → AntApp → AuthProvider (reference order). */
export function Providers({ children }: { children: ReactNode }) {
  return (
    <ConfigProvider theme={mailpilotTheme()}>
      <AntApp>
        <AuthProvider>{children}</AuthProvider>
      </AntApp>
    </ConfigProvider>
  );
}
