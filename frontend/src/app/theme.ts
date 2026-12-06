import { theme, type ThemeConfig } from 'antd';

/** MailPilot design tokens for antd ConfigProvider (reference app/theme.ts). */
export function mailpilotTheme(dark = false): ThemeConfig {
  return {
    algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      colorPrimary: '#2f54eb',
      borderRadius: 6,
      fontFamily: "Inter, 'Segoe UI', system-ui, -apple-system, sans-serif",
    },
  };
}
