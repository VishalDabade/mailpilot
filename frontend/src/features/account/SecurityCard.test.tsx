import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { SecurityCard } from './SecurityCard';

function respond(status: unknown) {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(JSON.stringify({ data: status }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
  );
  render(
    <AntApp>
      <SecurityCard />
    </AntApp>,
  );
}

describe('SecurityCard', () => {
  it('offers setup when two-step sign-in is off', async () => {
    respond({ enabled: false, required: false, enabledAt: null, recoveryCodesLeft: 0 });
    expect(await screen.findByText('Set up')).toBeInTheDocument();
    expect(screen.queryByText('Turn off')).not.toBeInTheDocument();
  });

  it('cannot be turned off when required, and warns about few recovery codes', async () => {
    respond({ enabled: true, required: true, enabledAt: '2026-12-01T10:00:00Z', recoveryCodesLeft: 2 });
    expect(await screen.findByText('Required for your account')).toBeInTheDocument();
    expect(screen.getByText('New recovery codes')).toBeInTheDocument();
    expect(screen.queryByText('Turn off')).not.toBeInTheDocument();
    expect(screen.getByText(/running out of recovery codes/)).toBeInTheDocument();
  });
});
