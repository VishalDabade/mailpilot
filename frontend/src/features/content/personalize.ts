/**
 * Personalization (C-02 part 2): variables with fallbacks, and rows shown or hidden by a rule.
 *
 * In the email:
 *  - a variable is `{{first_name}}`, or `{{first_name | "there"}}` with a fallback for contacts without one;
 *    custom fields are `{{custom.<key>}}`, and `{{unsubscribe_url}}` is each contact's unsubscribe link;
 *  - a row with a rule sits between `<!--mp:if RULE-->` and `<!--mp:endif-->`, RULE being the rule as
 *    base64url JSON. Sending (D-02) does the same as {@link renderForContact} for each contact.
 */

export type VariableGroup = 'Contact' | 'Custom fields' | 'Email';

export interface VariableDef {
  key: string;
  label: string;
  group: VariableGroup;
  /** False for links that every email gets (no fallback makes sense). */
  fallback: boolean;
}

/** Built-in contact attributes: variable key → the contact property it reads. */
const STANDARD: [string, string, keyof PersonalizeContact][] = [
  ['first_name', 'First name', 'firstName'],
  ['last_name', 'Last name', 'lastName'],
  ['email', 'Email', 'email'],
  ['phone', 'Phone', 'phone'],
  ['company', 'Company', 'company'],
  ['job_title', 'Job title', 'jobTitle'],
  ['city', 'City', 'city'],
  ['state', 'State', 'state'],
  ['country', 'Country', 'country'],
];

export const UNSUBSCRIBE_VARIABLE = 'unsubscribe_url';

export const STANDARD_VARIABLES: VariableDef[] = [
  ...STANDARD.map(([key, label]) => ({ key, label, group: 'Contact' as const, fallback: true })),
  { key: UNSUBSCRIBE_VARIABLE, label: 'Unsubscribe link', group: 'Email', fallback: false },
];

export function customVariable(field: { key: string; label: string }): VariableDef {
  return { key: `custom.${field.key}`, label: field.label, group: 'Custom fields', fallback: true };
}

