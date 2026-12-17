import { useMemo } from 'react';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { AUDIENCE_PERMS, fieldsApi, listsApi, tagsApi } from '@/features/audience/api';
import { customVariable, STANDARD_VARIABLES, type VariableDef } from './personalize';

export interface PersonalizeData {
  variables: VariableDef[];
  /** Every variable key that exists. */
  known: Set<string>;
  /** False when the custom fields could not be loaded (no permission), so they are not checked. */
  customFieldsKnown: boolean;
  tags: { id: string; name: string }[] | null;
  lists: { id: string; name: string }[] | null;
  /** Whether contacts can be picked for "Preview as". */
  canPreviewContacts: boolean;
}

/**
 * What personalizing can use: the contact fields and custom fields as variables, and tags and lists
 * for row rules. Each is loaded only when the person may see it.
 */
export function usePersonalizeData(): PersonalizeData {
  const { hasPermission } = useAuth();
  const canFields = hasPermission(AUDIENCE_PERMS.fieldView);
  const canTags = hasPermission(AUDIENCE_PERMS.tagView);
  const canLists = hasPermission(AUDIENCE_PERMS.listView);
  const fields = useApiQuery(canFields ? 'personalize:fields' : null, (s) => fieldsApi.list(s));
  const tags = useApiQuery(canTags ? 'personalize:tags' : null, (s) => tagsApi.list(s));
  const lists = useApiQuery(canLists ? 'personalize:lists' : null, (s) => listsApi.all(false, s));

  return useMemo(() => {
    const variables = [...STANDARD_VARIABLES, ...(fields.data ?? []).map(customVariable)];
    return {
      variables,
      known: new Set(variables.map((v) => v.key)),
      customFieldsKnown: Boolean(fields.data),
      tags: tags.data ? tags.data.map((t) => ({ id: t.id, name: t.name })) : null,
      lists: lists.data ?? null,
      canPreviewContacts: hasPermission(AUDIENCE_PERMS.contactView),
    };
  }, [fields.data, tags.data, lists.data, hasPermission]);
}
