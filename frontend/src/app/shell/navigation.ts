import type { MailPilotUser } from '@/shared/auth/session';

/** Icon names the shell knows how to draw (keeps this file free of JSX). */
export type NavIcon =
  | 'dashboard'
  | 'contacts'
  | 'import'
  | 'lists'
  | 'groups'
  | 'segments'
  | 'recipients'
  | 'tags'
  | 'campaigns'
  | 'create'
  | 'scheduled'
  | 'drafts'
  | 'replies'
  | 'abtest'
  | 'builder'
  | 'templates'
  | 'media'
  | 'workflows'
  | 'history'
  | 'forms'
  | 'pages'
  | 'reports'
  | 'domains'
  | 'senders'
  | 'providers'
  | 'suppression'
  | 'bounces'
  | 'apps'
  | 'apiKeys'
  | 'webhooks'
  | 'users'
  | 'roles'
  | 'permissions'
  | 'security'
  | 'settings'
  | 'audit'
  | 'system';

/**
 * The app's menu, in the order of the module.md sidebar. An entry is shown only when the user has at
 * least one of `anyPermission`. Hiding a link is a convenience, not security: the backend checks
 * every request.
 */
export interface NavItem {
  to: string;
  label: string;
  icon: NavIcon;
  section: string;
  anyPermission?: string[];
  /** The build step (project_plan.md) that delivers the page; until then a placeholder is shown. */
  step: string;
}

