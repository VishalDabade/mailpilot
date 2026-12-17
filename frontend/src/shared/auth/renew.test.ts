import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, onUnauthorized } from '@/shared/api/client';
import { fakeJwt, signIn, MANAGER_CLAIMS } from '@/test/tokens';
import { renewSession, setFrameRunner } from './renew';
import { getSession, peekSession, setSession } from './session';

const state = (url: string) => new URL(url).searchParams.get('state') ?? '';
const frames: URL[] = [];
const answers = (extra: Record<string, string>) =>
  setFrameRunner((url) => {
    frames.push(new URL(url));
    return Promise.resolve(new URLSearchParams({ state: state(url), ...extra }));
  });

/** Token endpoint answers with a new token; API calls answer what `apiStatus` says, in order. */
function server(claims: Record<string, unknown>, apiStatuses: number[] = []) {
  const bearers: string[] = [];
  vi.spyOn(globalThis, 'fetch').mockImplementation((input, init) => {
    if (String(input).endsWith('/oauth2/token')) {
      const body = { access_token: fakeJwt({ ...claims, n: 'new' }), expires_in: 900 };
      return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }));
    }
    bearers.push((init?.headers as Record<string, string>).Authorization ?? '');
    const status = apiStatuses.shift() ?? 200;
    return Promise.resolve(new Response('{"data":1}', { status }));
  });
  return bearers;
}

const expireIn = (ms: number) => {
  const s = peekSession();
  if (s) setSession({ ...s, expiresAt: Date.now() + ms });
};

beforeEach(() => {
  frames.length = 0;
  signIn(MANAGER_CLAIMS);
});
afterEach(() => {
  vi.restoreAllMocks();
  setSession(null);
  answers({ error: 'login_required' });
});

describe('silent renewal', () => {
  it('renews an expired token before a request, once for parallel requests', async () => {
    answers({ code: 'c1' });
    const bearers = server(MANAGER_CLAIMS);
    const old = peekSession()?.accessToken;
    expireIn(-1000);
    await Promise.all([api.get('/api/v1/a'), api.get('/api/v1/b')]);

    expect(frames).toHaveLength(1);
    expect(frames[0]?.searchParams.get('prompt')).toBe('none');
    expect(frames[0]?.searchParams.get('code_challenge_method')).toBe('S256');
    expect(bearers).toHaveLength(2);
    expect(bearers[0]).not.toContain(old);
    expect(getSession()).not.toBeNull();
    expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toContain(
      peekSession()?.accessToken,
    );
  });

  it('sends a refused request again after renewing, and only once', async () => {
    answers({ code: 'c1' });
    const bearers = server(MANAGER_CLAIMS, [401, 200]);
    await expect(api.post('/api/v1/a', {})).resolves.toMatchObject({ data: 1 });
    expect(bearers).toHaveLength(2);

    vi.restoreAllMocks();
    const again = server(MANAGER_CLAIMS, [401, 401]);
    await expect(api.get('/api/v1/a')).rejects.toMatchObject({ kind: 'unauthorized' });
    expect(again).toHaveLength(2);
  });

  it('asks to sign in again when the sign-in session is over', async () => {
    answers({ error: 'login_required' });
    const bearers = server(MANAGER_CLAIMS);
    const listener = vi.fn();
    const off = onUnauthorized(listener);
    expireIn(-1000);
    await expect(api.get('/api/v1/a')).rejects.toMatchObject({ kind: 'unauthorized' });
    off();
    expect(listener).toHaveBeenCalled();
    expect(bearers).toHaveLength(0);
  });

  it('uses a token that still works when renewal fails for a moment', async () => {
    setFrameRunner(() => Promise.resolve(new URLSearchParams({ state: 'someone-elses' })));
    const bearers = server(MANAGER_CLAIMS);
    expireIn(60_000);
    await api.get('/api/v1/a');
    expect(bearers).toHaveLength(1);

    expireIn(-1000);
    await expect(api.get('/api/v1/a')).rejects.toMatchObject({ kind: 'network' });
  });

  it('never swaps in another person, nor brings back a signed-out session', async () => {
    answers({ code: 'c1' });
    server({ ...MANAGER_CLAIMS, sub: 'somebody-else' });
    const before = peekSession();
    await expect(renewSession()).rejects.toMatchObject({ kind: 'signedOut' });
    expect(peekSession()).toBe(before);

    vi.restoreAllMocks();
    server(MANAGER_CLAIMS);
    const renewal = renewSession();
    setSession(null);
    await expect(renewal).rejects.toMatchObject({ kind: 'signedOut' });
    expect(peekSession()).toBeNull();
  });
});
