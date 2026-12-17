import { useCallback } from 'react';
import { ActivityTimeline } from './ActivityTimeline';
import { activityText } from './activityText';
import { contactsApi, type ActivityItem, type CustomField } from './api';

/** The contact's timeline, newest first, with "Show older". */
export function ContactActivity({
  contactId,
  fields,
  version,
}: {
  contactId: string;
  fields: CustomField[];
  /** Changes when the contact changed, so the timeline reloads. */
  version: number;
}) {
  const load = useCallback(
    (before?: string, signal?: AbortSignal) => contactsApi.activity(contactId, before, signal),
    [contactId],
  );
  const describe = useCallback((a: ActivityItem) => activityText(a, fields), [fields]);
  return (
    <ActivityTimeline
      load={load}
      describe={describe}
      version={version}
      note="Emails sent, opened and clicked, bounces and automation steps appear here once sending is built."
    />
  );
}
