/**
 * Keeps people signed in while they use the app. The access token lives 15 minutes; it is replaced
 * with authorization code + PKCE in a hidden frame (`prompt=none`), which works while the
 * identity-service session is alive (8 h idle, 30 days at most). The browser never holds a
 * long-lived refresh token (coding standards 9.1).
 */
import { config, silentRedirectUri } from '@/shared/config';
import { exchangeCode, LoginError } from './oidc';
import { codeChallenge, randomString } from './pkce';
import { peekSession, setSession, type Session } from './session';

/** `signedOut`: the person must sign in again. `unavailable`: it may work in a moment. */
export class RenewError extends Error {
  constructor(readonly kind: 'signedOut' | 'unavailable') {
    super(kind);
  }
}

/** Renew when the token has less than this left. */
export const RENEW_BEFORE_MS = 2 * 60_000;
const FRAME_TIMEOUT_MS = 10_000;

type FrameRunner = (url: string) => Promise<URLSearchParams>;

/** Opens the authorization request in a hidden frame and waits for silent-callback.html's message. */
function authorizeInFrame(url: string): Promise<URLSearchParams> {
  return new Promise((resolve, reject) => {
    const frame = document.createElement('iframe');
    const timer = window.setTimeout(() => {
      finish();
      reject(new RenewError('unavailable'));
    }, FRAME_TIMEOUT_MS);
    const onMessage = (e: MessageEvent) => {
      if (e.origin !== window.location.origin || e.source !== frame.contentWindow) return;
      const data = e.data as { type?: string; search?: string } | null;
      if (data?.type !== 'mailpilot-silent-renewal') return;
      finish();
      resolve(new URLSearchParams(data.search ?? ''));
    };
    const finish = () => {
      window.clearTimeout(timer);
      window.removeEventListener('message', onMessage);
      frame.remove();
    };
    window.addEventListener('message', onMessage);
    frame.hidden = true;
    frame.title = 'Session renewal';
    frame.setAttribute('aria-hidden', 'true');
    frame.src = url;
    document.body.appendChild(frame);
  });
}

let runner: FrameRunner = authorizeInFrame;

/** For tests: jsdom does not load frames. */
export function setFrameRunner(next: FrameRunner | null): void {
  runner = next ?? authorizeInFrame;
}

let inFlight: Promise<Session> | null = null;

/** Replaces the session with a fresh one; concurrent callers share one renewal. */
export function renewSession(): Promise<Session> {
  inFlight ??= renew().finally(() => {
    inFlight = null;
  });
  return inFlight;
}

async function renew(): Promise<Session> {
  const before = peekSession();
  if (!before) throw new RenewError('signedOut');
  const state = randomString();
  const verifier = randomString(48);
  const params = new URLSearchParams({
    response_type: 'code',
    client_id: config.clientId,
    redirect_uri: silentRedirectUri(),
    scope: config.scopes,
    state,
    prompt: 'none',
    code_challenge: await codeChallenge(verifier),
    code_challenge_method: 'S256',
  });
  const answer = await runner(`${config.identityUrl}/oauth2/authorize?${params.toString()}`);
  if (answer.get('state') !== state) throw new RenewError('unavailable');
  const error = answer.get('error');
  if (error) {
    throw new RenewError(
      error === 'server_error' || error === 'temporarily_unavailable' ? 'unavailable' : 'signedOut',
    );
  }
  let session: Session;
  try {
    session = await exchangeCode(answer.get('code') ?? '', verifier, silentRedirectUri());
  } catch (err) {
    const rejected = err instanceof LoginError && err.rejected;
    throw new RenewError(rejected ? 'signedOut' : 'unavailable');
  }
  // signed out meanwhile, or somebody else signed in on this browser: never swap people silently
  const now = peekSession();
  if (!now || now.user.id !== session.user.id) throw new RenewError('signedOut');
  setSession(session);
  return session;
}

/** Whether the current token is over, or nearly. */
export function needsRenewal(): boolean {
  const session = peekSession();
  return session !== null && session.expiresAt - Date.now() < RENEW_BEFORE_MS;
}
