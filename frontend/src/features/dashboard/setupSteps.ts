/** The "Getting started" list (module.md section 30, T-05): each step ticked off from real data. */
import type { AudienceOverview, DeliverySetup } from './dashboardApi';

export interface SetupStep {
  key: string;
  title: string;
  detail: string;
  done: boolean;
  /** Not needed to send; shown, but not counted in the progress. */
  optional: boolean;
  /** Where the step is done, and the permission that page needs. */
  to: string;
  permission: string;
}

export interface SetupInput {
  setup: DeliverySetup;
  audience: AudienceOverview;
  /** Whether company details were ever saved; null when the person may not see them. */
  companySaved: boolean | null;
  /** How many templates exist; null when the person may not see templates. */
  templates: number | null;
}

export const HIDDEN_KEY = 'mailpilot.gettingStarted.hidden';
/** Getting started folded to its progress line ('1') or open ('0'); unset follows whether setup is done. */
export const FOLDED_KEY = 'mailpilot.gettingStarted.folded';

export function setupSteps({ setup, audience, companySaved, templates }: SetupInput): SetupStep[] {
  const c = audience.counts;
  const steps: (SetupStep | null)[] = [
    companySaved === null
      ? null
      : {
          key: 'company',
          title: 'Add your company details',
          detail: 'Your company name and address, shown in the footer of your emails.',
          done: companySaved,
          optional: false,
          to: '/settings',
          permission: 'settings.company.view',
        },
    {
      key: 'provider',
      title: 'Connect an email provider',
      detail:
        'The SMTP server or service that sends your emails. Test the connection once it is added.',
      done: setup.providers > 0 && setup.providerTested,
      optional: false,
      to: '/deliverability/accounts',
      permission: 'deliverability.provider.view',
    },
    {
      key: 'domain',
      title: 'Verify a sending domain',
      detail: setup.domainRequired
        ? 'Senders must be on a verified domain. Add its DKIM, SPF and DMARC records.'
        : 'Optional, but DKIM, SPF and DMARC records help your emails reach the inbox.',
      done: setup.domainsVerified > 0,
      optional: !setup.domainRequired,
      to: '/deliverability/domains',
      permission: 'deliverability.domain.view',
    },
    {
      key: 'sender',
      title: 'Add a sender',
      detail: 'The From name and address your contacts see.',
      done: setup.senders > 0,
      optional: false,
      to: '/deliverability/accounts?tab=senders',
      permission: 'deliverability.sender.view',
    },
    {
      key: 'contacts',
      title: 'Add or import contacts',
      detail: 'Import a CSV or Excel file, or add contacts one by one.',
      done: audience.summary.total > 0,
      optional: false,
      to: '/contacts',
      permission: 'audience.contact.view',
    },
    {
      key: 'lists',
      title: 'Create a list or group',
      detail: 'Lists and groups are who you send campaigns to.',
      done: c.lists + c.groups > 0,
      optional: false,
      to: '/lists',
      permission: 'audience.list.view',
    },
    {
      key: 'segment',
      title: 'Create a segment',
      detail: 'Optional: pick contacts by their details, or by what they opened and clicked.',
      done: c.segments > 0,
      optional: true,
      to: '/segments',
      permission: 'audience.segment.view',
    },
    templates === null
      ? null
      : {
          key: 'template',
          title: 'Create an email template',
          detail:
            'Optional: a design to start campaigns from. A campaign can also be designed on its own.',
          done: templates > 0,
          optional: true,
          to: '/templates',
          permission: 'design.template.view',
        },
    {
      key: 'test',
      title: 'Send a test email',
      detail: 'Check that your provider delivers to your own inbox.',
      done: setup.testEmailsSent > 0,
      optional: false,
      to: '/deliverability/accounts',
      permission: 'deliverability.provider.view',
    },
    {
      key: 'campaign',
      title: 'Send your first campaign',
      detail: 'Choose who it goes to, design it, run the checks and send or schedule it.',
      done: setup.campaignsSent > 0,
      optional: false,
      to: '/campaigns',
      permission: 'campaign.campaign.view',
    },
  ];
  return steps.filter((s): s is SetupStep => s !== null);
}

/** Opens and clicks are switched on but their links start at an address contacts cannot reach. */
export function trackingUnreachable(setup: DeliverySetup): boolean {
  return (setup.tracking.opens || setup.tracking.clicks) && !setup.tracking.reachable;
}
