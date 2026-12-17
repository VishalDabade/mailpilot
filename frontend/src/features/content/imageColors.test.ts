import { describe, expect, it } from 'vitest';
import { colorTargets, dominantColors, mergeColors, toHex } from './imageColors';

function pixels(...runs: [number, number, number, number, number][]): Uint8ClampedArray {
  const out: number[] = [];
  for (const [r, g, b, a, count] of runs) for (let i = 0; i < count; i++) out.push(r, g, b, a);
  return new Uint8ClampedArray(out);
}

describe('image colors', () => {
  it('finds the main colors, most common first, ignoring see-through pixels', () => {
    const data = pixels(
      [22, 119, 255, 255, 50], // brand blue
      [24, 121, 250, 255, 10], // the same blue, slightly off
      [245, 158, 11, 255, 30], // orange
      [0, 0, 0, 0, 500], // transparent background
      [90, 120, 100, 255, 1], // one blended edge pixel: not a color of its own
    );
    const colors = dominantColors(data);
    expect(colors).toHaveLength(2);
    expect(colors[0]).toMatch(/^#1[67]7[78]f[ef]$/);
    expect(colors[1]).toBe('#f59e0b');
  });

  it('merges lists without colors that look the same', () => {
    expect(
      mergeColors([
        ['#1677ff', '#ffffff'],
        ['#1678fe', '#000000'],
      ]),
    ).toEqual(['#1677ff', '#ffffff', '#000000']);
    expect(toHex([255, 0, 128])).toBe('#ff0080');
  });

  it('knows what a color can be used for on each part', () => {
    expect(colorTargets('mj-button').map((t) => t.label)).toEqual([
      'Button color',
      'Button text color',
    ]);
    expect(colorTargets('mj-section')[0]?.attribute).toBe('background-color');
    expect(colorTargets(null)).toEqual([]);
  });
});
