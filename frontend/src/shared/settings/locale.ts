/**
 * The company's language for Ant Design's own texts (pagination, date pickers, empty lists,
 * OK/Cancel) and for dayjs (month and day names in date pickers). The app's own texts are English
 * for now; see docs/skipped-features.md (i18n).
 */
import type { ConfigProviderProps } from 'antd';
import enGB from 'antd/locale/en_GB';
import enUS from 'antd/locale/en_US';
import hiIN from 'antd/locale/hi_IN';
import dayjs from 'dayjs';
import 'dayjs/locale/en-gb';
import 'dayjs/locale/en-in';
import 'dayjs/locale/hi';

type AntdLocale = NonNullable<ConfigProviderProps['locale']>;

/** The app default when no company language applies (before company settings load, sign-in pages). */
export const DEFAULT_ANTD_LOCALE: AntdLocale = enGB;
const DEFAULT_DAYJS_LOCALE = 'en-gb';

const LOCALES: Record<string, { antd: AntdLocale; dayjs: string }> = {
  'en-IN': { antd: enGB, dayjs: 'en-in' },
  'en-GB': { antd: enGB, dayjs: 'en-gb' },
  'en-US': { antd: enUS, dayjs: 'en' },
  'hi-IN': { antd: hiIN, dayjs: 'hi' },
};

export function antdLocaleFor(language: string | null | undefined): AntdLocale {
  return (language && LOCALES[language]?.antd) || DEFAULT_ANTD_LOCALE;
}

/** Switches dayjs to the language (or back to the default with null); returns the dayjs locale. */
export function applyDayjsLocale(language: string | null | undefined): string {
  const name = (language && LOCALES[language]?.dayjs) || DEFAULT_DAYJS_LOCALE;
  dayjs.locale(name);
  return name;
}
