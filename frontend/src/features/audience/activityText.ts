import { humanize } from '@/shared/ui/format';
import { changedFieldLabel, type ActivityItem, type CustomField } from './api';

/** One line for an activity entry, including opens and clicks of campaign emails (T-02). */
export function activityText(a: ActivityItem, fields: CustomField[]): string {
  const d = a.details;
  const list = (v: unknown) => (Array.isArray(v) ? v.map(String) : []);
  switch (a.type) {
    case 'CREATED':
      return 'Contact added';
    case 'UPDATED':
      return `Changed ${list(d.fields)
        .map((f) => changedFieldLabel(f, fields))
        .join(', ')}`;
    case 'STATUS_CHANGED':
      return `${humanize(String(d.to))} (was ${humanize(String(d.from)).toLowerCase()}): ${String(d.reason ?? '')}`;
    case 'TAGGED':
      return `Tagged ${list(d.tags).join(', ')}`;
    case 'UNTAGGED':
      return `Tag removed: ${list(d.tags).join(', ')}`;
    case 'OWNER_CHANGED':
      return `Given to ${String(d.to)}`;
    case 'DELETED':
      return 'Contact deleted';
    case 'RESTORED':
      return 'Contact restored';
    case 'ADDED_TO_LIST':
      return `Added to the list ${String(d.list)}`;
    case 'REMOVED_FROM_LIST':
      return `Taken off the list ${String(d.list)}`;
    case 'MOVED_BETWEEN_LISTS':
      return `Moved from the list ${String(d.from)} to ${String(d.to)}`;
    case 'ADDED_TO_GROUP':
      return Array.isArray(d.lists)
        ? `Added to the group ${String(d.group)} from the lists ${d.lists.map(String).join(', ')}`
        : `Added to the group ${String(d.group)}`;
    case 'REMOVED_FROM_GROUP':
      return `Taken out of the group ${String(d.group)}`;
    case 'MOVED_BETWEEN_GROUPS':
      return `Moved from the group ${String(d.from)} to ${String(d.to)}`;
    case 'EMAIL_OPENED':
      return `Opened ${campaignOf(d)}${where(d)}`;
    case 'EMAIL_CLICKED':
      return `Clicked ${String(d.url ?? 'a link')} in ${campaignOf(d)}${where(d)}`;
    case 'EMAIL_REPLIED':
      return d.subject
        ? `Replied to ${campaignOf(d)}: "${String(d.subject)}"`
        : `Replied to ${campaignOf(d)}`;
    default:
      return humanize(a.type);
  }
}

const campaignOf = (d: Record<string, unknown>) =>
  d.campaignName ? `the campaign ${String(d.campaignName)}` : 'a campaign email';

/** ", on a phone in IN" style detail, when known. */
function where(d: Record<string, unknown>): string {
  const device =
    d.device === 'Mobile'
      ? 'on a phone'
      : d.device === 'Tablet'
        ? 'on a tablet'
        : d.device === 'Desktop'
          ? 'on a computer'
          : null;
  const parts = [device, d.country ? `in ${String(d.country)}` : null].filter(Boolean);
  return parts.length ? ` (${parts.join(', ')})` : '';
}

const contacts = (n: unknown) => {
  const count = Number(n ?? 0);
  return `${count.toLocaleString()} ${count === 1 ? 'contact' : 'contacts'}`;
};

/** One line for an entry of a list's timeline. */
export function listActivityText(a: ActivityItem): string {
  const d = a.details;
  switch (a.type) {
    case 'CREATED':
      return 'List created';
    case 'UPDATED':
      return `Changed ${(Array.isArray(d.fields) ? d.fields.map(String) : [])
        .map((f) => (f === 'name' ? 'name' : 'description'))
        .join(', ')}`;
    case 'CONTACTS_ADDED':
      return `Added ${contacts(d.count)}`;
    case 'CONTACTS_REMOVED':
      return `Took ${contacts(d.count)} off the list`;
    case 'CONTACTS_MOVED_OUT':
      return `Moved ${contacts(d.count)} to ${String(d.to)}`;
    case 'CONTACTS_MOVED_IN':
      return `Moved ${contacts(d.count)} here from ${String(d.from)}`;
    case 'DELETED':
      return 'List deleted';
    case 'RESTORED':
      return 'List restored';
    default:
      return humanize(a.type);
  }
}

const GROUP_FIELDS: Record<string, string> = {
  name: 'name',
  description: 'description',
  category: 'category',
  color: 'colour',
  status: 'status',
};

/** One line for an entry of a group's timeline. */
export function groupActivityText(a: ActivityItem): string {
  const d = a.details;
  switch (a.type) {
    case 'CREATED':
      return d.copiedFrom
        ? `Group created as a copy of ${String(d.copiedFrom)}, with ${contacts(d.count)}`
        : 'Group created';
    case 'UPDATED':
      return `Changed ${(Array.isArray(d.fields) ? d.fields.map(String) : [])
        .map((f) => GROUP_FIELDS[f] ?? f)
        .join(', ')}`;
    case 'CONTACTS_ADDED':
      return Array.isArray(d.lists)
        ? `Added ${contacts(d.count)} from the lists ${d.lists.map(String).join(', ')}`
        : `Added ${contacts(d.count)}`;
    case 'CONTACTS_REMOVED':
      return `Took ${contacts(d.count)} out of the group`;
    case 'CONTACTS_MOVED_OUT':
      return `Moved ${contacts(d.count)} to ${String(d.to)}`;
    case 'CONTACTS_MOVED_IN':
      return `Moved ${contacts(d.count)} here from ${String(d.from)}`;
    case 'DELETED':
      return 'Group deleted';
    case 'RESTORED':
      return 'Group restored';
    default:
      return humanize(a.type);
  }
}

const SEGMENT_FIELDS: Record<string, string> = {
  name: 'name',
  description: 'description',
  kind: 'type',
  definition: 'conditions',
};

/** One line for an entry of a segment's timeline. */
export function segmentActivityText(a: ActivityItem): string {
  const d = a.details;
  switch (a.type) {
    case 'CREATED':
      return d.copiedFrom
        ? `Segment created as a copy of ${String(d.copiedFrom)}`
        : 'Segment created';
    case 'UPDATED':
      return `Changed ${(Array.isArray(d.fields) ? d.fields.map(String) : [])
        .map((f) => SEGMENT_FIELDS[f] ?? f)
        .join(', ')}`;
    case 'SNAPSHOT_TAKEN':
      return `Contacts worked out again: ${contacts(d.count)}`;
    default:
      return humanize(a.type);
  }
}
