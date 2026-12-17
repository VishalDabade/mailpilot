import { describe, expect, it } from 'vitest';
import {
  decodeRule,
  describeRule,
  matchesRule,
  renderForContact,
  RULE_END,
  ruleStart,
  variablesIn,
  variableToken,
  type ContentRule,
  type PersonalizeContact,
} from './personalize';

const ANA: PersonalizeContact = {
  email: 'ana@example.test',
  firstName: 'Ana',
  lastName: null,
  phone: null,
  company: 'Acme & Co',
  jobTitle: null,
  country: 'India',
  state: null,
  city: null,
  tags: [{ id: 'vip' }],
  lists: [{ id: 'news' }],
  custom: { plan: 'Gold', member: true },
};

describe('variables', () => {
  it('writes and finds variables, with fallbacks', () => {
    expect(variableToken('first_name')).toBe('{{first_name}}');
    expect(variableToken('first_name', ' there ')).toBe('{{first_name | "there"}}');
    expect(variableToken('first_name', 'say "hi" {x}')).toBe('{{first_name | "say hi x"}}');
    expect(variablesIn('Hi {{first_name | "there"}}, {{ custom.plan }} {{first_name}}')).toEqual([
      'first_name',
      'custom.plan',
    ]);
  });

  it('fills in a contact, using fallbacks and escaping values', () => {
    const html =
      '<p>Hi {{first_name | "there"}} {{last_name | "friend"}} of {{company}}: {{custom.plan}} {{custom.member}}</p><a href="{{unsubscribe_url}}">x</a>';
    expect(renderForContact(html, ANA)).toBe(
      '<p>Hi Ana friend of Acme &amp; Co: Gold Yes</p><a href="#">x</a>',
    );
  });
});

describe('row rules', () => {
  const vip: ContentRule = { mode: 'show', subject: 'tag', id: 'vip', name: 'VIP' };
  const notNews: ContentRule = { mode: 'hide', subject: 'list', id: 'news', name: 'Newsletter' };
  const gold: ContentRule = {
    mode: 'show',
    subject: 'field',
    field: 'custom.plan',
    fieldLabel: 'Plan',
    op: 'is',
    value: 'gold',
  };

  it('describes rules in words', () => {
    expect(describeRule(vip)).toBe('Only for contacts tagged VIP');
    expect(describeRule(notNews)).toBe('Hidden from contacts on the Newsletter list');
    expect(describeRule(gold)).toBe('Only for contacts whose Plan is "gold"');
    expect(describeRule({ ...gold, op: 'isEmpty', mode: 'hide' })).toBe(
      'Hidden from contacts whose Plan is empty',
    );
  });

  it('matches tags, lists and field values (case ignored)', () => {
    expect(matchesRule(vip, ANA)).toBe(true);
    expect(matchesRule(notNews, ANA)).toBe(false);
    expect(matchesRule(gold, ANA)).toBe(true);
    expect(matchesRule({ ...gold, op: 'contains', value: 'OL' }, ANA)).toBe(true);
    expect(matchesRule({ ...gold, field: 'last_name', op: 'isEmpty' }, ANA)).toBe(true);
    expect(matchesRule({ ...vip, id: 'other' }, ANA)).toBe(false);
  });

  it('keeps or drops ruled rows for a contact; rules survive encoding, also with any text', () => {
    const odd: ContentRule = { ...gold, value: 'naïve -- "quoted" -->' };
    expect(decodeRule(ruleStart(odd).slice('<!--mp:if '.length, -3))).toEqual(odd);
    expect(ruleStart(odd)).not.toMatch(/--.*--.*--/);
    const html = `<div>top</div>${ruleStart(vip)}<div>vip</div>${RULE_END}${ruleStart(notNews)}<div>not news</div>${RULE_END}<div>end</div>`;
    expect(renderForContact(html, ANA)).toBe('<div>top</div><div>vip</div><div>end</div>');
    expect(renderForContact(html, { ...ANA, tags: [], lists: [] })).toBe(
      '<div>top</div><div>not news</div><div>end</div>',
    );
  });
});
