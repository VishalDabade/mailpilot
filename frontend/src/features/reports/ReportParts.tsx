/**
 * Pieces the report pages share (T-03): the period picker, stat tiles and a daily chart drawn as plain
 * SVG (no chart library), with a hover tooltip and a table view.
 */
import { Card, DatePicker, Flex, Segmented, Table, Typography, theme } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { useMemo, useState, type ReactNode } from 'react';
import { formatDate } from '@/shared/ui/format';
import type { Period } from './reportApi';
import { PRESETS, presetPeriod, type Preset } from './reportPeriods';

const DAY = 'YYYY-MM-DD';

/** Presets in one row, and a date range for any other period (at most a year). */
export function PeriodControl({
  preset,
  period,
  onChange,
}: {
  preset: Preset;
  period: Period;
  onChange: (preset: Preset, period: Period) => void;
}) {
  const [picking, setPicking] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  return (
    <Flex gap={8} wrap align="center">
      <Segmented
        aria-label="Period"
        value={preset}
        options={PRESETS}
        onChange={(v) => {
          const next = v as Preset;
          onChange(next, next === 'custom' ? period : presetPeriod(next));
        }}
      />
      {preset === 'custom' && (
        <DatePicker.RangePicker
          aria-label="Dates"
          allowClear={false}
          value={[dayjs(period.from), dayjs(period.to)]}
          onCalendarChange={(range) => setPicking(range as [Dayjs | null, Dayjs | null])}
          onOpenChange={(open) => !open && setPicking(null)}
          disabledDate={(d: Dayjs) => {
            if (d.isAfter(dayjs(), 'day')) return true;
            const start = picking?.[0];
            return !!start && Math.abs(d.diff(start, 'day')) > 365;
          }}
          onChange={(range) => {
            const [from, to] = range ?? [];
            if (from && to) onChange('custom', { from: from.format(DAY), to: to.format(DAY) });
          }}
        />
      )}
    </Flex>
  );
}

/** One headline number with its label and an optional line under it. */
export function StatTile({
  label,
  value,
  note,
}: {
  label: string;
  value: string;
  note?: ReactNode;
}) {
  return (
    <Card size="small" style={{ minWidth: 150, flex: '1 1 150px' }}>
      <Typography.Text type="secondary">{label}</Typography.Text>
      <div style={{ fontSize: 24, fontWeight: 600, lineHeight: 1.3 }}>{value}</div>
      {note && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {note}
        </Typography.Text>
      )}
    </Card>
  );
}

export interface Series {
  key: string;
  label: string;
  color: string;
  /** Bars for the volume behind the lines (e.g. emails sent), lines for the rest. */
  kind: 'bar' | 'line';
  values: number[];
}

const W = 720;
const H = 240;
const PAD = { top: 12, right: 12, bottom: 28, left: 48 };

function niceMax(max: number): number {
  if (max <= 4) return 4;
  const step = 10 ** Math.floor(Math.log10(max));
  for (const m of [1, 2, 2.5, 5, 10]) if (m * step >= max) return m * step;
  return 10 * step;
}

