import { createContext, useContext } from 'react';
import type { Preferences } from './api';

export interface PreferencesState {
  /** Null until loaded, or when they cannot be loaded (the browser's own formats apply then). */
  preferences: Preferences | null;
  /** Loads them again and applies them, e.g. after the company defaults or own choices are saved. */
  reload: () => Promise<void>;
}

export const PreferencesContext = createContext<PreferencesState>({
  preferences: null,
  reload: () => Promise.resolve(),
});

export function usePreferences(): PreferencesState {
  return useContext(PreferencesContext);
}
