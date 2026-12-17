import { describe, expect, it } from 'vitest';
import { IMAGE_PLACEHOLDER } from './builderBlocks';
import { checkEmail, isUsableLink, type CheckPart } from './emailCheck';

const known = new Set(['first_name', 'email', 'unsubscribe_url', 'custom.plan']);
const FOOTER = '<a href="{{unsubscribe_url}}">Unsubscribe</a>';
const part = (
  cid: string,
  type: string,
  attributes: Record<string, string>,
  inner = '',
): CheckPart => ({
  cid,
  type,
  attributes,
  inner,
});

describe('email check', () => {
  it('accepts web, mail and phone links and variables', () => {
    expect(isUsableLink('https://example.com/a?b={{email}}')).toBe(true);
    expect(isUsableLink('{{unsubscribe_url}}')).toBe(true);
    expect(isUsableLink('mailto:hi@example.com')).toBe(true);
    expect(isUsableLink('#')).toBe(false);
    expect(isUsableLink('example.com')).toBe(false);
    expect(isUsableLink('javascript:alert(1)')).toBe(false);
  });

  it('finds no problems in a good email', () => {
    const issues = checkEmail({
      parts: [
        part('b1', 'mj-button', { href: 'https://example.com' }, 'Shop'),
        part('i1', 'mj-image', { src: 'https://cdn.example.com/a.png', alt: 'Sale' }),
        part('t1', 'mj-text', {}, `Hi {{first_name | "there"}} ${FOOTER}`),
      ],
      html: `<p>${FOOTER}</p>`,
      htmlBytes: 2000,
      known,
      customFieldsKnown: true,
    });
    expect(issues).toEqual([]);
  });

  it('lists errors first, each tied to its part', () => {
    const issues = checkEmail({
      parts: [
        part('b1', 'mj-button', { href: '#' }, 'Shop now'),
        part('b2', 'mj-button', { href: 'www.example' }, 'More'),
        part('i1', 'mj-image', { src: IMAGE_PLACEHOLDER, alt: '' }),
        part('i2', 'mj-image', { src: 'https://cdn.example.com/a.png', alt: '' }),
        part('t1', 'mj-text', {}, 'Dear {{frist_name}}, see <a href="">this</a>'),
        part('t2', 'mj-text', {}, '{{custom.nope}}'),
      ],
      html: '<p>no footer</p>',
      htmlBytes: 150_000,
      known,
      customFieldsKnown: true,
    });
    expect(issues.map((i) => [i.level, i.cid ?? null, i.message.slice(0, 32)])).toEqual([
      ['error', null, 'There is no unsubscribe link. Ad'],
      ['error', 'b1', 'The "Shop now" button has no lin'],
      ['error', 'b2', `The "More" button's link is not `],
      ['error', 't1', '{{frist_name}} is not a variable'],
      ['error', 't1', 'A link in "Dear {{frist_name}}, '],
      ['error', 't2', '{{custom.nope}} is not a variabl'],
      ['warning', 'i1', 'An image has not been chosen yet'],
      ['warning', 'i2', 'An image has no alt text. People'],
      ['warning', null, 'The email is larger than 102 KB,'],
    ]);
  });

  it('does not judge custom fields it could not load', () => {
    const issues = checkEmail({
      parts: [part('t', 'mj-text', {}, `{{custom.anything}} ${FOOTER}`)],
      html: FOOTER,
      htmlBytes: 10,
      known,
      customFieldsKnown: false,
    });
    expect(issues).toEqual([]);
  });
});
