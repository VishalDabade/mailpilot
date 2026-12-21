import { afterEach, describe, expect, it, vi } from 'vitest';
import { fakeJwt, MANAGER_CLAIMS } from '@/test/tokens';
import { completeLogin, LoginError, safeReturnTo, startLogin } from './oidc';
import { codeChallenge, randomString } from './pkce';
import { getSession, setSession, userFromTokens, wasSignedIn } from './session';

describe('pkce', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('computes the RFC 7636 S256 example challenge', async () => {
    expect(await codeChallenge('dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk')).toBe(
      'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM',
    );
  });

  it('computes the RFC 7636 S256 challenge without crypto.subtle (plain HTTP)', async () => {
    vi.stubGlobal('crypto', {
      getRandomValues: globalThis.crypto.getRandomValues.bind(globalThis.crypto),
    });
    expect(await codeChallenge('dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk')).toBe(
      'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM',
    );
  });

  it('makes URL-safe verifiers of a valid length', () => {
    const v = randomString(48);
    expect(v).toMatch(/^[A-Za-z0-9_-]{43,128}$/);
    expect(randomString()).not.toBe(randomString());
  });
});

describe('session', () => {
  afterEach(() => setSession(null));

  it('reads the token claims, including non-ASCII names and OWN scopes', () => {
    const user = userFromTokens(
      fakeJwt({ ...MANAGER_CLAIMS, name: 'Zoë Ålund', email: 'zoe@example.com' }),
    );
    expect(user).toMatchObject({
      name: 'Zoë Ålund',
      email: 'zoe@example.com',
      roles: ['CAMPAIGN_MANAGER'],
      permissions: ['campaign.campaign.view', 'audience.contact.view'],
      permissionScopes: ['campaign.campaign.view@OWN'],
    });
  });

  it('treats an expired session as signed out but remembers a sign-in happened', () => {
    const accessToken = fakeJwt(MANAGER_CLAIMS);
    setSession({ accessToken, expiresAt: Date.now() - 1, user: userFromTokens(accessToken) });
    expect(getSession()).toBeNull();
    expect(wasSignedIn()).toBe(true);
  });

  it('never stores tokens in browser storage', () => {
    const accessToken = fakeJwt(MANAGER_CLAIMS);
    setSession({ accessToken, expiresAt: Date.now() + 60_000, user: userFromTokens(accessToken) });
    const stored = JSON.stringify({ ...sessionStorage }) + JSON.stringify({ ...localStorage });
    expect(stored).not.toContain(accessToken);
  });
});

describe('oidc', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    sessionStorage.clear();
    setSession(null);
  });

  it.each([
    ['/contacts?page=2', '/contacts?page=2'],
    ['//evil.example/x', '/'],
    ['/\\evil.example', '/'],
    ['https://evil.example', '/'],
    ['/auth/callback', '/'],
    [null, '/'],
  ])('only returns to paths inside the app: %s → %s', (input, expected) => {
    expect(safeReturnTo(input)).toBe(expected);
  });

  async function beginLogin(returnTo: string): Promise<URL> {
    const assign = vi.fn();
    vi.spyOn(window, 'location', 'get').mockReturnValue({ ...window.location, assign } as Location);
    await startLogin(returnTo);
    return new URL(assign.mock.calls[0]?.[0] as string);
  }

  it('sends the user to identity-service with PKCE and exchanges the code once', async () => {
    const authorize = await beginLogin('/system-status');
    expect(authorize.pathname).toBe('/oauth2/authorize');
    expect(authorize.searchParams.get('code_challenge_method')).toBe('S256');
    expect(authorize.searchParams.get('client_id')).toBe('mailpilot-web');
    const state = authorize.searchParams.get('state');

    const accessToken = fakeJwt(MANAGER_CLAIMS);
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValue(
        new Response(JSON.stringify({ access_token: accessToken, expires_in: 900 })),
      );

    const search = `?code=abc&state=${state}`;
    const [first, second] = await Promise.all([completeLogin(search), completeLogin(search)]);

    expect(first).toBe('/system-status');
    expect(second).toBe('/system-status');
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const body = fetchMock.mock.calls[0]?.[1]?.body as URLSearchParams;
    expect(body.get('code_verifier')).toMatch(/^[A-Za-z0-9_-]{43,128}$/);
    expect(getSession()?.user.name).toBe('Meera Iyer');
  });

  it('rejects a callback whose state does not match', async () => {
    await beginLogin('/');
    const fetchMock = vi.spyOn(globalThis, 'fetch');
    await expect(completeLogin('?code=other&state=forged')).rejects.toBeInstanceOf(LoginError);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('explains a cancelled sign-in', async () => {
    await expect(completeLogin('?error=access_denied&state=x')).rejects.toThrow(
      'Sign-in was cancelled.',
    );
  });
});