/** A daily chart: one axis, a legend, a crosshair and tooltip on hover, and a table view. */
export function DailyChart({
  title,
  days,
  series,
}: {
  title: string;
  days: string[];
  series: Series[];
}) {
  const { token } = theme.useToken();
  const [view, setView] = useState<'chart' | 'table'>('chart');
  const [hover, setHover] = useState<number | null>(null);
  const max = useMemo(() => niceMax(Math.max(0, ...series.flatMap((s) => s.values))), [series]);
  const plotW = W - PAD.left - PAD.right;
  const plotH = H - PAD.top - PAD.bottom;
  const step = days.length ? plotW / days.length : plotW;
  const x = (i: number) => PAD.left + step * i + step / 2;
  const y = (v: number) => PAD.top + plotH - (v / max) * plotH;
  const ticks = [0, max / 4, max / 2, (max * 3) / 4, max];
  const bars = series.filter((s) => s.kind === 'bar');
  const barW = Math.max(1, Math.min(18, step - 2) / Math.max(1, bars.length));
  const labelEvery = Math.max(1, Math.ceil(days.length / 6));

  const table = (
    <Table
      size="small"
      rowKey="date"
      pagination={days.length > 31 ? { pageSize: 31 } : false}
      dataSource={days.map((d, i) => ({
        date: d,
        ...Object.fromEntries(series.map((s) => [s.key, s.values[i] ?? 0])),
      }))}
      columns={[
        { title: 'Day', dataIndex: 'date', render: (d: string) => formatDate(d) },
        ...series.map((s) => ({
          title: s.label,
          dataIndex: s.key,
          align: 'right' as const,
          render: (v: number) => v.toLocaleString(),
        })),
      ]}
    />
  );

  return (
    <Card
      title={title}
      extra={
        <Segmented
          size="small"
          aria-label={`${title} view`}
          value={view}
          onChange={(v) => setView(v as 'chart' | 'table')}
          options={[
            { value: 'chart', label: 'Chart' },
            { value: 'table', label: 'Table' },
          ]}
        />
      }
    >
      {view === 'table' ? (
        table
      ) : (
        <>
          {series.length > 1 && (
            <Flex gap={16} wrap style={{ marginBottom: 8 }} role="list" aria-label="Legend">
              {series.map((s) => (
                <Flex key={s.key} gap={6} align="center" role="listitem">
                  <svg width={14} height={10} aria-hidden>
                    {s.kind === 'bar' ? (
                      <rect width={14} height={10} rx={2} fill={s.color} />
                    ) : (
                      <line x1={0} x2={14} y1={5} y2={5} stroke={s.color} strokeWidth={2} />
                    )}
                  </svg>
                  <Typography.Text>{s.label}</Typography.Text>
                </Flex>
              ))}
            </Flex>
          )}
          <div style={{ position: 'relative' }}>
            <svg
              viewBox={`0 0 ${W} ${H}`}
              width="100%"
              role="img"
              aria-label={`${title}: ${series.map((s) => s.label).join(', ')} per day`}
              onMouseLeave={() => setHover(null)}
            >
              {ticks.map((t) => (
                <g key={t}>
                  <line
                    x1={PAD.left}
                    x2={W - PAD.right}
                    y1={y(t)}
                    y2={y(t)}
                    stroke={token.colorBorderSecondary}
                  />
                  <text
                    x={PAD.left - 6}
                    y={y(t) + 4}
                    textAnchor="end"
                    fontSize={11}
                    fill={token.colorTextSecondary}
                  >
                    {t.toLocaleString(undefined, { maximumFractionDigits: 1 })}
                  </text>
                </g>
              ))}
              {days.map((d, i) =>
                i % labelEvery === 0 || i === days.length - 1 ? (
                  <text
                    key={d}
                    x={x(i)}
                    y={H - 8}
                    textAnchor="middle"
                    fontSize={11}
                    fill={token.colorTextSecondary}
                  >
                    {dayjs(d).format('D MMM')}
                  </text>
                ) : null,
              )}
              {bars.map((s, b) =>
                s.values.map((v, i) =>
                  v > 0 ? (
                    <rect
                      key={`${s.key}-${days[i]}`}
                      x={x(i) - (barW * bars.length) / 2 + b * barW}
                      y={y(v)}
                      width={Math.max(1, barW - (bars.length > 1 ? 2 : 0))}
                      height={Math.max(0, PAD.top + plotH - y(v))}
                      rx={Math.min(4, barW / 2)}
                      fill={s.color}
                    />
                  ) : null,
                ),
              )}
              {hover !== null && (
                <line
                  x1={x(hover)}
                  x2={x(hover)}
                  y1={PAD.top}
                  y2={PAD.top + plotH}
                  stroke={token.colorTextTertiary}
                  strokeDasharray="3 3"
                />
              )}
              {series
                .filter((s) => s.kind === 'line')
                .map((s) => (
                  <g key={s.key}>
                    <polyline
                      fill="none"
                      stroke={s.color}
                      strokeWidth={2}
                      strokeLinejoin="round"
                      points={s.values.map((v, i) => `${x(i)},${y(v)}`).join(' ')}
                    />
                    {(days.length === 1 || hover !== null) && (
                      <circle
                        cx={x(hover ?? 0)}
                        cy={y(s.values[hover ?? 0] ?? 0)}
                        r={4}
                        fill={s.color}
                        stroke={token.colorBgContainer}
                        strokeWidth={2}
                      />
                    )}
                  </g>
                ))}
              {days.map((d, i) => (
                <rect
                  key={`hit-${d}`}
                  data-testid="chart-day"
                  x={PAD.left + step * i}
                  y={PAD.top}
                  width={step}
                  height={plotH}
                  fill="transparent"
                  onMouseEnter={() => setHover(i)}
                />
              ))}
            </svg>
            {hover !== null && days[hover] && (
              <div
                role="tooltip"
                style={{
                  position: 'absolute',
                  top: 8,
                  left: `${(x(hover) / W) * 100}%`,
                  transform:
                    x(hover) > W / 2 ? 'translateX(calc(-100% - 12px))' : 'translateX(12px)',
                  background: token.colorBgElevated,
                  boxShadow: token.boxShadowSecondary,
                  borderRadius: token.borderRadius,
                  padding: '6px 10px',
                  pointerEvents: 'none',
                  whiteSpace: 'nowrap',
                  fontSize: 12,
                }}
              >
                <div style={{ fontWeight: 600, marginBottom: 2 }}>{formatDate(days[hover])}</div>
                {series.map((s) => (
                  <Flex key={s.key} gap={6} align="center" justify="space-between">
                    <Flex gap={6} align="center">
                      <span
                        style={{
                          width: 8,
                          height: 8,
                          borderRadius: 2,
                          background: s.color,
                          display: 'inline-block',
                        }}
                      />
                      {s.label}
                    </Flex>
                    <strong>{(s.values[hover] ?? 0).toLocaleString()}</strong>
                  </Flex>
                ))}
              </div>
            )}
          </div>
        </>
      )}
    </Card>
  );
}
