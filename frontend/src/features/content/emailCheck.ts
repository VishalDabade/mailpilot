/**
 * "Check email" (C-02 part 2): problems to fix before sending, each tied to the part of the email it is
 * in, so the builder can select it. Errors stop an email working; warnings make it worse.
 */
import { isPlaceholder } from './builderBlocks';
import { UNSUBSCRIBE_VARIABLE, variablesIn, VARIABLE_PATTERN } from './personalize';
import { GMAIL_CLIP_BYTES, MAX_HTML_BYTES } from './templateApi';

/** One part of the email, as the editor describes it. */
export interface CheckPart {
  /** The editor's id for it, to select it. */
  cid: string;
  /** MJML type: mj-button, mj-image, mj-text, mj-raw… */
  type: string;
  attributes: Record<string, string>;
  /** Its inner HTML (text, raw HTML). */
  inner: string;
}

export interface EmailIssue {
  level: 'error' | 'warning';
  message: string;
  cid?: string;
}

/** A link a contact can follow: web, mail or phone, or a variable such as the unsubscribe link. */
export function isUsableLink(href: string | undefined): boolean {
  const h = (href ?? '').trim();
  if (!h || h === '#') return false;
  if (/^\{\{[^}]+\}\}$/.test(h)) return true;
  if (/^(mailto|tel):\S+$/i.test(h)) return true;
  // variables may sit inside a web address
  const plain = h.replace(VARIABLE_PATTERN, 'x');
  try {
    const u = new URL(plain);
    return (u.protocol === 'https:' || u.protocol === 'http:') && Boolean(u.hostname);
  } catch {
    return false;
  }
}

/** No address at all ("" or "#"), as opposed to one that is wrong. */
function missing(href: string | undefined): boolean {
  const h = (href ?? '').trim();
  return h === '' || h === '#';
}

function textOf(html: string): string {
  return html
    .replace(/<[^>]*>/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

const LINK = /<a\b[^>]*?href\s*=\s*("([^"]*)"|'([^']*)')/gi;

/**
 * @param known variable keys that exist
 * @param customFieldsKnown false when the custom fields could not be loaded (no permission to see
 *   them): then {{custom.…}} variables are not checked
 */
export function checkEmail(input: {
  parts: CheckPart[];
  html: string;
  htmlBytes: number;
  known: Set<string>;
  customFieldsKnown: boolean;
}): EmailIssue[] {
  const issues: EmailIssue[] = [];
  const { parts, html, htmlBytes, known, customFieldsKnown } = input;

  if (!html.includes(`{{${UNSUBSCRIBE_VARIABLE}}}`)) {
    issues.push({
      level: 'error',
      message:
        'There is no unsubscribe link. Add a link to {{unsubscribe_url}} (the Footer block has one).',
    });
  }

  for (const p of parts) {
    const attrText = Object.values(p.attributes).join(' ');
    for (const key of variablesIn(`${p.inner} ${attrText}`)) {
      const checkable = customFieldsKnown || !key.startsWith('custom.');
      if (checkable && !known.has(key)) {
        issues.push({
          level: 'error',
          message: `{{${key}}} is not a variable. Pick one from "Insert variable".`,
          cid: p.cid,
        });
      }
    }

    if (p.type === 'mj-button') {
      const label = textOf(p.inner) || 'Button';
      if (!isUsableLink(p.attributes.href)) {
        issues.push({
          level: 'error',
          message: missing(p.attributes.href)
            ? `The "${label}" button has no link.`
            : `The "${label}" button's link is not a web address.`,
          cid: p.cid,
        });
      }
    }

    if (p.type === 'mj-text' || p.type === 'mj-raw') {
      for (const m of p.inner.matchAll(LINK)) {
        const href = m[2] ?? m[3] ?? '';
        if (!isUsableLink(href)) {
          issues.push({
            level: 'error',
            message: missing(href)
              ? `A link in "${textOf(p.inner).slice(0, 40)}" has no address.`
              : `A link in "${textOf(p.inner).slice(0, 40)}" is not a web address.`,
            cid: p.cid,
          });
        }
      }
    }

    if (p.type === 'mj-image') {
      if (isPlaceholder(p.attributes.src)) {
        issues.push({ level: 'warning', message: 'An image has not been chosen yet.', cid: p.cid });
      } else if (!p.attributes.alt?.trim()) {
        issues.push({
          level: 'warning',
          message:
            'An image has no alt text. People who do not load images, and screen readers, see nothing.',
          cid: p.cid,
        });
      }
      if (
        p.attributes.href !== undefined &&
        p.attributes.href !== '' &&
        !isUsableLink(p.attributes.href)
      ) {
        issues.push({
          level: 'error',
          message: "An image's link is not a web address.",
          cid: p.cid,
        });
      }
    }
  }

  if (htmlBytes > MAX_HTML_BYTES) {
    issues.push({ level: 'error', message: 'The email is larger than 1 MB and cannot be sent.' });
  } else if (htmlBytes > GMAIL_CLIP_BYTES) {
    issues.push({
      level: 'warning',
      message:
        'The email is larger than 102 KB, so Gmail will cut it off with a "View entire message" link.',
    });
  }

  return issues.sort((a, b) => (a.level === b.level ? 0 : a.level === 'error' ? -1 : 1));
}
