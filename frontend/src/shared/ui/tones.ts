/** Tones that only decorate become the brand blue; the others (red, orange, gold, gray…) carry a meaning. */
const DECORATIVE = new Set(['blue', 'geekblue', 'purple', 'cyan', 'magenta', 'green', 'lime']);

/** The colour an icon tile is drawn in: an Ant Design colour name. */
export function brandTone(tone: string): string {
  return DECORATIVE.has(tone) ? 'blue' : tone;
}

/** No green in the app: colours saved earlier as green or lime are shown in blue. */
const NO_GREEN: Record<string, string> = { green: 'blue', lime: 'geekblue', success: 'blue' };

/** A tag colour chosen by a person (for a tag or group), as it is shown; 'default' is no colour. */
export function tagColor(color: string | null | undefined): string | undefined {
  if (!color || color === 'default') return undefined;
  return NO_GREEN[color] ?? color;
}
