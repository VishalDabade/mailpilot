/** Tones that only decorate become the brand green; the others (red, orange, gold, gray…) carry a meaning. */
const DECORATIVE = new Set(['blue', 'geekblue', 'purple', 'cyan', 'magenta']);

/** The colour an icon tile is drawn in: an Ant Design colour name. */
export function brandTone(tone: string): string {
  return DECORATIVE.has(tone) ? 'green' : tone;
}
