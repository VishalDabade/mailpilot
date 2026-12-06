import { describe, expect, it, vi } from 'vitest';
import { api, ApiError, setAccessTokenProvider, setWorkspaceProvider } from './client';

function jsonResponse(status: number, body: unknown, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });
}

describe('api client', () => {
  it('returns the envelope data and meta', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      jsonResponse(200, { data: [{ id: 1 }], meta: { page: 0, totalElements: 1 }, traceId: 't1' }),
    );
    const result = await api.get<{ id: number }[]>('/api/v1/x', { query: { page: 0, empty: '' } });
    expect(result.data).toEqual([{ id: 1 }]);
    expect(result.meta?.totalElements).toBe(1);
    expect(vi.mocked(fetch).mock.calls[0]?.[0]).toBe('/api/v1/x?page=0');
  });

  it('maps the error envelope to ApiError with field details', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      jsonResponse(400, {
        error: { code: 'VALIDATION_FAILED', message: 'Some fields are not valid.', details: [{ field: 'message', message: 'Enter a message.' }] },
        traceId: 'abc',
      }),
    );
    const error = await api.post('/api/v1/x', { message: '' }).catch((e: ApiError) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ kind: 'validation', status: 400, code: 'VALIDATION_FAILED', traceId: 'abc' });
    expect((error as ApiError).details[0]?.field).toBe('message');
  });

  it.each([
    [401, 'unauthorized'],
    [403, 'forbidden'],
    [404, 'notFound'],
    [409, 'conflict'],
    [422, 'businessRule'],
    [429, 'rateLimited'],
    [503, 'unavailable'],
    [500, 'server'],
  ])('maps HTTP %i to kind %s', async (status, kind) => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(jsonResponse(status, { error: { code: 'X', message: 'm' } }));
    await expect(api.delete('/api/v1/x')).rejects.toMatchObject({ kind, status });
  });

  it('reports network failures', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'));
    await expect(api.put('/api/v1/x', {})).rejects.toMatchObject({ kind: 'network' });
  });

  it('sends the token and workspace but never identity headers', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(jsonResponse(200, { data: null }));
    setAccessTokenProvider(async () => 'tok');
    setWorkspaceProvider(() => 'ws-1');
    try {
      await api.post('/api/v1/x', { a: 1 });
    } finally {
      setAccessTokenProvider(async () => null);
      setWorkspaceProvider(() => null);
    }
    const headers = fetchMock.mock.calls[0]?.[1]?.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer tok');
    expect(headers['X-Workspace-Id']).toBe('ws-1');
    expect(headers).not.toHaveProperty('X-Tenant-Id');
    expect(headers).not.toHaveProperty('X-User-Id');
  });

  it('shares identical GETs in flight', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => jsonResponse(200, { data: 1 }));
    const [a, b] = await Promise.all([api.get('/api/v1/same'), api.get('/api/v1/same')]);
    expect(a.data).toBe(1);
    expect(b.data).toBe(1);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
