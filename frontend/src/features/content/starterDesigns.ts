/**
 * MailPilot's own starter designs (C-03): MJML the builder opens as a new template. "Use this design"
 * makes an editable copy; the design itself never changes. Each one ends with an unsubscribe link.
 */
import { IMAGE_PLACEHOLDER } from './builderBlocks';
import { categoriesApi, MAX_CATEGORIES, type TemplateCategory } from './templateApi';

export interface StarterDesign {
  id: string;
  name: string;
  description: string;
  /** The category a copy is filed in (made when missing, if the person may). Blank has none. */
  category: string | null;
  mjml: string;
}

const FONT = 'Arial, Helvetica, sans-serif';
const TEXT = '#1f2937';
const MUTED = '#6b7280';

const text = (body: string, extra = '') =>
  `<mj-text font-family="${FONT}" font-size="16px" line-height="1.6" color="${TEXT}" padding="8px 24px"${extra}>${body}</mj-text>`;
const heading = (body: string, size = 28, extra = '') =>
  `<mj-text font-family="${FONT}" font-size="${size}px" font-weight="700" line-height="1.25" color="${TEXT}" padding="12px 24px"${extra}>${body}</mj-text>`;
const button = (label: string, color = '#1677ff') =>
  `<mj-button href="https://example.com" font-family="${FONT}" background-color="${color}" color="#ffffff" border-radius="6px" font-size="16px" font-weight="700" inner-padding="12px 24px" padding="12px 24px">${label}</mj-button>`;
const image = (alt: string, padding = '12px 24px') =>
  `<mj-image src="${IMAGE_PLACEHOLDER}" alt="${alt}" padding="${padding}"></mj-image>`;
const divider = `<mj-divider border-width="1px" border-color="#e5e7eb" padding="8px 24px"></mj-divider>`;
const footer = (why: string) =>
  `<mj-section padding="16px 0"><mj-column><mj-text font-family="${FONT}" align="center" font-size="12px" line-height="1.5" color="${MUTED}">${why}<br><a href="{{unsubscribe_url}}" style="color:${MUTED};">Unsubscribe</a></mj-text></mj-column></mj-section>`;
const email = (rows: string, background = '#f4f5f7') =>
  `<mjml><mj-body background-color="${background}" width="600px">${rows}</mj-body></mjml>`;
const row = (columns: string, attrs = 'background-color="#ffffff" padding="16px 0"') =>
  `<mj-section ${attrs}>${columns}</mj-section>`;
const col = (content: string) => `<mj-column>${content}</mj-column>`;

