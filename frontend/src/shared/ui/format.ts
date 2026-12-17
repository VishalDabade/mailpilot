/**
 * Display formatting. Values from the API stay ISO strings. Once company settings exist (F-04) they
 * apply (time zone, date pattern, 12/24-hour clock, number grouping by language); until then, and
 * when they cannot be loaded, the browser's locale is used.
 */

export interface DisplayPreferences {
  timezone: string;
  dateFormat: 'DD_MM_YYYY' | 'MM_DD_YYYY' | 'YYYY_MM_DD' | 'DD_MMM_YYYY';
  timeFormat: 'H24' | 'H12';
  language: string;
}

let preferences: DisplayPreferences | null = null;

/** Set when the company settings load; null resets. */
export function setDisplayPreferences(next: DisplayPreferences | null): void {
  preferences = next;
}

export function getDisplayPreferences(): DisplayPreferences | null {
  return preferences;
}

/** A date-only value ("2026-04-09") is a calendar day: it is never shifted by a time zone. */
function parse(iso: string): { date: Date; dateOnly: boolean } {
  const dateOnly = /^\d{4}-\d{2}-\d{2}$/.test(iso);
  return { date: new Date(dateOnly ? `${iso}T00:00:00Z` : iso), dateOnly };
}

function datePart(date: Date, zone: string, format: DisplayPreferences['dateFormat']): string {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: zone,
    year: 'numeric',
    month: format === 'DD_MMM_YYYY' ? 'short' : '2-digit',
    day: '2-digit',
  }).formatToParts(date);
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? '';
  const [d, m, y] = [get('day'), get('month'), get('year')];
  switch (format) {
    case 'DD_MM_YYYY':
      return `${d}-${m}-${y}`;
    case 'MM_DD_YYYY':
      return `${m}/${d}/${y}`;
    case 'YYYY_MM_DD':
      return `${y}-${m}-${d}`;
    default:
      return `${d} ${m} ${y}`;
  }
}

function timePart(date: Date, zone: string, format: DisplayPreferences['timeFormat']): string {
  return new Intl.DateTimeFormat('en-US', {
    timeZone: zone,
    hour: format === 'H24' ? '2-digit' : 'numeric',
    minute: '2-digit',
    hourCycle: format === 'H24' ? 'h23' : 'h12',
  }).format(date);
}

/** Minutes the zone is ahead of UTC at that moment. */
function zoneOffsetMinutes(date: Date, zone: string): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: zone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).formatToParts(date);
  const get = (type: string) => Number(parts.find((p) => p.type === type)?.value ?? 0);
  const asUtc = Date.UTC(
    get('year'),
    get('month') - 1,
    get('day'),
    get('hour'),
    get('minute'),
    get('second'),
  );
  return Math.round((asUtc - date.getTime()) / 60_000);
}

/**
 * The moment a calendar day ("2026-12-14") starts in the person's time zone (their preferences, else
 * the browser's), as an ISO instant: what date filters send to the server.
 */
export function startOfDayIn(day: string, zone = preferences?.timezone): string {
  const [y = 1970, m = 1, d = 1] = day.split('-').map(Number);
  const midnightUtc = Date.UTC(y, m - 1, d);
  if (!zone) return new Date(y, m - 1, d).toISOString();
  // Twice: the offset at the guessed moment can differ around a daylight-saving change.
  let at = midnightUtc - zoneOffsetMinutes(new Date(midnightUtc), zone) * 60_000;
  at = midnightUtc - zoneOffsetMinutes(new Date(at), zone) * 60_000;
  return new Date(at).toISOString();
}

/** A date in a given format and zone; used by the settings page preview too. */
export function formatDateWith(iso: string, p: DisplayPreferences): string {
  const { date, dateOnly } = parse(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return datePart(date, dateOnly ? 'UTC' : p.timezone, p.dateFormat);
}

export function formatDateTimeWith(iso: string, p: DisplayPreferences): string {
  const { date } = parse(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return `${datePart(date, p.timezone, p.dateFormat)}, ${timePart(date, p.timezone, p.timeFormat)}`;
}

export function formatMoneyWith(amount: number, currency: string, language?: string): string {
  try {
    return new Intl.NumberFormat(language, { style: 'currency', currency }).format(amount);
  } catch {
    return `${amount} ${currency}`;
  }
}

export function formatDate(iso: string | null | undefined): string {
  if (!iso) return '—';
  if (preferences) return formatDateWith(iso, preferences);
  const date = new Date(iso.length === 10 ? `${iso}T00:00:00` : iso);
  return Number.isNaN(date.getTime())
    ? iso
    : date.toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  if (preferences) return formatDateTimeWith(iso, preferences);
  const date = new Date(iso);
  return Number.isNaN(date.getTime())
    ? iso
    : date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
}

/** Money comes as a decimal string (never a float) plus an ISO currency. */
export function formatMoney(
  money: { amount: string; currency: string } | null | undefined,
): string {
  if (!money) return '—';
  const amount = Number(money.amount);
  if (Number.isNaN(amount)) return `${money.amount} ${money.currency}`;
  return formatMoneyWith(amount, money.currency, preferences?.language);
}

export function formatLimit(value: number | null | undefined, unit = ''): string {
  return value === null || value === undefined
    ? 'Unlimited'
    : `${value.toLocaleString(preferences?.language)}${unit}`;
}

/** "READ_ONLY" → "Read only". */
export function humanize(value: string): string {
  const text = value.replace(/_/g, ' ').toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

const MODULE_LABELS: Record<string, string> = {
  ACCESS: 'Team & roles',
  AUDIENCE: 'Contacts',
  AUTOMATION: 'Automation',
  CAMPAIGN: 'Campaigns',
  DESIGN: 'Email design',
  DELIVERABILITY: 'Deliverability',
  GROWTH: 'Forms & pages',
  INTEGRATION: 'Integrations',
};

/** Display name of a module code ("DELIVERABILITY" -> "Deliverability"). */
export function moduleLabel(code: string): string {
  return MODULE_LABELS[code] ?? humanize(code);
}
