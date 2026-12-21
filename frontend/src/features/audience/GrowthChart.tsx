import { Flex, Segmented, Table, Typography, theme } from 'antd';
import { useEffect, useRef, useState } from 'react';
import type { GrowthPoint } from './recipientApi';

/** Series colours added green, taken out blue (not red or orange, which look like green to some people). */
const SERIES = {
  light: { added: '#15803d', removed: '#2563eb' },
  dark: { added: '#4ade80', removed: '#338ced' },
};
const HEIGHT = 200;
const PAD = { top: 12, right: 8, bottom: 26, left: 44 };
const MAX_BAR = 24;
const GAP = 2;
const RADIUS = 4;

function isDark(hex: string): boolean {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex);
  if (!m?.[1]) return false;
  const n = parseInt(m[1], 16);
  const lum = (0.299 * ((n >> 16) & 255) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255)) / 255;
  return lum < 0.5;
}

/** "15 Dec" (UTC day). */
function dayLabel(iso: string): string {
  return new Date(`${iso}T00:00:00Z`).toLocaleDateString(undefined, {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

function periodLabel(p: GrowthPoint, weekly: boolean): string {
  return weekly ? `Week of ${dayLabel(p.start)}` : dayLabel(p.start);
}

/** A bar from the baseline, square there and rounded at its data end. */
function barPath(x: number, w: number, base: number, end: number): string {
  const h = Math.abs(base - end);
  const r = Math.min(RADIUS, w / 2, h);
  if (end < base) {
    return `M${x},${base}V${end + r}Q${x},${end} ${x + r},${end}H${x + w - r}Q${x + w},${end} ${x + w},${end + r}V${base}Z`;
  }
  return `M${x},${base}V${end - r}Q${x},${end} ${x + r},${end}H${x + w - r}Q${x + w},${end} ${x + w},${end - r}V${base}Z`;
}

function useWidth<T extends HTMLElement>(fallback: number) {
  const ref = useRef<T>(null);
  const [width, setWidth] = useState(fallback);
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof ResizeObserver === 'undefined') return undefined;
    const ro = new ResizeObserver(([entry]) => {
      if (entry) setWidth(Math.max(240, Math.floor(entry.contentRect.width)));
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return { ref, width };
}

/** Contacts added (up) and taken out (down) per day or week, with a hover tooltip and a table view. */
export function GrowthChart({ points, weekly }: { points: GrowthPoint[]; weekly: boolean }) {
  const { token } = theme.useToken();
  const colors = isDark(token.colorBgContainer) ? SERIES.dark : SERIES.light;
  const [view, setView] = useState<'chart' | 'table'>('chart');
  const [hover, setHover] = useState<number | null>(null);
  const { ref, width } = useWidth<HTMLDivElement>(720);
  const added = points.reduce((s, p) => s + p.added, 0);
  const removed = points.reduce((s, p) => s + p.removed, 0);

  const maxUp = Math.max(0, ...points.map((p) => p.added));
  const maxDown = Math.max(0, ...points.map((p) => p.removed));
  const span = Math.max(1, maxUp + maxDown);
  const plotH = HEIGHT - PAD.top - PAD.bottom;
  const plotW = width - PAD.left - PAD.right;
  const base = PAD.top + (maxUp + maxDown === 0 ? plotH : (plotH * maxUp) / span);
  const y = (v: number) => base - (plotH * v) / span;
  const band = plotW / Math.max(1, points.length);
  const barW = Math.max(1, Math.min(MAX_BAR, band - GAP));
  const xOf = (i: number) => PAD.left + i * band + (band - barW) / 2;
  // first, middle and last day; with two days the middle is the first, so each label is drawn once
  const ticks = [...new Set([0, Math.floor((points.length - 1) / 2), points.length - 1])].filter(
    (i) => i >= 0,
  );
  const hovered = hover === null ? undefined : points[hover];

  return (
    <div>
      <Flex justify="space-between" align="center" wrap gap={8} style={{ marginBottom: 8 }}>
        <Flex gap={16} wrap role="list" aria-label="Legend">
          {(
            [
              ['added', 'Added', added],
              ['removed', 'Taken out', removed],
            ] as const
          ).map(([key, label, total]) => (
            <Flex key={key} align="center" gap={6} role="listitem">
              <span
                aria-hidden
                style={{
                  width: 10,
                  height: 10,
                  borderRadius: 2,
                  background: colors[key],
                  display: 'inline-block',
                }}
              />
              <Typography.Text>
                {label} <span className="tabular">{total.toLocaleString()}</span>
              </Typography.Text>
            </Flex>
          ))}
        </Flex>
        <Segmented
          size="small"
          value={view}
          onChange={(v) => setView(v as 'chart' | 'table')}
          options={[
            { value: 'chart', label: 'Chart' },
            { value: 'table', label: 'Table' },
          ]}
        />
      </Flex>
      {view === 'table' ? (
        <Table<GrowthPoint>
          rowKey="start"
          size="small"
          dataSource={[...points].reverse()}
          pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
          columns={[
            {
              title: weekly ? 'Week' : 'Day',
              key: 'start',
              render: (_, p) => periodLabel(p, weekly),
            },
            {
              title: 'Added',
              dataIndex: 'added',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
            {
              title: 'Taken out',
              dataIndex: 'removed',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
          ]}
        />
      ) : (
        <div ref={ref} style={{ position: 'relative' }} onMouseLeave={() => setHover(null)}>
          <svg
            width={width}
            height={HEIGHT}
            role="img"
            aria-label={`Contacts added and taken out per ${weekly ? 'week' : 'day'}: ${added} added, ${removed} taken out`}
            style={{ display: 'block' }}
          >
            {hover !== null && (
              <rect
                x={PAD.left + hover * band}
                y={PAD.top}
                width={band}
                height={plotH}
                fill={token.colorFillTertiary}
              />
            )}
            {maxUp > 0 && (
              <>
                <line
                  x1={PAD.left}
                  x2={width - PAD.right}
                  y1={y(maxUp)}
                  y2={y(maxUp)}
                  stroke={token.colorBorderSecondary}
                />
                <text
                  x={PAD.left - 6}
                  y={y(maxUp)}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={11}
                  fill={token.colorTextSecondary}
                >
                  +{maxUp.toLocaleString()}
                </text>
              </>
            )}
            {maxDown > 0 && (
              <>
                <line
                  x1={PAD.left}
                  x2={width - PAD.right}
                  y1={y(-maxDown)}
                  y2={y(-maxDown)}
                  stroke={token.colorBorderSecondary}
                />
                <text
                  x={PAD.left - 6}
                  y={y(-maxDown)}
                  textAnchor="end"
                  dominantBaseline="middle"
                  fontSize={11}
                  fill={token.colorTextSecondary}
                >
                  −{maxDown.toLocaleString()}
                </text>
              </>
            )}
            {points.map((p, i) => (
              <g key={p.start}>
                {p.added > 0 && (
                  <path d={barPath(xOf(i), barW, base, y(p.added))} fill={colors.added} />
                )}
                {p.removed > 0 && (
                  <path d={barPath(xOf(i), barW, base, y(-p.removed))} fill={colors.removed} />
                )}
              </g>
            ))}
            <line
              x1={PAD.left}
              x2={width - PAD.right}
              y1={base}
              y2={base}
              stroke={token.colorTextQuaternary}
            />
            <text
              x={PAD.left - 6}
              y={base}
              textAnchor="end"
              dominantBaseline="middle"
              fontSize={11}
              fill={token.colorTextSecondary}
            >
              0
            </text>
            {ticks.map((i) => {
              const p = points[i];
              if (!p) return null;
              return (
                <text
                  key={i}
                  x={PAD.left + i * band + band / 2}
                  y={HEIGHT - 8}
                  textAnchor={i === 0 ? 'start' : i === points.length - 1 ? 'end' : 'middle'}
                  fontSize={11}
                  fill={token.colorTextSecondary}
                >
                  {dayLabel(p.start)}
                </text>
              );
            })}
            {points.map((p, i) => (
              <rect
                key={`hit-${p.start}`}
                x={PAD.left + i * band}
                y={PAD.top}
                width={band}
                height={plotH}
                fill="transparent"
                onMouseEnter={() => setHover(i)}
              />
            ))}
          </svg>
          {hovered && hover !== null && (
            <div
              role="tooltip"
              style={{
                position: 'absolute',
                top: 0,
                left: Math.min(width - 170, Math.max(0, PAD.left + hover * band + band + 8)),
                width: 160,
                padding: '6px 10px',
                background: token.colorBgElevated,
                boxShadow: token.boxShadowSecondary,
                borderRadius: token.borderRadius,
                pointerEvents: 'none',
                fontSize: 13,
              }}
            >
              <Typography.Text strong>{periodLabel(hovered, weekly)}</Typography.Text>
              <Flex justify="space-between">
                <span>Added</span>
                <span className="tabular">{hovered.added.toLocaleString()}</span>
              </Flex>
              <Flex justify="space-between">
                <span>Taken out</span>
                <span className="tabular">{hovered.removed.toLocaleString()}</span>
              </Flex>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
