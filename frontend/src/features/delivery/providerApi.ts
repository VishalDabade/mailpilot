/** Email providers and test emails (delivery-service, D-02). */
import { api } from '@/shared/api/client';

const BASE = '/api/v1/delivery/providers';

export const PROVIDER_PERMS = {
  view: 'deliverability.provider.view',
  create: 'deliverability.provider.create',
  update: 'deliverability.provider.update',
  delete: 'deliverability.provider.delete',
} as const;

/** Sending a test email of a template. */
export const TEST_EMAIL_PERM = 'design.template.test';

export type ProviderKind = 'SMTP' | 'AMAZON_SES';
export type SmtpSecurity = 'NONE' | 'STARTTLS' | 'SSL';

export const KIND_LABELS: Record<ProviderKind, string> = {
  SMTP: 'SMTP server',
  AMAZON_SES: 'Amazon SES',
};

export const SECURITY_OPTIONS: { value: SmtpSecurity; label: string; port: number }[] = [
  { value: 'STARTTLS', label: 'STARTTLS', port: 587 },
  { value: 'SSL', label: 'SSL/TLS', port: 465 },
  { value: 'NONE', label: 'None', port: 25 },
];

/** The regions where Amazon SES offers SMTP (the server checks the same list). */
export const SES_REGIONS: { value: string; label: string }[] = [
  ['us-east-1', 'US East (N. Virginia)'],
  ['us-east-2', 'US East (Ohio)'],
  ['us-west-1', 'US West (N. California)'],
  ['us-west-2', 'US West (Oregon)'],
  ['ca-central-1', 'Canada (Central)'],
  ['sa-east-1', 'South America (São Paulo)'],
  ['eu-west-1', 'Europe (Ireland)'],
  ['eu-west-2', 'Europe (London)'],
  ['eu-west-3', 'Europe (Paris)'],
  ['eu-central-1', 'Europe (Frankfurt)'],
  ['eu-central-2', 'Europe (Zurich)'],
  ['eu-north-1', 'Europe (Stockholm)'],
  ['eu-south-1', 'Europe (Milan)'],
  ['ap-south-1', 'Asia Pacific (Mumbai)'],
  ['ap-southeast-1', 'Asia Pacific (Singapore)'],
  ['ap-southeast-2', 'Asia Pacific (Sydney)'],
  ['ap-southeast-3', 'Asia Pacific (Jakarta)'],
  ['ap-northeast-1', 'Asia Pacific (Tokyo)'],
  ['ap-northeast-2', 'Asia Pacific (Seoul)'],
  ['ap-northeast-3', 'Asia Pacific (Osaka)'],
  ['af-south-1', 'Africa (Cape Town)'],
  ['me-south-1', 'Middle East (Bahrain)'],
  ['me-central-1', 'Middle East (UAE)'],
  ['il-central-1', 'Israel (Tel Aviv)'],
].map(([value, label]) => ({ value: value!, label: `${label} · ${value}` }));

export interface EmailProvider {
  id: string;
  name: string;
  kind: ProviderKind;
  host: string;
  port: number;
  security: SmtpSecurity;
  region: string | null;
  username: string | null;
  /** A password is saved; it is never sent to the browser. */
  hasPassword: boolean;
  perSecond: number | null;
  perHour: number | null;
  perDay: number | null;
  enabled: boolean;
  isDefault: boolean;
  lastTestAt: string | null;
  /** null: not tested since its settings changed. */
  lastTestOk: boolean | null;
  lastTestMessage: string | null;
  version: number;
}

export interface ProviderInput {
  name: string;
  kind: ProviderKind;
  host?: string;
  port?: number | null;
  security?: SmtpSecurity;
  region?: string | null;
  username?: string | null;
  /** Empty keeps the saved password when editing. */
  password?: string;
  clearPassword?: boolean;
  perSecond?: number | null;
  perHour?: number | null;
  perDay?: number | null;
}

export interface TestResult {
  ok: boolean;
  message: string;
  testedAt: string;
}

export interface TestEmailInput {
  /** Null: the default provider. */
  providerId: string | null;
  /** Null: an address typed for the test (fromEmail), or the default sender when none is typed. */
  senderId?: string | null;
  fromEmail?: string;
  fromName?: string;
  replyTo?: string;
  to: string[];
  subject: string;
  html: string;
}

export interface TestEmailSent {
  id: string;
  providerName: string;
  to: string[];
}

export const MAX_TEST_RECIPIENTS = 5;

const url = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const providersApi = {
  list: (signal?: AbortSignal) => api.get<EmailProvider[]>(BASE, { signal }),
  create: (p: ProviderInput) => api.post<EmailProvider>(BASE, p),
  update: (id: string, version: number, p: ProviderInput) =>
    api.put<EmailProvider>(url(id), { version, provider: p }),
  makeDefault: (id: string) => api.post<EmailProvider>(`${url(id)}/default`),
  enable: (id: string, enabled: boolean) =>
    api.put<EmailProvider>(`${url(id)}/enabled`, { enabled }),
  test: (id: string) => api.post<TestResult>(`${url(id)}/test`),
  remove: (id: string) => api.delete<void>(url(id)),
};

export const testEmailsApi = {
  send: (e: TestEmailInput) => api.post<TestEmailSent>('/api/v1/delivery/test-emails', e),
};

/** A short sample email for "Send a test email" on the providers page. */
export const SAMPLE_EMAIL_HTML = `<!doctype html>
<html><body style="margin:0;padding:24px;background:#f4f5f7;font-family:Arial,Helvetica,sans-serif;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr><td align="center">
<table role="presentation" width="560" cellpadding="0" cellspacing="0" style="background:#ffffff;border-radius:8px;">
<tr><td style="padding:32px;color:#1f2937;">
<h1 style="margin:0 0 12px;font-size:22px;">It works</h1>
<p style="margin:0;font-size:15px;line-height:1.6;">This test email came through your email provider in MailPilot.
If you can read it, MailPilot can send through this provider.</p>
</td></tr></table></td></tr></table>
</body></html>`;
