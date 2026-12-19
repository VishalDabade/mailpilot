import { describe, expect, it } from 'vitest';
import { opLabel, opSuffix, type FieldDef } from './segmentApi';
import { conditionText, type RuleOptions } from './segmentOptions';

const OPENED: FieldDef = {
  key: 'emailOpened',
  label: 'Opened',
  category: 'Engagement',
  kind: 'ENGAGEMENT',
  ops: ['IN', 'NOT_IN', 'IN_LAST', 'NOT_IN_LAST', 'NONE_OF_LAST', 'IS_NOT_EMPTY', 'IS_EMPTY'],
  choices: [],
};
const LINK: FieldDef = {
  key: 'linkClicked',
  label: 'Link clicked',
  category: 'Engagement',
  kind: 'LINK',
  ops: ['CONTAINS', 'IS', 'NOT_CONTAINS'],
  choices: [],
};

const campaigns = new Map([['c1', 'Winter sale']]);
const options: RuleOptions = {
  fields: [OPENED, LINK],
  byKey: new Map([
    [OPENED.key, OPENED],
    [LINK.key, LINK],
  ]),
  choices: () => [],
  name: (kind, value) =>
    kind === 'ENGAGEMENT' ? (campaigns.get(value) ?? '(unknown campaign)') : value,
  loading: false,
};

describe('engagement conditions (T-04)', () => {
  it('reads as sentences', () => {
    const text = (op: Parameters<typeof opLabel>[0], values: string[], field = OPENED.key) =>
      conditionText({ field, op, values }, options);
    expect(text('IN', ['c1'])).toBe('Opened any of the campaigns Winter sale');
    expect(text('NOT_IN', ['c1', 'gone'])).toBe(
      'Opened none of the campaigns Winter sale, (unknown campaign) (of those sent to them)',
    );
    expect(text('IN_LAST', ['30'])).toBe('Opened a campaign in the last 30 days');
    expect(text('NOT_IN_LAST', ['90'])).toBe('Opened no campaign in the last 90 days');
    expect(text('NONE_OF_LAST', ['5'])).toBe('Opened none of their last 5 campaigns');
    expect(text('IS_EMPTY', [])).toBe('Opened no campaign, ever');
    expect(text('CONTAINS', ['/sale'], LINK.key)).toBe('Link clicked contains “/sale”');
    expect(text('NOT_CONTAINS', ['/sale'], LINK.key)).toBe('Link clicked never contains “/sale”');
  });

  it('asks for days or a number of campaigns', () => {
    expect(opSuffix('NOT_IN_LAST')).toBe('days');
    expect(opSuffix('NONE_OF_LAST')).toBe('campaigns');
    expect(opLabel('IN', 'LIST')).toBe('is in any of');
  });
});
