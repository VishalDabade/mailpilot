import { theme, type ThemeConfig } from 'antd';

/** MailPilot design tokens on top of Ant Design. Change the brand here only. */
const BRAND = {
  colorPrimary: '#15803d',
  colorLink: '#15803d',
  // teal: a notice stays distinct from a success
  colorInfo: '#0f766e',
  green: '#16a34a',
  colorSuccess: '#16a34a',
  colorWarning: '#d97706',
  colorError: '#dc2626',
  borderRadius: 8,
  fontFamily:
    "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
};

/** Light only: pale shades set by hand; the ones derived from a dark green come out grey. */
const PALE = {
  colorPrimaryBg: '#e8f6ed',
  colorPrimaryBgHover: '#d5efde',
  colorPrimaryBorder: '#a3dcb7',
  colorSuccessBg: '#e9f9ef',
  colorSuccessBgHover: '#d5f3e0',
  colorSuccessBorder: '#a3dfb9',
  colorInfoBg: '#e8f6f4',
  colorInfoBorder: '#a5d9d3',
  'green-1': '#e9f9ef',
  green1: '#e9f9ef',
  'green-3': '#a3dfb9',
  green3: '#a3dfb9',
};

/** Dark only: a brighter green, readable on black. */
const BRIGHT = {
  colorPrimary: '#16a34a',
  colorLink: '#4ade80',
  colorLinkHover: '#86efac',
  colorInfo: '#14b8a6',
  colorPrimaryText: '#4ade80',
};

/** Green on white, or green on black in dark mode. */
export function mailpilotTheme(dark: boolean): ThemeConfig {
  return {
    algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      ...BRAND,
      ...(dark ? BRIGHT : PALE),
      // Animations off under test: jsdom never fires the animation events antd waits for.
      motion: import.meta.env.MODE !== 'test',
      colorBgLayout: dark ? '#0b0f0d' : '#f4f9f6',
      controlHeight: 36,
      // One quiet border colour for cards and dividers (Ant Design's default is darker).
      colorBorderSecondary: dark ? '#26302a' : '#e6eee9',
    },
    components: {
      Layout: {
        // Same surface as cards, so the sidebar and header read as one frame.
        headerBg: dark ? '#141414' : '#ffffff',
        siderBg: dark ? '#0d1410' : '#ffffff',
        headerHeight: 60,
        headerPadding: '0 20px',
      },
      Menu: {
        itemBg: 'transparent',
        groupTitleColor: dark ? '#8fa898' : '#64748b',
        itemBorderRadius: 6,
        itemMarginInline: 8,
        itemSelectedBg: dark ? '#163a25' : '#e8f6ed',
        itemSelectedColor: dark ? '#86efac' : '#15803d',
        itemHoverBg: dark ? '#18211b' : '#f2faf5',
        itemHeight: 42,
      },
      Button: {
        fontWeight: 500,
        primaryShadow: '0 4px 12px rgba(21, 128, 61, 0.24)',
        defaultShadow: 'none',
      },
      Table: {
        headerBg: dark ? '#141414' : '#ffffff',
        headerColor: dark ? '#d6e4db' : '#1f2937',
        headerSplitColor: 'transparent',
        headerSortActiveBg: dark ? '#15291d' : '#edf8f1',
        headerSortHoverBg: dark ? '#15291d' : '#edf8f1',
        bodySortBg: 'transparent',
        rowHoverBg: dark ? '#18211b' : '#f6fbf8',
        rowSelectedBg: dark ? '#15291d' : '#edf8f1',
        cellPaddingBlock: 18,
      },
      Card: { headerFontSize: 15, headerHeight: 52 },
      Descriptions: { labelBg: dark ? '#18211b' : '#f7fbf8' },
      Tabs: { horizontalMargin: '0 0 20px 0' },
    },
  };
}
