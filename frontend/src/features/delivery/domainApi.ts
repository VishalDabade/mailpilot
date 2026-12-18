/** Sending domains and senders (delivery-service, D-01). */
import { api } from '@/shared/api/client';

export const DOMAIN_PERMS = {
  view: 'deliverability.domain.view',
  create: 'deliverability.domain.create',
  delete: 'deliverability.domain.delete',
} as const;

export const SENDER_PERMS = {
  view: 'deliverability.sender.view',
  create: 'deliverability.sender.create',
  update: 'deliverability.sender.update',
  delete: 'deliverability.sender.delete',
} as const;

export type DomainStatus = 'PENDING' | 'VERIFIED' | 'NEEDS_ATTENTION';
export type RecordKey = 'OWNERSHIP' | 'DKIM' | 'SPF' | 'DMARC';

export const RECORD_LABELS: Record<RecordKey, { name: string; purpose: string }> = {
  OWNERSHIP: { name: 'Ownership', purpose: 'Proves the domain is yours.' },
  DKIM: {
    name: 'DKIM',
    purpose: 'MailPilot signs every email from this domain with this key, whatever the provider.',
  },
  SPF: { name: 'SPF', purpose: 'Says which servers may send email for this domain.' },
  DMARC: {
    name: 'DMARC',
    purpose: 'Tells inboxes what to do with emails that fail the checks.',
  },
};

export interface DnsRecord {
  key: RecordKey;
  type: string;
  /** The full name, for example _mailpilot.example.com. */
  host: string;
  value: string;
  /** Needed for the domain to be verified (SPF and DMARC are advised). */
  required: boolean;
  /** null: not checked yet. */
  ok: boolean | null;
  /** What the last check found (SPF and DMARC). */
  found: string | null;
  advice: string | null;
}

export type HealthVerdict = 'GOOD' | 'AT_RISK' | 'SPAM' | 'NOT_CHECKED' | 'NO_PROVIDER';
export type HealthLevel = 'OK' | 'WARN' | 'FAIL';

/** One thing that helps or hurts reaching the inbox. */
export interface HealthItem {
  key: 'SPF' | 'DKIM' | 'DMARC' | 'ACCOUNT' | 'PROVIDER';
  level: HealthLevel;
  title: string;
  detail: string;
  /** The record to add or change, when that fixes it. */
  record: { type: string; host: string; value: string } | null;
  /** Where to do it at the provider, when the fix is there. */
  steps: string | null;
}

/** Will the domain's emails reach the inbox through the provider used now? */
export interface DomainHealth {
  verdict: HealthVerdict;
  summary: string;
  providerName: string | null;
  providerHost: string | null;
  /** The provider was chosen for this domain (false: the default provider). */
  providerChosen: boolean;
  items: HealthItem[];
}

export const VERDICT_LABELS: Record<HealthVerdict, string> = {
  GOOD: 'Good to send',
  AT_RISK: 'May go to spam',
  SPAM: 'Will go to spam',
  NOT_CHECKED: 'Not checked',
  NO_PROVIDER: 'No provider',
};

export interface SendingDomain {
  id: string;
  name: string;
  status: DomainStatus;
  records: DnsRecord[];
  checkProblem: string | null;
  lastCheckedAt: string | null;
  verifiedAt: string | null;
  addedByName: string;
  createdAt: string;
  senders: number;
  health: DomainHealth;
  /** The provider's DKIM selector name typed for this domain. */
  dkimSelector: string | null;
  /** The email provider its emails go through; null: the default provider. */
  providerId: string | null;
  /** Its own tracking host for open and click links (T-02). */
  tracking: TrackingHost;
  version: number;
}

export interface TrackingHost {
  /** For example track.example.com; null: links use MailPilot's own address. */
  host: string | null;
  /** The CNAME was found; null: not checked yet. */
  ok: boolean | null;
  /** What the host must be a CNAME to. */
  target: string | null;
}

export interface Sender {
  id: string;
  email: string;
  name: string;
  replyTo: string | null;
  /** Its sending domain, when that domain is added. */
  domainId: string | null;
  /** The domain of its address. */
  domainName: string;
  domainStatus: DomainStatus | 'NOT_ADDED';
  /** It may send: always while domain verification is optional, else when its domain is verified. */
  canSend: boolean;
  isDefault: boolean;
  /** Why its emails may not arrive well through the provider used now. */
  warning: string | null;
  version: number;
}

/** Who may change the sending rules. */
export const SETTINGS_PERM = 'deliverability.settings.update';

