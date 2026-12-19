import { useSearchParams } from 'react-router-dom';
import type { Period } from './reportApi';
import { presetPeriod, type Preset } from './reportPeriods';

const PRESET_VALUES: Preset[] = ['7', '30', '90', 'month', 'custom'];
const DAY = /^\d{4}-\d{2}-\d{2}$/;

/** The report period kept in the address (so a report can be shared): last 30 days by default. */
export function usePeriodParams() {
  const [params, setParams] = useSearchParams();
  const asked = params.get('period') as Preset | null;
  const from = params.get('from') ?? '';
  const to = params.get('to') ?? '';
  let preset: Preset = asked && PRESET_VALUES.includes(asked) ? asked : '30';
  let period: Period;
  if (preset === 'custom' && DAY.test(from) && DAY.test(to)) period = { from, to };
  else {
    if (preset === 'custom') preset = '30';
    period = presetPeriod(preset as Exclude<Preset, 'custom'>);
  }

  function setPeriod(nextPreset: Preset, next: Period) {
    const p = new URLSearchParams(params);
    p.set('period', nextPreset);
    if (nextPreset === 'custom') {
      p.set('from', next.from);
      p.set('to', next.to);
    } else {
      p.delete('from');
      p.delete('to');
    }
    setParams(p, { replace: true });
  }

  return { preset, period, setPeriod };
}
