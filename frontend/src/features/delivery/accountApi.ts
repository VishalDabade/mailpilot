/** Sending accounts: an address set up in one step (provider, sender, mailbox for replies and bounces). */
import { api } from '@/shared/api/client';
import type { MailboxAuth } from './bounceApi';
import type { SmtpSecurity } from './providerApi';

const BASE = '/api/v1/delivery/sending-accounts';

export type HostPreset = 'm365' | 'google' | 'zoho' | 'ses' | 'other';

export interface Preset {
  label: string;
  smtpHost: string;
  smtpPort: number;
  smtpSecurity: SmtpSecurity;
  imapHost: string;
  /** What the sending password is called at this host. */
  passwordLabel: string;
  /** A tip shown under the sending fields. */
  hint: string;
}

/** Servers of the common hosts; every field stays editable. */
export const PRESETS: Record<HostPreset, Preset> = {
  m365: {
    label: 'Microsoft 365',
    smtpHost: 'smtp.office365.com',
    smtpPort: 587,
    smtpSecurity: 'STARTTLS',
    imapHost: 'outlook.office365.com',
    passwordLabel: 'Password',
    hint: 'Sending with a password needs SMTP AUTH turned on for this mailbox (Microsoft 365 admin center → Users → Mail → Manage email apps).',
  },
  google: {
    label: 'Google Workspace',
    smtpHost: 'smtp.gmail.com',
    smtpPort: 465,
    smtpSecurity: 'SSL',
    imapHost: 'imap.gmail.com',
    passwordLabel: 'App password',
    hint: 'Use a 16-letter app password from the Google account (2-step verification must be on). IMAP must be on in Gmail settings.',
  },
  zoho: {
    label: 'Zoho Mail',
    smtpHost: 'smtppro.zoho.in',
    smtpPort: 465,
    smtpSecurity: 'SSL',
    imapHost: 'imappro.zoho.in',
    passwordLabel: 'Password or app password',
    hint: 'Servers for Zoho India; outside India use smtppro.zoho.com and imappro.zoho.com. IMAP access must be on in Zoho Mail settings.',
  },
  ses: {
    label: 'Amazon SES',
    smtpHost: '',
    smtpPort: 587,
    smtpSecurity: 'STARTTLS',
    imapHost: '',
    passwordLabel: 'SMTP password',
    hint: 'Use the SMTP credentials created in the Amazon SES console (not your AWS sign-in).',
  },
  other: {
    label: 'Other (SMTP)',
    smtpHost: '',
    smtpPort: 587,
    smtpSecurity: 'STARTTLS',
    imapHost: '',
    passwordLabel: 'Password',
    hint: 'Enter your host’s servers; the inbox server is suggested from the sending one.',
  },
};

/** The inbox server a sending server usually goes with. */
export function suggestImap(smtpHost: string): string {
  const h = smtpHost.trim().toLowerCase();
  if (!h) return '';
  return h.startsWith('smtp.') ? `imap.${h.slice(5)}` : h;
}

/** Setting up an account creates a provider and a sender, so it needs both. */
export const ACCOUNT_PERMS = [
  'deliverability.provider.create',
  'deliverability.sender.create',
] as const;

export interface AccountInput {
  email: string;
  name?: string;
  replyTo?: string;
  kind: 'SMTP' | 'AMAZON_SES';
  smtpHost?: string;
  smtpPort?: number;
  smtpSecurity?: SmtpSecurity;
  region?: string;
  smtpUsername?: string;
  smtpPassword?: string;
  readInbox: boolean;
  imapHost?: string;
  imapPort?: number;
  imapSecurity?: SmtpSecurity;
  imapUsername?: string;
  /** The mailbox password, or with MICROSOFT or GRAPH the client secret. */
  imapPassword?: string;
  folder?: string;
  imapAuth?: MailboxAuth;
  tenantId?: string;
  clientId?: string;
  makeDefault: boolean;
}

export interface AccountCheck {
  part: 'SENDING' | 'DOMAIN' | 'MAILBOX';
  status: 'OK' | 'WARN' | 'FAIL';
  detail: string;
}

export interface AccountCreated {
  provider: { id: string; name: string };
  sender: { id: string; email: string };
  mailbox: { id: string; name: string } | null;
  domainStatus: string | null;
}

export const accountsApi = {
  test: (input: AccountInput) => api.post<AccountCheck[]>(`${BASE}/test`, input),
  create: (input: AccountInput) => api.post<AccountCreated>(BASE, input),
};
