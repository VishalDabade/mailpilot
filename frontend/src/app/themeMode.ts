import { createContext, useContext } from 'react';

export type ThemeMode = 'light' | 'dark';

const KEY = 'mailpilot.theme';

/** The mode chosen in this browser; light until someone chooses. */
export function savedMode(): ThemeMode {
  try {
    return localStorage.getItem(KEY) === 'dark' ? 'dark' : 'light';
  } catch {
    return 'light';
  }
}

export function saveMode(mode: ThemeMode): void {
  try {
    localStorage.setItem(KEY, mode);
  } catch {
    // a remembered mode is a convenience only
  }
}

export const ThemeModeContext = createContext<{ mode: ThemeMode; setMode: (m: ThemeMode) => void }>(
  { mode: 'light', setMode: () => undefined },
);

export const useThemeMode = () => useContext(ThemeModeContext);
