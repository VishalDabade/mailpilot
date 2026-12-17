/** Company settings and personal preferences (platform-service, F-04). */
import { api, getBlob } from '@/shared/api/client';
import type { DisplayPreferences } from '@/shared/ui/format';

const BASE = '/api/v1/platform';

export type DateFormat = DisplayPreferences['dateFormat'];
export type TimeFormat = DisplayPreferences['timeFormat'];

/** How dates, times and numbers look. In personal choices a null part follows the company. */
export interface Display {
  timeZone: string | null;
  language: string | null;
  dateFormat: DateFormat | null;
  timeFormat: TimeFormat | null;
}

/** The company's own display defaults: never empty. */
export interface CompanyDisplay {
  timeZone: string;
  language: string;
  dateFormat: DateFormat;
  timeFormat: TimeFormat;
}

export interface Address {
  line1: string | null;
  line2: string | null;
  city: string | null;
  region: string | null;
  postalCode: string | null;
  country: string | null;
}

export interface Company {
  name: string;
  website: string | null;
  industry: string | null;
  address: Address;
  display: CompanyDisplay;
  hasLogo: boolean;
  updatedAt: string | null;
  updatedBy: string | null;
  version: number;
}

export interface CompanyInput {
  version: number;
  name: string;
  website: string | null;
  industry: string | null;
  address: Address;
  display: CompanyDisplay;
}

export interface Preferences {
  own: Display;
  company: CompanyDisplay;
  effective: CompanyDisplay;
  companyName: string;
  version: number;
}

export interface Option {
  value: string;
  label: string;
}

export interface SettingsOptions {
  languages: Option[];
  dateFormats: Option[];
  timeFormats: Option[];
  industries: Option[];
  countries: Option[];
  timeZones: string[];
}

/** The same limits the server applies (CompanySettingsService). */
export const LOGO_TYPES = ['image/png', 'image/jpeg', 'image/webp'];
export const LOGO_MAX_BYTES = 1024 * 1024;

export const SETTINGS_PERMS = {
  companyView: 'settings.company.view',
  companyUpdate: 'settings.company.update',
} as const;

export type CompanySmtpSecurity = 'NONE' | 'STARTTLS' | 'SSL';

/** The company's own email settings (never the password itself). */
export interface CompanyEmail {
  enabled: boolean;
  fromEmail: string | null;
  fromName: string | null;
  replyTo: string | null;
  host: string | null;
  port: number | null;
  security: CompanySmtpSecurity | null;
  username: string | null;
  hasPassword: boolean;
  lastTestAt: string | null;
  lastTestOk: boolean | null;
  lastTestMessage: string | null;
  version: number;
}

/** `password`: empty keeps the saved one. */
export interface CompanyEmailInput {
  version: number;
  enabled: boolean;
  fromEmail: string | null;
  fromName: string | null;
  replyTo: string | null;
  host: string | null;
  port: number | null;
  security: CompanySmtpSecurity | null;
  username: string | null;
  password: string;
  clearPassword: boolean;
}

export const settingsApi = {
  company: (signal?: AbortSignal) => api.get<Company>(`${BASE}/company`, { signal }),
  updateCompany: (input: CompanyInput) => api.put<Company>(`${BASE}/company`, input),
  uploadLogo: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return api.put<Company>(`${BASE}/company/logo`, form, { timeoutMs: 60_000 });
  },
  removeLogo: () => api.delete<Company>(`${BASE}/company/logo`),
  /** `version` makes a changed logo a new address, past the browser's 5-minute cache. */
  logo: (version: number, signal?: AbortSignal) =>
    getBlob(`${BASE}/company/logo`, { signal, query: { v: version } }),
  companyEmail: (signal?: AbortSignal) =>
    api.get<CompanyEmail>(`${BASE}/company/email`, { signal }),
  updateCompanyEmail: (input: CompanyEmailInput) =>
    api.put<CompanyEmail>(`${BASE}/company/email`, input),
  /** Sends a test email to you with the saved settings; waits on the mail server. */
  testCompanyEmail: () =>
    api.post<CompanyEmail>(`${BASE}/company/email/test`, undefined, { timeoutMs: 60_000 }),
  options: (signal?: AbortSignal) =>
    api.get<SettingsOptions>(`${BASE}/settings/options`, { signal }),
  preferences: (signal?: AbortSignal) => api.get<Preferences>(`${BASE}/me/preferences`, { signal }),
  choosePreferences: (version: number, own: Display) =>
    api.put<Preferences>(`${BASE}/me/preferences`, { version, ...own }),
  /** Your own name (identity-service); the email address is your sign-in and does not change here. */
  rename: (name: string) => api.put<unknown>('/api/v1/identity/me', { name }),
};

/** The shape the formatting helpers take. */
export function displayPreferences(d: CompanyDisplay): DisplayPreferences {
  return {
    timezone: d.timeZone,
    language: d.language,
    dateFormat: d.dateFormat,
    timeFormat: d.timeFormat,
  };
}
