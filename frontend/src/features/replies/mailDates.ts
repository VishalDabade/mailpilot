/** Dates in the Replies page's lists, as mail programs show them. */

/** "Today", "Yesterday", "Earlier this week" or "Older", as mail programs group their lists. */
export function dayGroup(iso: string, now = new Date()): string {
  const day = new Date(iso);
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const t = day.getTime();
  if (t >= start) return 'Today';
  if (t >= start - 86_400_000) return 'Yesterday';
  if (t >= start - 6 * 86_400_000) return 'Earlier this week';
  return 'Older';
}

/** The time for today's messages, else the date. */
export function when(iso: string): string {
  const d = new Date(iso);
  const today = new Date();
  if (d.toDateString() === today.toDateString())
    return d.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  return d.toLocaleDateString(undefined, { day: 'numeric', month: 'short' });
}
