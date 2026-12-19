import { useMemo } from 'react';
import { settingsApi } from '@/features/settings/api';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { humanize } from '@/shared/ui/format';
import { AUDIENCE_PERMS, contactsApi, groupsApi, listsApi, tagsApi } from './api';
import {
  arity,
  opLabel,
  opSuffix,
  segmentsApi,
  SEGMENT_PERMS,
  type FieldDef,
  type FieldKind,
  type RuleCondition,
} from './segmentApi';

/** Names and choices for segment conditions: fields, countries, owners, lists, groups and tags. */
type Option = { value: string; label: string };

const SOURCE_NAMES: Record<string, string> = {
  MANUAL: 'Added by hand',
  IMPORT: 'Import',
  FORM: 'Signup form',
  API: 'API',
};

/** What value pickers offer, and names for the ids and codes in saved rules. */
export interface RuleOptions {
  fields: FieldDef[];
  byKey: Map<string, FieldDef>;
  choices: (kind: FieldKind, field?: FieldDef) => Option[];
  name: (kind: FieldKind, value: string) => string;
  loading: boolean;
}

/** Loads the fields and the countries, owners, lists, groups and tags the caller may see. */
export function useRuleOptions(fields: FieldDef[] | undefined): RuleOptions {
  const { hasPermission } = useAuth();
  const countries = useApiQuery('settings:options', (signal) => settingsApi.options(signal));
  const filters = useApiQuery(
    hasPermission(AUDIENCE_PERMS.contactView) ? 'audience:contact-filters' : null,
    (signal) => contactsApi.filters(signal),
  );
  const lists = useApiQuery(
    hasPermission(AUDIENCE_PERMS.listView) ? 'audience:lists:all' : null,
    (signal) => listsApi.all(false, signal),
  );
  const groups = useApiQuery(
    hasPermission(AUDIENCE_PERMS.groupView) ? 'audience:groups:all' : null,
    (signal) => groupsApi.all(false, signal),
  );
  const tags = useApiQuery(
    hasPermission(AUDIENCE_PERMS.tagView) ? 'audience:tags' : null,
    (signal) => tagsApi.list(signal),
  );
  const campaigns = useApiQuery(
    hasPermission(SEGMENT_PERMS.view) ? 'audience:segment-campaigns' : null,
    (signal) => segmentsApi.campaigns(signal),
  );

  return useMemo(() => {
    const byKind: Partial<Record<FieldKind, Option[]>> = {
      COUNTRY: (countries.data?.countries ?? []).map((c) => ({ value: c.value, label: c.label })),
      OWNER: (filters.data?.owners ?? []).map((o) => ({ value: o.id, label: o.name })),
      LIST: (lists.data ?? []).map((l) => ({ value: l.id, label: l.name })),
      GROUP: (groups.data ?? []).map((g) => ({ value: g.id, label: g.name })),
      TAG: (tags.data ?? []).map((t) => ({ value: t.id, label: t.name })),
      ENGAGEMENT: (campaigns.data ?? []).map((c) => ({ value: c.id, label: c.name })),
    };
    const names = new Map<string, string>();
    Object.values(byKind).forEach((opts) => opts?.forEach((o) => names.set(o.value, o.label)));
    const all = fields ?? [];
    const choices = (kind: FieldKind, field?: FieldDef): Option[] => {
      if (kind === 'STATUS') {
        return (field?.choices ?? []).map((c) => ({ value: c, label: humanize(c) }));
      }
      if (kind === 'SOURCE') {
        return (field?.choices ?? []).map((c) => ({ value: c, label: SOURCE_NAMES[c] ?? c }));
      }
      if (kind === 'CHOICE') return (field?.choices ?? []).map((c) => ({ value: c, label: c }));
      return byKind[kind] ?? [];
    };
    const name = (kind: FieldKind, value: string): string => {
      if (kind === 'STATUS') return humanize(value);
      if (kind === 'SOURCE') return SOURCE_NAMES[value] ?? value;
      if (['LIST', 'GROUP', 'TAG', 'OWNER'].includes(kind)) return names.get(value) ?? '(deleted)';
      if (kind === 'ENGAGEMENT') return names.get(value) ?? '(unknown campaign)';
      return names.get(value) ?? value;
    };
    return {
      fields: all,
      byKey: new Map(all.map((f) => [f.key, f])),
      choices,
      name,
      loading:
        countries.isLoading ||
        filters.isLoading ||
        lists.isLoading ||
        groups.isLoading ||
        tags.isLoading ||
        campaigns.isLoading,
    };
  }, [
    fields,
    countries.data,
    filters.data,
    lists.data,
    groups.data,
    tags.data,
    campaigns.data,
    countries.isLoading,
    filters.isLoading,
    lists.isLoading,
    groups.isLoading,
    tags.isLoading,
    campaigns.isLoading,
  ]);
}

/** "None of the campaigns" counts only contacts who were sent at least one of them. */
export const ENGAGEMENT_NOTE = '(of those sent to them)';

/** One condition in words: "City is Pune", "Lists is in any of News, VIP". */
export function conditionText(c: RuleCondition, options: RuleOptions): string {
  const field = options.byKey.get(c.field);
  if (!field) return 'A deleted field (matches no one)';
  const parts = [field.label, opLabel(c.op, field.kind)];
  const a = arity(c.op);
  if (a === 'many') {
    parts.push(c.values.map((v) => options.name(field.kind, v)).join(', '));
  } else if (a === 2) {
    parts.push(`${c.values[0] ?? '…'} and ${c.values[1] ?? '…'}`);
  } else if (a === 1) {
    parts.push(
      field.kind === 'TEXT' || field.kind === 'LINK'
        ? `“${c.values[0] ?? ''}”`
        : (c.values[0] ?? '…'),
    );
  }
  const suffix = opSuffix(c.op);
  if (suffix) parts.push(suffix);
  if (field.kind === 'ENGAGEMENT' && c.op === 'NOT_IN') parts.push(ENGAGEMENT_NOTE);
  return parts.join(' ');
}