export const NAV_ITEMS: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: 'dashboard', section: 'Main', step: 'T-04' },

  {
    to: '/contacts',
    label: 'All contacts',
    icon: 'contacts',
    section: 'Contacts',
    anyPermission: ['audience.contact.view'],
    step: 'A-01',
  },
  {
    to: '/contacts/fields',
    label: 'Fields & tags',
    icon: 'tags',
    section: 'Contacts',
    anyPermission: ['audience.field.view', 'audience.tag.view'],
    step: 'A-01',
  },
  {
    to: '/contacts/imports',
    label: 'Import / export',
    icon: 'import',
    section: 'Contacts',
    anyPermission: ['audience.contact.import', 'audience.contact.export'],
    step: 'A-03',
  },
  {
    to: '/lists',
    label: 'Lists',
    icon: 'lists',
    section: 'Contacts',
    anyPermission: ['audience.list.view'],
    step: 'A-04',
  },
  {
    to: '/groups',
    label: 'Groups',
    icon: 'groups',
    section: 'Contacts',
    anyPermission: ['audience.group.view'],
    step: 'A-05',
  },
  {
    to: '/contacts/recipients',
    label: 'Recipient check',
    icon: 'recipients',
    section: 'Contacts',
    anyPermission: ['audience.list.view', 'audience.group.view', 'audience.segment.view'],
    step: 'A-05',
  },
  {
    to: '/segments',
    label: 'Segments',
    icon: 'segments',
    section: 'Contacts',
    anyPermission: ['audience.segment.view'],
    step: 'A-06',
  },

  {
    to: '/campaigns',
    label: 'All campaigns',
    icon: 'campaigns',
    section: 'Campaigns',
    anyPermission: ['campaign.campaign.view'],
    step: 'D-03',
  },
  {
    to: '/campaigns/new',
    label: 'Create campaign',
    icon: 'create',
    section: 'Campaigns',
    anyPermission: ['campaign.campaign.create'],
    step: 'D-03',
  },
  {
    to: '/campaigns/scheduled',
    label: 'Scheduled',
    icon: 'scheduled',
    section: 'Campaigns',
    anyPermission: ['campaign.campaign.view'],
    step: 'D-06',
  },
  {
    to: '/campaigns/drafts',
    label: 'Drafts',
    icon: 'drafts',
    section: 'Campaigns',
    anyPermission: ['campaign.campaign.view'],
    step: 'D-03',
  },
  {
    to: '/replies',
    label: 'Replies',
    icon: 'replies',
    section: 'Campaigns',
    anyPermission: ['campaign.reply.view'],
    step: 'T-01',
  },
  {
    to: '/ab-tests',
    label: 'A/B testing',
    icon: 'abtest',
    section: 'Campaigns',
    anyPermission: ['campaign.abtest.view'],
    step: 'X-01',
  },

  {
    to: '/builder',
    label: 'Email builder',
    icon: 'builder',
    section: 'Email design',
    anyPermission: ['design.template.create'],
    step: 'C-02',
  },
  {
    to: '/templates',
    label: 'Templates',
    icon: 'templates',
    section: 'Email design',
    anyPermission: ['design.template.view'],
    step: 'C-02',
  },
  {
    to: '/media',
    label: 'Media library',
    icon: 'media',
    section: 'Email design',
    anyPermission: ['design.media.view'],
    step: 'C-01',
  },

  {
    to: '/automation',
    label: 'Workflows',
    icon: 'workflows',
    section: 'Automation',
    anyPermission: ['automation.workflow.view'],
    step: 'AU-01',
  },
  {
    to: '/automation/history',
    label: 'Execution history',
    icon: 'history',
    section: 'Automation',
    anyPermission: ['automation.execution.view'],
    step: 'AU-03',
  },

  {
    to: '/forms',
    label: 'Signup forms',
    icon: 'forms',
    section: 'Forms & pages',
    anyPermission: ['growth.form.view'],
    step: 'G-01',
  },
  {
    to: '/landing-pages',
    label: 'Landing pages',
    icon: 'pages',
    section: 'Forms & pages',
    anyPermission: ['growth.landing_page.view'],
    step: 'G-03',
  },

  {
    to: '/reports/campaigns',
    label: 'Campaign reports',
    icon: 'reports',
    section: 'Analytics',
    anyPermission: ['analytics.report.view'],
    step: 'T-03',
  },
  {
    to: '/reports/contacts',
    label: 'Contact reports',
    icon: 'reports',
    section: 'Analytics',
    anyPermission: ['analytics.report.view'],
    step: 'T-03',
  },
  {
    to: '/reports/automation',
    label: 'Automation reports',
    icon: 'reports',
    section: 'Analytics',
    anyPermission: ['analytics.report.view'],
    step: 'AU-03',
  },

  {
    to: '/deliverability/domains',
    label: 'Domains',
    icon: 'domains',
    section: 'Deliverability',
    anyPermission: ['deliverability.domain.view'],
    step: 'D-01',
  },
  {
    to: '/deliverability/senders',
    label: 'Senders',
    icon: 'senders',
    section: 'Deliverability',
    anyPermission: ['deliverability.sender.view'],
    step: 'D-01',
  },
  {
    to: '/deliverability/providers',
    label: 'Email providers',
    icon: 'providers',
    section: 'Deliverability',
    anyPermission: ['deliverability.provider.view'],
    step: 'D-02',
  },
  {
    to: '/deliverability/bounces',
    label: 'Bounces',
    icon: 'bounces',
    section: 'Deliverability',
    anyPermission: ['deliverability.domain.view'],
    step: 'T-01',
  },
  {
    to: '/deliverability/suppression',
    label: 'Suppression',
    icon: 'suppression',
    section: 'Deliverability',
    anyPermission: ['deliverability.suppression.view'],
    step: 'A-02',
  },

  {
    to: '/integrations',
    label: 'Apps',
    icon: 'apps',
    section: 'Integrations',
    anyPermission: ['integration.app.view'],
    step: 'I-03',
  },
  {
    to: '/integrations/api-keys',
    label: 'API keys',
    icon: 'apiKeys',
    section: 'Integrations',
    anyPermission: ['integration.api_key.view'],
    step: 'I-01',
  },
  {
    to: '/integrations/webhooks',
    label: 'Webhooks',
    icon: 'webhooks',
    section: 'Integrations',
    anyPermission: ['integration.webhook.view'],
    step: 'I-02',
  },

  {
    to: '/team/users',
    label: 'Users',
    icon: 'users',
    section: 'Team & roles',
    anyPermission: ['access.user.view'],
    step: 'F-02',
  },
  {
    to: '/team/roles',
    label: 'Roles',
    icon: 'roles',
    section: 'Team & roles',
    anyPermission: ['access.role.view'],
    step: 'F-03',
  },
  {
    to: '/team/permissions',
    label: 'Permission catalog',
    icon: 'permissions',
    section: 'Team & roles',
    anyPermission: ['access.permission.view'],
    step: 'F-03',
  },
  {
    to: '/team/security',
    label: 'Security log',
    icon: 'security',
    section: 'Team & roles',
    anyPermission: ['audit.sign_in.view', 'audit.access.view'],
    step: 'F-03',
  },

  {
    to: '/settings',
    label: 'Settings',
    icon: 'settings',
    section: 'Settings',
    anyPermission: ['settings.company.view'],
    step: 'F-04',
  },
  {
    to: '/audit',
    label: 'Audit log',
    icon: 'audit',
    section: 'Settings',
    anyPermission: ['audit.log.view'],
    step: 'F-05',
  },

  {
    to: '/system',
    label: 'System admin',
    icon: 'system',
    section: 'System',
    anyPermission: ['system.monitoring.view', 'system.config.configure'],
    step: 'S-01',
  },
];

export function visibleNavItems(user: MailPilotUser, items: NavItem[] = NAV_ITEMS): NavItem[] {
  return items.filter(
    (item) =>
      !item.anyPermission?.length || item.anyPermission.some((p) => user.permissions.includes(p)),
  );
}

/** The menu entry for a path: the longest matching prefix ("/contacts/123" → All contacts). */
export function activeNavItem(pathname: string, items: NavItem[]): NavItem | undefined {
  return items
    .filter((i) =>
      i.to === '/' ? pathname === '/' : pathname === i.to || pathname.startsWith(`${i.to}/`),
    )
    .sort((a, b) => b.to.length - a.to.length)[0];
}
