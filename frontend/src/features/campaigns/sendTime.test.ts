import { describe, expect, it } from 'vitest';
import { describeInZone, instantToZoned, zonedToInstant } from './sendTime';

describe('send time in a time zone', () => {
  it('turns a wall-clock time into an instant and back', () => {
    expect(zonedToInstant('2026-12-24', '09:30', 'Asia/Kolkata')).toBe('2026-12-24T04:00:00.000Z');
    expect(zonedToInstant('2026-07-01', '09:00', 'America/New_York')).toBe(
      '2026-07-01T13:00:00.000Z',
    );
    expect(zonedToInstant('2026-01-15', '09:00', 'America/New_York')).toBe(
      '2026-01-15T14:00:00.000Z',
    );
    expect(instantToZoned('2026-12-24T04:00:00.000Z', 'Asia/Kolkata')).toEqual({
      date: '2026-12-24',
      time: '09:30',
    });
    expect(describeInZone('2026-12-24T04:00:00.000Z', 'Asia/Kolkata')).toContain('(Asia/Kolkata)');
  });
});
