/** Report periods and chart colors (T-03). */
import dayjs from 'dayjs';
import type { Period } from './reportApi';

const DAY = 'YYYY-MM-DD';
export type Preset = '7' | '30' | '90' | 'month' | 'custom';

export const PRESETS: { value: Preset; label: string }[] = [
  { value: '7', label: 'Last 7 days' },
  { value: '30', label: 'Last 30 days' },
  { value: '90', label: 'Last 90 days' },
  { value: 'month', label: 'This month' },
  { value: 'custom', label: 'Custom' },
];

/** The days a preset covers, ending today. */
export function presetPeriod(preset: Exclude<Preset, 'custom'>, today = dayjs()): Period {
  const to = today.format(DAY);
  if (preset === 'month') return { from: today.startOf('month').format(DAY), to };
  return { from: today.subtract(Number(preset) - 1, 'day').format(DAY), to };
}

/**
 * Colors by job: a recessive neutral for the volume bars, then blue and amber for the lines (a pair
 * that stays apart for color-blind readers; bars and lines differ by shape too).
 */
export const SERIES_COLORS = { volume: '#c3c8d2', first: '#15803d', second: '#2563eb' };
