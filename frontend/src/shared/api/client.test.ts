import { afterEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { signIn } from '@/test/tokens';
import { api, ApiError, onUnauthorized } from './client';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

async function failure(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise;
  } catch (e) {
    if (e instanceof ApiError) return e;
    throw e;
  }
  throw new Error('expected the request to fail');
}

describe('api client', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setSession(null);
  });

  it('sends the access token and returns the envelope', async () => {
    const session = signIn();
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValue(
        json({ data: [1], meta: { page: 0, size: 20, totalElements: 1, totalPages: 1 } }),
      );

    const result = await api.get<number[]>('/api/v1/lists', { query: { page: 0, q: '' } });

    expect(result.data).toEqual([1]);
    expect(result.meta?.totalElements).toBe(1);
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe('/api/v1/lists?page=0');
    expect((init?.headers as Record<string, string>).Authorization).toBe(
      `Bearer ${session.accessToken}`,
    );
  });

  it('shares identical GETs that are in flight', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockImplementation(async () => json({ data: 'x' }));
    await Promise.all([api.get('/api/v1/x'), api.get('/api/v1/x')]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it.each([
    [401, 'unauthorized'],
    [403, 'forbidden'],
    [404, 'notFound'],
    [409, 'conflict'],
    [422, 'validation'],
    [429, 'rateLimited'],
    [500, 'server'],
  ] as const)('maps HTTP %i to %s', async (status, kind) => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      json({ error: { code: 'X', message: 'from server' }, traceId: 't1' }, status),
    );
    const error = await failure(api.post('/api/v1/x', {}));
    expect(error.kind).toBe(kind);
    expect(error.traceId).toBe('t1');
  });

  it('keeps field errors from the backend for forms', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      json(
        {
          error: {
            code: 'VALIDATION_FAILED',
            message: 'Validation failed',
            details: [{ field: 'code', code: 'Pattern', message: 'must be lowercase' }],
          },
        },
        400,
      ),
    );
    const error = await failure(api.post('/api/v1/contacts', {}));
    expect(error.kind).toBe('validation');
    expect(error.details[0]?.field).toBe('code');
  });

  it('hides server error details from users', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      json({ error: { message: 'NPE at Foo.java:12' } }, 500),
    );
    const error = await failure(api.get('/api/v1/boom'));
    expect(error.message).not.toContain('Foo.java');
  });

  it('tells the app when the session is no longer accepted', async () => {
    const listener = vi.fn();
    const stop = onUnauthorized(listener);
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      json({ error: { code: 'INVALID_TOKEN' } }, 401),
    );
    await failure(api.get('/api/v1/me'));
    stop();
    expect(listener).toHaveBeenCalledOnce();
  });

  it('reports network failures, timeouts and cancellation separately', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'));
    expect((await failure(api.post('/api/v1/x'))).kind).toBe('network');

    vi.spyOn(globalThis, 'fetch').mockImplementation(
      (_url, init) =>
        new Promise((_resolve, reject) => {
          init?.signal?.addEventListener('abort', () =>
            reject(new DOMException('aborted', 'AbortError')),
          );
        }),
    );
    expect((await failure(api.post('/api/v1/x', undefined, { timeoutMs: 10 }))).kind).toBe(
      'timeout',
    );

    const controller = new AbortController();
    const pending = api.get('/api/v1/x', { signal: controller.signal });
    controller.abort();
    expect((await failure(pending)).kind).toBe('cancelled');
  });
});
