import { theme, type ThemeConfig } from 'antd';
import { useEffect, useState } from 'react';

/** MailPilot design tokens on top of Ant Design. Change the brand here only. */
const BRAND = {
  colorPrimary: '#2f5bd3',
  colorInfo: '#2f5bd3',
  colorSuccess: '#16a34a',
  colorWarning: '#d97706',
  colorError: '#dc2626',
  borderRadius: 6,
  fontFamily:
    "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
};

export function mailpilotTheme(dark: boolean): ThemeConfig {
  return {
    algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      ...BRAND,
      // Animations off under test: jsdom never fires the animation events antd waits for.
      motion: import.meta.env.MODE !== 'test',
      colorBgLayout: dark ? '#0b0d12' : '#f5f6f8',
      // One quiet border colour for cards and dividers (Ant Design's default is darker).
      colorBorderSecondary: dark ? '#262a33' : '#eceef1',
    },
    components: {
      Layout: {
        // Same surface as cards, so the sidebar and header read as one frame in both themes.
        headerBg: dark ? '#141414' : '#ffffff',
        siderBg: dark ? '#141414' : '#ffffff',
        headerHeight: 60,
        headerPadding: '0 20px',
      },
      Menu: {
        itemBg: 'transparent',
        groupTitleColor: dark ? '#7d8594' : '#8a93a3',
        itemBorderRadius: 6,
        itemMarginInline: 8,
        itemSelectedBg: dark ? '#1f2d4d' : '#eaf0fd',
        itemSelectedColor: dark ? '#8fb0ff' : '#2f5bd3',
      },
      Table: {
        headerBg: dark ? '#1a2029' : '#f8fafc',
        headerColor: dark ? '#9aa3b2' : '#5c6575',
        rowHoverBg: dark ? '#1c2330' : '#f5f8ff',
      },
      Card: { headerFontSize: 15, headerHeight: 52 },
      Descriptions: { labelBg: dark ? '#1a2029' : '#f8fafc' },
      Tabs: { horizontalMargin: '0 0 20px 0' },
    },
  };
}

/** Follows the operating system's light/dark setting, live. */
export function usePrefersDark(): boolean {
  const query = '(prefers-color-scheme: dark)';
  const [dark, setDark] = useState(() => window.matchMedia?.(query).matches ?? false);
  useEffect(() => {
    const media = window.matchMedia?.(query);
    if (!media) return undefined;
    const onChange = (e: MediaQueryListEvent) => setDark(e.matches);
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  }, []);
  return dark;
}
