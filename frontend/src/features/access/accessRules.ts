import type { MailPilotUser } from '@/shared/auth/session';
import type { Permission, Scope } from './api';

/** Access rules the screens share (F-03). The backend decides; these only shape the UI. */

export type Grants = Record<string, Scope>;

export interface Area {
  submodule: string;
  byAction: Record<string, Permission>;
}

interface ModuleGroup {
  module: string;
  actions: string[];
  areas: Area[];
  permissions: Permission[];
}

/** Catalog order, grouped by module, then area (submodule); each module has its own action columns. */
export function groupCatalog(permissions: Permission[]): ModuleGroup[] {
  const groups: ModuleGroup[] = [];
  for (const p of permissions) {
    let group = groups.find((g) => g.module === p.module);
    if (!group) {
      group = { module: p.module, actions: [], areas: [], permissions: [] };
      groups.push(group);
    }
    group.permissions.push(p);
    if (!group.actions.includes(p.action)) group.actions.push(p.action);
    let area = group.areas.find((a) => a.submodule === p.submodule);
    if (!area) {
      area = { submodule: p.submodule, byAction: {} };
      group.areas.push(area);
    }
    area.byAction[p.action] = p;
  }
  return groups;
}

/**
 * Whether the signed-in person may give a permission in a scope. Mirrors the backend: a Super Admin
 * gives anything, others only what they hold (ALL covers OWN). The backend decides in the end.
 */
export function mayGive(user: MailPilotUser | null, code: string, scope: Scope): boolean {
  if (!user) return false;
  if (user.roles.includes('SUPER_ADMIN')) return true;
  if (!user.permissions.includes(code)) return false;
  return scope === 'OWN' || !user.permissionScopes.includes(`${code}@OWN`);
}
