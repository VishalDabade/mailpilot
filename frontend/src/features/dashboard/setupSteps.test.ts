import { describe, expect, it } from 'vitest';
import type { AudienceOverview, DeliverySetup } from './dashboardApi';
import { setupSteps, trackingUnreachable } from './setupSteps';

const SETUP: DeliverySetup = {
  providers: 0,
  providerTested: false,
  domains: 0,
  domainsVerified: 0,
  domainRequired: true,
  senders: 0,
  testEmailsSent: 0,
  campaignsSent: 0,
  tracking: { baseUrl: 'http://localhost:5173', reachable: false, opens: true, clicks: false },
  unsubscribe: { baseUrl: 'http://localhost:5173', reachable: false },
};
const AUDIENCE = {
  summary: { total: 0 },
  counts: { lists: 0, groups: 2, segments: 0, imported: 0 },
} as unknown as AudienceOverview;

describe('getting started steps (T-05)', () => {
  it('follows module.md section 30 and ticks off what exists', () => {
    const steps = setupSteps({
      setup: SETUP,
      audience: AUDIENCE,
      companySaved: true,
      templates: 3,
    });
    expect(steps.map((s) => s.key)).toEqual([
      'company',
      'provider',
      'domain',
      'sender',
      'contacts',
      'lists',
      'segment',
      'template',
      'test',
      'campaign',
    ]);
    const done = Object.fromEntries(steps.map((s) => [s.key, s.done]));
    expect(done).toMatchObject({ company: true, lists: true, template: true, provider: false });
    expect(steps.find((s) => s.key === 'domain')?.optional).toBe(false);
  });

  it('needs a tested provider, makes the domain optional when the company allows it, and leaves out steps it cannot see', () => {
    const steps = setupSteps({
      setup: { ...SETUP, providers: 1, domainRequired: false },
      audience: AUDIENCE,
      companySaved: null,
      templates: null,
    });
    expect(steps.find((s) => s.key === 'provider')?.done).toBe(false);
    expect(steps.find((s) => s.key === 'domain')?.optional).toBe(true);
    expect(steps.map((s) => s.key)).not.toContain('company');
    expect(steps.map((s) => s.key)).not.toContain('template');
  });

  it('warns about tracking only when it is on and cannot be reached', () => {
    expect(trackingUnreachable(SETUP)).toBe(true);
    expect(
      trackingUnreachable({ ...SETUP, tracking: { ...SETUP.tracking, reachable: true } }),
    ).toBe(false);
    expect(trackingUnreachable({ ...SETUP, tracking: { ...SETUP.tracking, opens: false } })).toBe(
      false,
    );
  });
});
