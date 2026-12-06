/**
 * Tenant navigation, grouped as in the scope (section 4). `phase` is the implementation phase from
 * the plan (section 17); items whose phase is not built yet are shown disabled.
 */
export interface NavItem {
  key: string;
  label: string;
  path: string;
  phase: number;
}

export interface NavSection {
  key: string;
  label: string;
  items: NavItem[];
}

export const BUILT_PHASE = 1;

/** Pages that exist. Items of a built phase that are not here yet show as coming soon. */
export const AVAILABLE_PATHS = new Set(['/system-status', '/team', '/workspaces', '/billing', '/settings', '/audit-log']);

export const isAvailable = (i: NavItem) => i.phase <= BUILT_PHASE && AVAILABLE_PATHS.has(i.path);

const item = (key: string, label: string, phase: number): NavItem => ({ key, label, path: `/${key}`, phase });

export const tenantNavigation: NavSection[] = [
  {
    key: 'overview',
    label: 'Overview',
    items: [item('dashboard', 'Dashboard', 5), item('activity', 'Activity Center', 6), item('calendar', 'Marketing Calendar', 6)],
  },
  {
    key: 'audience',
    label: 'Audience',
    items: [
      item('contacts', 'Contacts', 2),
      item('groups', 'Contact Groups', 2),
      item('lists', 'Lists', 2),
      item('tags', 'Tags', 2),
      item('segments', 'Segments', 2),
      item('distribution-groups', 'Distribution Groups', 2),
      item('consent', 'Consent & Preferences', 2),
    ],
  },
  {
    key: 'marketing',
    label: 'Marketing',
    items: [
      item('campaigns', 'Campaigns', 3),
      item('templates', 'Email Templates', 3),
      item('automation', 'Automation', 8),
    ],
  },
  {
    key: 'engagement',
    label: 'Engagement',
    items: [
      item('tracking', 'Email Tracking', 5),
      item('inbox', 'Reply Inbox', 6),
      item('deliverability', 'Deliverability', 6),
      item('domains', 'Sender Domains', 4),
      item('suppression', 'Suppression', 2),
    ],
  },
  {
    key: 'growth',
    label: 'Growth',
    items: [item('forms', 'Forms', 7), item('landing-pages', 'Landing Pages', 7), item('media', 'Media Library', 7)],
  },
  {
    key: 'insights',
    label: 'Insights',
    items: [item('analytics', 'Analytics', 5), item('reports', 'Reports', 5)],
  },
  {
    key: 'developer',
    label: 'Developer',
    items: [item('api-keys', 'API Management', 7), item('webhooks', 'Webhooks', 8), item('integrations', 'Integrations', 8)],
  },
  {
    key: 'administration',
    label: 'Administration',
    items: [
      item('team', 'Team & Permissions', 1),
      item('workspaces', 'Workspaces', 1),
      item('billing', 'Subscription & Billing', 1),
      item('settings', 'Settings', 1),
      item('audit-log', 'Audit Log', 1),
      item('system-status', 'System Status', 0),
    ],
  },
];
