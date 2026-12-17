import { theme } from 'antd';

/**
 * The MailPilot mark plus the product name. Decorative (the page title names the product). The
 * company logo from company settings (F-04) will replace it.
 */
export function BrandMark({
  size = 'default',
  collapsed = false,
  inverted = false,
}: {
  size?: 'default' | 'large';
  collapsed?: boolean;
  inverted?: boolean;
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
          borderRadius: 6,
          background: inverted ? 'rgba(255,255,255,0.16)' : token.colorPrimary,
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
            color: inverted ? '#fff' : token.colorText,
          }}
        >
          MailPilot
        </span>
      )}
    </span>
  );
}