export const STARTER_DESIGNS: StarterDesign[] = [
  {
    id: 'blank',
    name: 'Blank',
    description: 'One empty row and a footer: build everything yourself.',
    category: null,
    mjml: email(
      row(
        col(text('Start writing here, or drag blocks from the left.')),
        'background-color="#ffffff" padding="32px 0"',
      ) + footer('You get this email because you signed up.'),
    ),
  },
  {
    id: 'promotional',
    name: 'Promotional',
    description: 'A big offer, a picture, two products and a strong button.',
    category: 'Promotional',
    mjml: email(
      row(
        col(
          `<mj-text font-family="${FONT}" align="center" font-size="13px" font-weight="700" letter-spacing="2px" color="#ffffff" padding="8px 24px">THIS WEEK ONLY</mj-text>` +
            `<mj-text font-family="${FONT}" align="center" font-size="40px" font-weight="700" line-height="1.15" color="#ffffff" padding="4px 24px">25% off everything</mj-text>` +
            `<mj-text font-family="${FONT}" align="center" font-size="16px" line-height="1.6" color="#e6f4ff" padding="8px 24px">Use the code SAVE25 at checkout before Sunday.</mj-text>` +
            button('Shop the sale', '#0f172a'),
        ),
        'background-color="#1677ff" padding="32px 0"',
      ) +
        row(col(image('Products on sale', '0'))) +
        row(
          col(
            image('First product') +
              heading('Product one', 20, ' align="center"') +
              text('A short line about it.', ' align="center"'),
          ) +
            col(
              image('Second product') +
                heading('Product two', 20, ' align="center"') +
                text('A short line about it.', ' align="center"'),
            ),
        ) +
        row(col(button('See all offers')), 'background-color="#ffffff" padding="0 0 24px"') +
        footer('You get this email because you signed up for offers.'),
    ),
  },
  {
    id: 'newsletter',
    name: 'Newsletter',
    description: 'A header, a lead story and two shorter stories side by side.',
    category: 'Newsletter',
    mjml: email(
      row(
        col(
          `<mj-text font-family="${FONT}" font-size="22px" font-weight="700" color="${TEXT}" padding="8px 24px">Your company</mj-text>`,
        ) +
          col(
            `<mj-text font-family="${FONT}" align="right" font-size="13px" color="${MUTED}" padding="12px 24px">Monthly news</mj-text>`,
          ),
        'background-color="#ffffff" padding="16px 0" border-bottom="3px solid #1677ff"',
      ) +
        row(
          col(
            image('Lead story') +
              heading('The lead story of this month') +
              text(
                'Two or three sentences that make people want to read on. Keep it short and friendly.',
              ) +
              button('Read more'),
          ),
          'background-color="#ffffff" padding="16px 0 24px"',
        ) +
        row(col(divider), 'background-color="#ffffff" padding="0"') +
        row(
          col(
            image('Second story') +
              heading('A second story', 18) +
              text('A sentence or two about it.') +
              text('<a href="https://example.com" style="color:#1677ff;">Read more</a>'),
          ) +
            col(
              image('Third story') +
                heading('A third story', 18) +
                text('A sentence or two about it.') +
                text('<a href="https://example.com" style="color:#1677ff;">Read more</a>'),
            ),
        ) +
        footer('You get this newsletter because you subscribed to it.'),
    ),
  },
  {
    id: 'welcome',
    name: 'Welcome',
    description: 'Greets new contacts by first name and shows three first steps.',
    category: 'Welcome',
    mjml: email(
      row(col(image('Welcome', '0')), 'background-color="#ffffff" padding="0"') +
        row(
          col(
            heading('Welcome, {{first_name | "there"}}!', 30, ' align="center"') +
              text(
                'We are glad you are here. Here is how to get the most out of your first week.',
                ' align="center"',
              ),
          ),
          'background-color="#ffffff" padding="24px 0 8px"',
        ) +
        row(
          col(
            heading('1', 28, ' align="center" color="#1677ff"') +
              text(
                '<strong>Set up your profile</strong><br>It takes two minutes.',
                ' align="center"',
              ),
          ) +
            col(
              heading('2', 28, ' align="center" color="#1677ff"') +
                text(
                  '<strong>Explore the basics</strong><br>Our short guide shows how.',
                  ' align="center"',
                ),
            ) +
            col(
              heading('3', 28, ' align="center" color="#1677ff"') +
                text(
                  '<strong>Say hello</strong><br>Reply to this email any time.',
                  ' align="center"',
                ),
            ),
        ) +
        row(col(button('Get started')), 'background-color="#ffffff" padding="0 0 32px"') +
        footer('You get this email because you just signed up.'),
    ),
  },
  {
    id: 'transactional',
    name: 'Transactional',
    description: 'A plain receipt or notice: what happened, the details, and one button.',
    category: 'Transactional',
    mjml: email(
      row(
        col(
          `<mj-text font-family="${FONT}" font-size="20px" font-weight="700" color="${TEXT}" padding="8px 24px">Your company</mj-text>`,
        ),
        'background-color="#ffffff" padding="16px 0" border-bottom="1px solid #e5e7eb"',
      ) +
        row(
          col(
            heading('Thanks for your order', 24) +
              text(
                'Hi {{first_name | "there"}}, we have received your order and are getting it ready.',
              ) +
              `<mj-table font-family="${FONT}" font-size="15px" color="${TEXT}" padding="12px 24px" cellpadding="6px">` +
              '<tr style="border-bottom:1px solid #e5e7eb;text-align:left;"><th>Item</th><th style="text-align:right;">Price</th></tr>' +
              '<tr><td>Product name</td><td style="text-align:right;">$0.00</td></tr>' +
              '<tr style="border-top:1px solid #e5e7eb;font-weight:700;"><td>Total</td><td style="text-align:right;">$0.00</td></tr>' +
              '</mj-table>' +
              button('View your order') +
              text('Questions? Just reply to this email.', ` color="${MUTED}" font-size="14px"`),
          ),
          'background-color="#ffffff" padding="16px 0 24px"',
        ) +
        footer('You get this email about an order you placed.'),
    ),
  },
];

let compiler: Promise<(mjml: string) => string> | null = null;

/** Turns starter MJML into HTML in the browser; MJML's compiler is loaded only when first needed. */
export function compileMjml(mjml: string): Promise<string> {
  compiler ??= import('mjml-browser').then((m) => {
    const toHtml =
      (m as unknown as { default?: MjmlCompiler }).default ?? (m as unknown as MjmlCompiler);
    return (source: string) => toHtml(source, { validationLevel: 'soft', minify: false }).html;
  });
  return compiler.then((c) => c(mjml));
}

type MjmlCompiler = (mjml: string, options: Record<string, unknown>) => { html: string };

/**
 * The id of the category a starter design's copy goes in: the one with its name (case ignored), made first
 * when missing and the person may manage categories; otherwise none.
 */
export async function categoryIdFor(
  name: string | null,
  categories: TemplateCategory[],
  mayCreate: boolean,
): Promise<string | null> {
  if (!name) return null;
  const found = categories.find((c) => c.name.toLowerCase() === name.toLowerCase());
  if (found) return found.id;
  if (!mayCreate || categories.length >= MAX_CATEGORIES) return null;
  try {
    return (await categoriesApi.create(name)).data.id;
  } catch {
    // someone made it at the same moment, or the list is full: file it without a category
    return null;
  }
}