/** `{{ key }}` or `{{ key | "fallback" }}`; quotes and braces in a fallback are dropped. */
export function variableToken(key: string, fallback?: string): string {
  const f = (fallback ?? '').replace(/["{}]/g, '').trim();
  return f ? `{{${key} | "${f}"}}` : `{{${key}}}`;
}

/** Finds `{{ key }}` and `{{ key | "fallback" }}`. */
export const VARIABLE_PATTERN = /\{\{\s*([a-zA-Z][\w.]*)\s*(?:\|\s*"([^"]*)"\s*)?\}\}/g;

/** The variable keys used in some text, each once. */
export function variablesIn(text: string): string[] {
  return [...new Set([...text.matchAll(VARIABLE_PATTERN)].map((m) => m[1] ?? ''))];
}

// ---- rules

export type RuleSubject = 'tag' | 'list' | 'field';
export type FieldOp = 'is' | 'isNot' | 'contains' | 'isEmpty' | 'isNotEmpty';

/** Who sees a row: only the contacts that match, or everyone but them. */
export interface ContentRule {
  mode: 'show' | 'hide';
  subject: RuleSubject;
  /** Tag or list id. */
  id?: string;
  /** Tag or list name, to describe the rule. */
  name?: string;
  /** Variable key of the field (first_name, custom.plan…). */
  field?: string;
  fieldLabel?: string;
  op?: FieldOp;
  value?: string;
}

const OP_TEXT: Record<FieldOp, string> = {
  is: 'is',
  isNot: 'is not',
  contains: 'contains',
  isEmpty: 'is empty',
  isNotEmpty: 'is not empty',
};

export const FIELD_OPS: { value: FieldOp; label: string }[] = (
  Object.keys(OP_TEXT) as FieldOp[]
).map((value) => ({ value, label: OP_TEXT[value] }));

export function opNeedsValue(op: FieldOp | undefined): boolean {
  return op === 'is' || op === 'isNot' || op === 'contains';
}

/** "Only for contacts tagged VIP", "Hidden from contacts on the Newsletter list"… */
export function describeRule(r: ContentRule): string {
  const who =
    r.subject === 'tag'
      ? `contacts tagged ${r.name ?? 'a tag'}`
      : r.subject === 'list'
        ? `contacts on the ${r.name ?? 'chosen'} list`
        : `contacts whose ${r.fieldLabel ?? r.field} ${OP_TEXT[r.op ?? 'is']}${
            opNeedsValue(r.op) ? ` "${r.value ?? ''}"` : ''
          }`;
  return r.mode === 'show' ? `Only for ${who}` : `Hidden from ${who}`;
}

function toBase64Url(text: string): string {
  let binary = '';
  for (const b of new TextEncoder().encode(text)) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function fromBase64Url(code: string): string {
  const b64 = code.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(b64 + '='.repeat((4 - (b64.length % 4)) % 4));
  return new TextDecoder().decode(Uint8Array.from(binary, (c) => c.charCodeAt(0)));
}

export const RULE_END = '<!--mp:endif-->';

export function ruleStart(r: ContentRule): string {
  return `<!--mp:if ${toBase64Url(JSON.stringify(r))}-->`;
}

export function decodeRule(code: string): ContentRule | null {
  try {
    const r = JSON.parse(fromBase64Url(code)) as ContentRule;
    return r && (r.mode === 'show' || r.mode === 'hide') ? r : null;
  } catch {
    return null;
  }
}

const RULE_BLOCK = /<!--mp:if ([A-Za-z0-9_-]+)-->([\s\S]*?)<!--mp:endif-->/g;

// ---- a contact's view

/** What personalizing needs from a contact (the audience contact has all of it). */
export interface PersonalizeContact {
  email: string;
  firstName: string | null;
  lastName: string | null;
  phone: string | null;
  company: string | null;
  jobTitle: string | null;
  country: string | null;
  state: string | null;
  city: string | null;
  tags: { id: string }[];
  lists?: { id: string }[];
  custom: Record<string, string | number | boolean>;
}

/** A contact's value for a variable, as text; empty when they have none. */
export function valueOf(c: PersonalizeContact, key: string): string {
  if (key.startsWith('custom.')) {
    const v = c.custom[key.slice('custom.'.length)];
    if (v === undefined || v === null) return '';
    if (typeof v === 'boolean') return v ? 'Yes' : 'No';
    return String(v);
  }
  const prop = STANDARD.find(([k]) => k === key)?.[2];
  const v = prop ? c[prop] : null;
  return typeof v === 'string' ? v : '';
}

export function matchesRule(r: ContentRule, c: PersonalizeContact): boolean {
  let hit: boolean;
  if (r.subject === 'tag') hit = c.tags.some((t) => t.id === r.id);
  else if (r.subject === 'list') hit = (c.lists ?? []).some((l) => l.id === r.id);
  else {
    const v = valueOf(c, r.field ?? '').trim();
    const want = (r.value ?? '').trim().toLowerCase();
    switch (r.op) {
      case 'isNot':
        hit = v.toLowerCase() !== want;
        break;
      case 'contains':
        hit = v.toLowerCase().includes(want);
        break;
      case 'isEmpty':
        hit = v === '';
        break;
      case 'isNotEmpty':
        hit = v !== '';
        break;
      default:
        hit = v.toLowerCase() === want;
    }
  }
  return r.mode === 'show' ? hit : !hit;
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

/**
 * The email as one contact gets it: rows whose rule does not match are left out, variables are
 * filled in (or their fallback), and the unsubscribe link points nowhere (it is made when sending).
 */
export function renderForContact(html: string, c: PersonalizeContact): string {
  const shown = html.replace(RULE_BLOCK, (_all, code: string, inner: string) => {
    const rule = decodeRule(code);
    return !rule || matchesRule(rule, c) ? inner : '';
  });
  return shown.replace(VARIABLE_PATTERN, (_all, key: string, fallback?: string) => {
    if (key === UNSUBSCRIBE_VARIABLE) return '#';
    const v = valueOf(c, key);
    return escapeHtml(v || fallback || '');
  });
}

/** The person sending a test email, as a contact: variables are filled in as for them. */
export function testContact(
  name: string | null | undefined,
  email: string | null | undefined,
): PersonalizeContact {
  const [first, ...rest] = (name ?? '').trim().split(/\s+/).filter(Boolean);
  return {
    email: email ?? '',
    firstName: first ?? null,
    lastName: rest.length ? rest.join(' ') : null,
    phone: null,
    company: null,
    jobTitle: null,
    country: null,
    state: null,
    city: null,
    tags: [],
    lists: [],
    custom: {},
  };
}
