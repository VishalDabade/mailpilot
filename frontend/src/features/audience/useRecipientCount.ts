import { useApiQuery, type QueryState } from '@/shared/api/useApiQuery';
import {
  hasChoice,
  recipientsApi,
  type RecipientCount,
  type RecipientSelection,
} from './recipientApi';

/** How many an email to the selection reaches and why the others are left out; nothing while none is chosen. */
export function useRecipientCount(selection: RecipientSelection): QueryState<RecipientCount> {
  return useApiQuery(
    hasChoice(selection) ? `recipients:count:${JSON.stringify(selection)}` : null,
    (signal) => recipientsApi.count(selection, signal),
  );
}