export interface SendingRules {
  /** Only senders on verified domains can be added and send (optional by default). */
  requireVerifiedDomain: boolean;
  /** Senders that could not send if verification were required now. */
  sendersAffected: number;
  /** Campaign emails may carry an open image (T-02); each campaign can switch it off too. */
  trackOpens: boolean;
  /** Campaign links may go through click tracking (T-02). */
  trackClicks: boolean;
  version: number;
}

export const sendingRulesApi = {
  get: (signal?: AbortSignal) =>
    api.get<SendingRules>('/api/v1/delivery/sending-rules', { signal }),
  change: (requireVerifiedDomain: boolean) =>
    api.put<SendingRules>('/api/v1/delivery/sending-rules', { requireVerifiedDomain }),
  changeTracking: (tracking: { trackOpens?: boolean; trackClicks?: boolean }) =>
    api.put<SendingRules>('/api/v1/delivery/sending-rules', tracking),
};

const DOMAINS = '/api/v1/delivery/domains';
const SENDERS = '/api/v1/delivery/senders';
const id = (base: string, v: string) => `${base}/${encodeURIComponent(v)}`;

export const domainsApi = {
  list: (signal?: AbortSignal) => api.get<SendingDomain[]>(DOMAINS, { signal }),
  get: (v: string, signal?: AbortSignal) => api.get<SendingDomain>(id(DOMAINS, v), { signal }),
  add: (name: string) => api.post<SendingDomain>(DOMAINS, { name }),
  check: (v: string) => api.post<SendingDomain>(`${id(DOMAINS, v)}/check`),
  remove: (v: string) => api.delete<void>(id(DOMAINS, v)),
  /** The email provider the domain's emails go through; null: the default provider. */
  sendThrough: (v: string, providerId: string | null) =>
    api.put<SendingDomain>(`${id(DOMAINS, v)}/provider`, { providerId }),
  /** The provider's DKIM selector name (empty clears it); checks the domain again. */
  setDkimSelector: (v: string, selector: string) =>
    api.put<SendingDomain>(`${id(DOMAINS, v)}/dkim-selector`, { selector }),
  /** Its own tracking host such as track.example.com (empty clears it); checks the CNAME. */
  setTrackingHost: (v: string, host: string) =>
    api.put<SendingDomain>(`${id(DOMAINS, v)}/tracking-host`, { host }),
};

export const sendersApi = {
  list: (signal?: AbortSignal) => api.get<Sender[]>(SENDERS, { signal }),
  create: (email: string, name: string, replyTo: string | null) =>
    api.post<Sender>(SENDERS, { email, name, replyTo }),
  update: (v: string, version: number, name: string, replyTo: string | null) =>
    api.put<Sender>(id(SENDERS, v), { version, name, replyTo }),
  makeDefault: (v: string) => api.post<Sender>(`${id(SENDERS, v)}/default`),
  remove: (v: string) => api.delete<void>(id(SENDERS, v)),
};

/**
 * Where to add a record in a DNS host: many hosts want only the part before your domain (and "@" for the
 * domain itself) and add the domain on their own.
 */
export function shortHost(host: string, domain: string): string {
  if (host === domain) return '@';
  return host.endsWith(`.${domain}`) ? host.slice(0, -(domain.length + 1)) : host;
}

/** How to add a TXT record at common DNS hosts. */
export const DNS_HOSTS: { name: string; steps: string }[] = [
  {
    name: 'Cloudflare',
    steps:
      'Websites → your domain → DNS → Records → Add record. Type TXT, Name: the short host, Content: the value. Save.',
  },
  {
    name: 'GoDaddy',
    steps:
      'My Products → your domain → DNS → Add New Record. Type TXT, Name: the short host (use @ for the domain itself), Value: the value. Save.',
  },
  {
    name: 'Namecheap',
    steps:
      'Domain List → Manage → Advanced DNS → Add New Record. Type TXT Record, Host: the short host (@ for the domain itself), Value: the value.',
  },
  {
    name: 'Amazon Route 53',
    steps:
      'Hosted zones → your domain → Create record. Record name: the short host (empty for the domain itself), Type TXT, Value: the value in double quotes. A DKIM value longer than 255 characters goes in as two quoted parts: "first part" "rest".',
  },
  {
    name: 'Google Cloud DNS, Squarespace (ex Google Domains)',
    steps:
      'DNS settings → Custom records → Create new record. Host name: the short host (@ for the domain itself), Type TXT, Data: the value.',
  },
  {
    name: 'Hostinger, Bluehost, cPanel',
    steps:
      'DNS Zone Editor → Add Record. Type TXT, Name: the short host (@ for the domain itself), TXT Value: the value. Keep the default TTL.',
  },
  {
    name: 'Other hosts',
    steps:
      'Add a TXT record for each row. If your host adds the domain on its own, enter only the short host. Records can take a few minutes, rarely up to 48 hours, to show; then press Check now.',
  },
];
