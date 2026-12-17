/** Quick checks of a campaign's email HTML, shown in its Content section (the builder checks more). */
import { GMAIL_CLIP_BYTES, MAX_HTML_BYTES, byteSize } from '@/features/content/templateApi';

export interface ContentCheck {
  level: 'error' | 'warning' | 'ok';
  text: string;
}

const UNSUBSCRIBE = /\{\{\s*unsubscribe_url\b/;

export function checkContent(html: string): ContentCheck[] {
  if (!html.trim()) {
    return [{ level: 'error', text: 'The email is empty: edit the design.' }];
  }
  const out: ContentCheck[] = [];
  out.push(
    UNSUBSCRIBE.test(html)
      ? { level: 'ok', text: 'Has an unsubscribe link.' }
      : { level: 'error', text: 'Add an unsubscribe link (the Footer block has one).' },
  );
  if (html.includes('data:image/svg+xml')) {
    out.push({ level: 'warning', text: 'Replace the placeholder images with your own.' });
  }
  const size = byteSize(html);
  if (size > MAX_HTML_BYTES) {
    out.push({ level: 'error', text: 'The email is over 1 MB; make it smaller.' });
  } else if (size > GMAIL_CLIP_BYTES) {
    out.push({
      level: 'warning',
      text: 'Over 102 KB: Gmail cuts it and hides the rest behind a link.',
    });
  }
  out.push({ level: 'ok', text: 'A plain-text version is included automatically.' });
  return out;
}
