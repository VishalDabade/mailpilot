import { MoonOutlined, SunOutlined } from '@ant-design/icons';
import { Button, Tooltip } from 'antd';
import { useThemeMode } from '@/app/themeMode';

/** Switches the whole app between light and dark; this browser remembers it. */
export function ThemeSwitch() {
  const { mode, setMode } = useThemeMode();
  const next = mode === 'dark' ? 'light' : 'dark';
  const label = `Switch to ${next} mode`;
  return (
    <Tooltip title={label}>
      <Button
        type="text"
        aria-label={label}
        icon={mode === 'dark' ? <SunOutlined /> : <MoonOutlined />}
        onClick={() => setMode(next)}
      />
    </Tooltip>
  );
}
