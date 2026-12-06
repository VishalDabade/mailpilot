import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { SystemStatusPage } from './SystemStatusPage';

function respond(status: number, body: unknown) {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }),
  );
}

describe('SystemStatusPage', () => {
  it('shows connected when the ping succeeds', async () => {
    respond(200, { data: { status: 'ok' } });
    render(<SystemStatusPage />);
    expect(await screen.findByText('Connected')).toBeInTheDocument();
  });

  it('shows the error with trace id when the gateway reports an outage', async () => {
    respond(503, {
      error: { code: 'SERVICE_UNAVAILABLE', message: 'The service is temporarily unavailable. Try again shortly.' },
      traceId: 'trace-123',
    });
    render(<SystemStatusPage />);
    expect(await screen.findByText('The API is not reachable')).toBeInTheDocument();
    expect(screen.getByText(/trace id trace-123/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument();
  });
});
