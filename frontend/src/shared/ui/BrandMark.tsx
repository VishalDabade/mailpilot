import { theme } from 'antd';

/**
 * The MailPilot mark plus the product name. Decorative (the page title names the product). The
 * company logo from company settings (F-04) will replace it.
 */
export function BrandMark({
  size = 'default',
  collapsed = false,
  inverted = false,
  brand = false,
}: {
  size?: 'default' | 'large';
  collapsed?: boolean;
  inverted?: boolean;
  /** On the dark sidebar: a bright mark and white name. */
  brand?: boolean;
}) {
  const { token } = theme.useToken();
  const box = size === 'large' ? 40 : 32;
  return (
    <span
      aria-hidden="true"
      style={{ display: 'inline-flex', alignItems: 'center', gap: 10, fontWeight: 700 }}
    >
      <span
        style={{
          display: 'grid',
          placeItems: 'center',
          width: box,
          height: box,
          borderRadius: brand ? 8 : 6,
          background: brand
            ? 'linear-gradient(135deg, #4f7cff 0%, #3b5bdb 55%, #6d4ce6 100%)'
            : inverted
              ? 'rgba(255,255,255,0.16)'
              : token.colorPrimary,
          boxShadow: brand ? '0 4px 12px rgba(79, 124, 255, 0.35)' : undefined,
          color: '#fff',
          fontSize: size === 'large' ? 18 : 15,
          letterSpacing: '0.02em',
        }}
      >
        M
      </span>
      {!collapsed && (
        <span
          style={{
            fontSize: size === 'large' ? 22 : 18,
            letterSpacing: '0.02em',
            color: inverted || brand ? '#fff' : token.colorText,
          }}
        >
          MailPilot
        </span>
      )}
    </span>
  );
}
