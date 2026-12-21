import { theme, type ThemeConfig } from 'antd';

/**
 * MailPilot design tokens on top of Ant Design: Daybreak Blue and no green anywhere. A success is
 * drawn in a deeper blue, so done and in progress still read apart. Change the brand here only.
 */
const BRAND = {
  colorPrimary: '#1677ff',
  colorInfo: '#1677ff',
  colorSuccess: '#0958d9',
  borderRadius: 8,
  fontFamily:
    "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
};

/** Ant Design's light or dark algorithm; every shade comes from it. */
export function mailpilotTheme(dark: boolean): ThemeConfig {
  return {
    algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      ...BRAND,
      // Animations off under test: jsdom never fires the animation events antd waits for.
      motion: import.meta.env.MODE !== 'test',
      controlHeight: 36,
    },
    components: {
      Layout: {
        // Same surface as cards, so the sidebar and header read as one frame.
        headerBg: dark ? '#141414' : '#ffffff',
        siderBg: dark ? '#141414' : '#ffffff',
        headerHeight: 60,
        headerPadding: '0 20px',
      },
      Menu: { itemBg: 'transparent' },
      Card: { headerFontSize: 15, headerHeight: 52 },
      Tabs: { horizontalMargin: '0 0 20px 0' },
    },
  };
}
