import { theme, type ThemeConfig } from 'antd';
import { useEffect, useState } from 'react';

/** MailPilot design tokens on top of Ant Design. Change the brand here only. */
const BRAND = {
  colorPrimary: '#2f5bd3',
  colorInfo: '#2f5bd3',
  colorSuccess: '#16a34a',
  colorWarning: '#d97706',
  colorError: '#dc2626',
  borderRadius: 8,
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
      colorBgLayout: dark ? '#0b0d12' : '#f3f5fa',
      controlHeight: 36,
      // One quiet border colour for cards and dividers (Ant Design's default is darker).
      colorBorderSecondary: dark ? '#262a33' : '#eceef1',
    },
    components: {
      Layout: {
        // Same surface as cards, so the sidebar and header read as one frame in both themes.
        headerBg: dark ? '#141414' : '#ffffff',
        // the sidebar is dark navy in both themes
        siderBg: dark ? '#0a1024' : '#0f1a3a',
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
        // the sidebar menu (theme="dark")
        darkItemBg: 'transparent',
        darkSubMenuItemBg: 'transparent',
        darkPopupBg: '#0f1a3a',
        darkItemColor: 'rgba(255,255,255,0.86)',
        darkItemHoverColor: '#ffffff',
        darkItemHoverBg: 'rgba(255,255,255,0.06)',
        darkItemSelectedBg: 'rgba(66,105,232,0.28)',
        darkItemSelectedColor: '#ffffff',
        darkGroupTitleColor: '#8d99b8',
        itemHeight: 42,
      },
      Button: {
        fontWeight: 500,
        primaryShadow: '0 4px 12px rgba(47, 91, 211, 0.28)',
        defaultShadow: 'none',
      },
      Table: {
        headerBg: dark ? '#141414' : '#ffffff',
        headerColor: dark ? '#d6dbe4' : '#1f2937',
        headerSplitColor: 'transparent',
        headerSortActiveBg: dark ? '#1a2440' : '#eef3ff',
        headerSortHoverBg: dark ? '#1a2440' : '#eef3ff',
        bodySortBg: 'transparent',
        rowHoverBg: dark ? '#1c2330' : '#f7f9ff',
        rowSelectedBg: dark ? '#1a2440' : '#f0f5ff',
        cellPaddingBlock: 18,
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
