import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { deviceName } from './deviceName';
import { SessionsCard } from './SessionsCard';

const CHROME_WINDOWS =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36';
const SAFARI_IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1';

function respond(sessions: unknown) {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(JSON.stringify({ data: sessions }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
  );
  render(
    <AntApp>
      <SessionsCard />
    </AntApp>,
  );
}

describe('SessionsCard', () => {
  it('names devices in plain words', () => {
    expect(deviceName(CHROME_WINDOWS)).toBe('Chrome on Windows');
    expect(deviceName(SAFARI_IPHONE)).toBe('Safari on iOS');
    expect(deviceName(null)).toBe('Unknown device');
  });

  it('marks this browser and offers sign-out only for the others', async () => {
    respond([
      { id: 's1', ip: '10.0.0.1', userAgent: CHROME_WINDOWS, signedInAt: '2026-12-06T08:00:00Z', lastSeenAt: '2026-12-06T09:00:00Z', current: true },
      { id: 's2', ip: '10.0.0.2', userAgent: SAFARI_IPHONE, signedInAt: '2026-12-05T08:00:00Z', lastSeenAt: '2026-12-05T09:00:00Z', current: false },
    ]);
    expect(await screen.findByText('This browser')).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Sign out' })).toHaveLength(1);
    expect(screen.getByRole('button', { name: 'Sign out all others' })).toBeInTheDocument();
  });

  it('has nothing to sign out when this is the only session', async () => {
    respond([
      { id: 's1', ip: null, userAgent: CHROME_WINDOWS, signedInAt: '2026-12-06T08:00:00Z', lastSeenAt: '2026-12-06T09:00:00Z', current: true },
    ]);
    expect(await screen.findByText('This browser')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Sign out/ })).not.toBeInTheDocument();
  });
});
