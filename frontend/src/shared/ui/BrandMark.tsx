import { theme } from 'antd';

/** The MailPilot logo plus the product name. Decorative (the page title names the product). */
export function BrandMark({
  size = 'default',
  collapsed = false,
}: {
  size?: 'default' | 'large';
  /** The logo alone. */
  collapsed?: boolean;
}) {
  const { token } = theme.useToken();
  const box = size === 'large' ? 48 : 36;
  return (
    <span
      aria-hidden="true"
      style={{ display: 'inline-flex', alignItems: 'center', gap: 10, fontWeight: 700 }}
    >
      <img src="/logo.svg" alt="" width={box} height={box} style={{ display: 'block' }} />
      {!collapsed && (
        <span
          style={{
            fontSize: size === 'large' ? 24 : 19,
            letterSpacing: '0.01em',
            color: token.colorText,
          }}
        >
          MailPilot
        </span>
      )}
    </span>
  );
}
