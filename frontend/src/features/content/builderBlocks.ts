/** The builder's blocks (MJML) and the email a new template starts with. */

export type BlockIcon =
  | 'html'
  | 'heading'
  | 'paragraph'
  | 'image'
  | 'button'
  | 'divider'
  | 'spacer'
  | 'footer'
  | 'columns';

export interface BuilderBlock {
  id: string;
  label: string;
  category: 'Content' | 'Columns';
  icon: BlockIcon;
  content: string;
  /** Widths of the columns, for the column blocks' little picture. */
  ratio?: number[];
}

const FONT = 'Arial, Helvetica, sans-serif';
const TEXT = '#1f2937';
const MUTED = '#6b7280';

/** A grey picture with "Choose an image", shown until an image from the media library is chosen. */
export const IMAGE_PLACEHOLDER =
  'data:image/svg+xml;charset=utf-8,' +
  encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="600" height="300" viewBox="0 0 600 300">` +
      `<rect width="600" height="300" fill="#eef0f3"/>` +
      `<g fill="none" stroke="#9aa3af" stroke-width="6"><rect x="255" y="105" width="90" height="70" rx="8"/>` +
      `<path d="M262 165l24-26 18 18 12-12 22 20"/></g><circle cx="320" cy="128" r="8" fill="#9aa3af"/>` +
      `<text x="300" y="215" font-family="Arial" font-size="18" fill="#6b7280" text-anchor="middle">Choose an image</text>` +
      `</svg>`,
  );

export function isPlaceholder(src: string | undefined): boolean {
  return !src || src.startsWith('data:image/svg+xml');
}

const heading = (text: string) =>
  `<mj-text font-family="${FONT}" font-size="28px" font-weight="700" line-height="1.25" color="${TEXT}" padding="12px 24px">${text}</mj-text>`;
const paragraph = (text: string) =>
  `<mj-text font-family="${FONT}" font-size="16px" line-height="1.6" color="${TEXT}" padding="8px 24px">${text}</mj-text>`;
const image = `<mj-image src="${IMAGE_PLACEHOLDER}" alt="" padding="12px 24px"></mj-image>`;
const button = `<mj-button href="https://example.com" font-family="${FONT}" background-color="#1677ff" color="#ffffff" border-radius="6px" font-size="16px" font-weight="700" inner-padding="12px 24px" padding="12px 24px">Call to action</mj-button>`;
const footer = `<mj-section padding="16px 0"><mj-column><mj-text font-family="${FONT}" align="center" font-size="12px" line-height="1.5" color="${MUTED}">You get this email because you signed up.<br><a href="{{unsubscribe_url}}" style="color:${MUTED};">Unsubscribe</a></mj-text></mj-column></mj-section>`;

function columns(widths: number[]): string {
  const total = widths.reduce((a, b) => a + b, 0);
  const cols = widths
    .map((w) => {
      const pct = `${Math.round((w / total) * 10000) / 100}%`;
      return `<mj-column width="${pct}">${paragraph('Drop content here or start typing.')}</mj-column>`;
    })
    .join('');
  return `<mj-section background-color="#ffffff" padding="8px 0">${cols}</mj-section>`;
}

const COLUMN_LAYOUTS: { id: string; label: string; ratio: number[] }[] = [
  { id: '1', label: '1', ratio: [1] },
  { id: '2', label: '2', ratio: [1, 1] },
  { id: '3', label: '3', ratio: [1, 1, 1] },
  { id: '4', label: '4', ratio: [1, 1, 1, 1] },
  { id: '1-2', label: '1:2', ratio: [1, 2] },
  { id: '2-1', label: '2:1', ratio: [2, 1] },
  { id: '1-3', label: '1:3', ratio: [1, 3] },
  { id: '3-1', label: '3:1', ratio: [3, 1] },
];

export const BUILDER_BLOCKS: BuilderBlock[] = [
  {
    id: 'mp-heading',
    label: 'Heading',
    category: 'Content',
    icon: 'heading',
    content: heading('Your headline'),
  },
  {
    id: 'mp-paragraph',
    label: 'Paragraph',
    category: 'Content',
    icon: 'paragraph',
    content: paragraph('Start typing your message here.'),
  },
  { id: 'mp-image', label: 'Image', category: 'Content', icon: 'image', content: image },
  { id: 'mp-button', label: 'Button', category: 'Content', icon: 'button', content: button },
  {
    id: 'mp-divider',
    label: 'Divider',
    category: 'Content',
    icon: 'divider',
    content: `<mj-divider border-width="1px" border-color="#e5e7eb" padding="12px 24px"></mj-divider>`,
  },
  {
    id: 'mp-spacer',
    label: 'Spacer',
    category: 'Content',
    icon: 'spacer',
    content: `<mj-spacer height="24px"></mj-spacer>`,
  },
  { id: 'mp-footer', label: 'Footer', category: 'Content', icon: 'footer', content: footer },
  {
    id: 'mp-html',
    label: 'Custom HTML',
    category: 'Content',
    icon: 'html',
    content: `<mj-raw><div style="font-family:${FONT};font-size:16px;color:${TEXT};padding:8px 24px;">Your own HTML. Select this block, then choose Edit HTML.</div></mj-raw>`,
  },
  ...COLUMN_LAYOUTS.map((c) => ({
    id: `mp-columns-${c.id}`,
    label: c.label,
    category: 'Columns' as const,
    icon: 'columns' as const,
    content: columns(c.ratio),
    ratio: c.ratio,
  })),
];

/** What a new builder template starts with: an image, a headline, a message, a button and a footer. */
export const STARTER_MJML = `<mjml><mj-body background-color="#f4f5f7" width="600px">
<mj-section background-color="#ffffff" padding="24px 0 0"><mj-column>${image}</mj-column></mj-section>
<mj-section background-color="#ffffff" padding="0 0 24px"><mj-column>${heading('Your headline')}${paragraph('Start typing your message here. Click any text to change it, and drag blocks from the left to add more.')}${button}</mj-column></mj-section>
${footer}
</mj-body></mjml>`;
