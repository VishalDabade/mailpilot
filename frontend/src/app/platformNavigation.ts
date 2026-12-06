/** Platform console navigation and role names. */
export interface ConsoleItem {
  path: string;
  label: string;
  permission: string;
}

/** Console sections; each shows only to platform roles that hold its permission. */
export const consoleNavigation: ConsoleItem[] = [
  { path: '/platform/tenants', label: 'Companies', permission: 'platform.tenant.view' },
  { path: '/platform/plans', label: 'Plans', permission: 'platform.tenant.view' },
  { path: '/platform/users', label: 'Platform users', permission: 'platform.user.manage' },
  { path: '/platform/settings', label: 'Global settings', permission: 'platform.tenant.view' },
  { path: '/platform/audit', label: 'Audit log', permission: 'platform.audit.view' },
];

const ROLE_LABELS: Record<string, string> = {
  PLATFORM_SUPER_ADMIN: 'Platform super admin',
  PLATFORM_OPERATOR: 'Platform operator',
  PLATFORM_FINANCE: 'Platform finance',
};

export const roleLabel = (code: string) => ROLE_LABELS[code] ?? code;
