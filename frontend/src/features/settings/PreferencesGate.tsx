import { ConfigProvider, Flex, Spin } from 'antd';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { antdLocaleFor, applyDayjsLocale } from '@/shared/settings/locale';
import { setDisplayPreferences } from '@/shared/ui/format';
import { displayPreferences, settingsApi, type Preferences } from './api';
import { PreferencesContext } from './preferencesContext';

function apply(p: Preferences | null) {
  setDisplayPreferences(p ? displayPreferences(p.effective) : null);
  applyDayjsLocale(p?.effective.language ?? null);
}

/**
 * Applies the signed-in person's date, time and number formats (their own choices over the company
 * defaults) to everything below it. Sits inside RequireAuth: it needs the token. When the settings
 * cannot be loaded the app still works, with the browser's formats.
 */
export function PreferencesGate({ children }: { children: ReactNode }) {
  const [preferences, setPreferences] = useState<Preferences | null>(null);
  const [loaded, setLoaded] = useState(false);

  const load = useCallback(async (signal?: AbortSignal) => {
    try {
      const { data } = await settingsApi.preferences(signal);
      if (signal?.aborted) return;
      apply(data);
      setPreferences(data);
    } catch {
      if (signal?.aborted) return;
      // Keep what applies already; on the first load that is the browser's formats.
    }
    setLoaded(true);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => {
      controller.abort();
      apply(null);
    };
  }, [load]);

  const reload = useCallback(() => load(), [load]);
  const value = useMemo(() => ({ preferences, reload }), [preferences, reload]);

  if (!loaded) {
    return (
      <Flex justify="center" align="center" style={{ minHeight: 'var(--mp-vh, 100vh)' }}>
        <Spin size="large" aria-label="Loading your settings" />
      </Flex>
    );
  }
  // Formatting is read while rendering: a change re-renders everything below with the new formats.
  const e = preferences?.effective;
  const key = e ? `${e.timeZone}|${e.language}|${e.dateFormat}|${e.timeFormat}` : 'browser';
  return (
    <PreferencesContext.Provider value={value}>
      <ConfigProvider locale={antdLocaleFor(e?.language)}>
        <div key={key} style={{ display: 'contents' }}>
          {children}
        </div>
      </ConfigProvider>
    </PreferencesContext.Provider>
  );
}
