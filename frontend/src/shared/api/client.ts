/**
 * The one API client for the app (coding standards 12.1). Every call goes through the gateway with
 * the user's access token, a timeout and cancellation, and every failure becomes an ApiError.
 * Response envelopes follow ADR 0004: {data, meta, traceId} and {error{code,message,details}, traceId}.
 */
import { config } from '@/shared/config';
import { needsRenewal, RenewError, renewSession } from '@/shared/auth/renew';
import { getSession, peekSession } from '@/shared/auth/session';

export interface PageMeta {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ApiResult<T> {
  data: T;
  meta?: PageMeta;
  traceId?: string;
}

export interface FieldError {
  field: string;
  code: string;
  message: string;
}

/** How the UI should react; 400 and 422 both count as validation when field details are sent. */
export type ApiErrorKind =
  | 'unauthorized' // 401: session missing or expired
  | 'forbidden' // 403: no permission or module not in plan
  | 'notFound' // 404
  | 'validation' // 400/422 with field errors
  | 'badRequest' // other 400
  | 'conflict' // 409
  | 'rateLimited' // 429
  | 'server' // 5xx
  | 'network' // no response
  | 'timeout'
  | 'cancelled';

export class ApiError extends Error {
  constructor(
    readonly kind: ApiErrorKind,
    message: string,
    readonly status?: number,
    readonly code?: string,
    readonly details: FieldError[] = [],
    readonly traceId?: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

const DEFAULT_MESSAGES: Record<ApiErrorKind, string> = {
  unauthorized: 'Your session has expired. Please sign in again.',
  forbidden: 'You do not have permission to do this.',
  notFound: 'The requested item was not found.',
  validation: 'Please correct the highlighted fields.',
  badRequest: 'The request could not be processed.',
  conflict: 'This change conflicts with newer data. Reload and try again.',
  rateLimited: 'Too many requests. Please wait a moment and try again.',
  server: 'Something went wrong on our side. Please try again.',
  network: 'Cannot reach the server. Check your connection and try again.',
  timeout: 'The server took too long to respond. Please try again.',
  cancelled: 'The request was cancelled.',
};

type UnauthorizedListener = () => void;
const unauthorizedListeners = new Set<UnauthorizedListener>();

/** Called on any 401 so the app can show "session expired" in one place. */
export function onUnauthorized(listener: UnauthorizedListener): () => void {
  unauthorizedListeners.add(listener);
  return () => {
    unauthorizedListeners.delete(listener);
  };
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  query?: Record<string, string | number | boolean | undefined | null | string[]>;
  signal?: AbortSignal;
  timeoutMs?: number;
  headers?: Record<string, string>;
}

function kindFor(status: number, details: FieldError[]): ApiErrorKind {
  if (status === 401) return 'unauthorized';
  if (status === 403) return 'forbidden';
  if (status === 404) return 'notFound';
  if (status === 409) return 'conflict';
  if (status === 429) return 'rateLimited';
  if (status === 422 || (status === 400 && details.length > 0)) return 'validation';
  if (status >= 400 && status < 500) return 'badRequest';
  return 'server';
}

interface ErrorEnvelope {
  error?: { code?: string; message?: string; details?: FieldError[] };
  traceId?: string;
}

async function toApiError(res: Response): Promise<ApiError> {
  let body: ErrorEnvelope = {};
  try {
    body = (await res.json()) as ErrorEnvelope;
  } catch {
    // Not JSON (e.g. a proxy error page): fall back to the default message.
  }
  const details = body.error?.details ?? [];
  const kind = kindFor(res.status, details);
  // Server messages for 5xx are generic by design; keep ours so users see a consistent text.
  const message =
    kind === 'server' ? DEFAULT_MESSAGES.server : (body.error?.message ?? DEFAULT_MESSAGES[kind]);
  return new ApiError(kind, message, res.status, body.error?.code, details, body.traceId);
}

function buildUrl(path: string, query?: RequestOptions['query']): string {
  const url = `${config.apiBaseUrl}${path}`;
  if (!query) return url;
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    // An array repeats the parameter (the API combines repeated `filter`s with AND).
    for (const v of Array.isArray(value) ? value : [value]) {
      if (v !== undefined && v !== null && v !== '') params.append(key, String(v));
    }
  }
  const qs = params.toString();
  return qs ? `${url}?${qs}` : url;
}

async function send<T>(url: string, options: RequestOptions): Promise<ApiResult<T>> {
  const res = await exchange(url, options);
  if (res.status === 204) return { data: undefined as T };
  return (await res.json()) as ApiResult<T>;
}

function sessionEnded(): ApiError {
  unauthorizedListeners.forEach((l) => l());
  return new ApiError('unauthorized', DEFAULT_MESSAGES.unauthorized, 401);
}

/**
 * Renews a token that is over or nearly over before it is used. A token that still works is used
 * when renewal fails for a moment; one that is over is an error.
 */
async function ensureFreshToken(): Promise<void> {
  try {
    await renewSession();
  } catch (err) {
    if (getSession()) return;
    if (err instanceof RenewError && err.kind === 'unavailable') {
      throw new ApiError('network', DEFAULT_MESSAGES.network);
    }
    throw sessionEnded();
  }
}

/** Sends the request with the session token; throws ApiError for failures. */
async function exchange(url: string, options: RequestOptions, retried = false): Promise<Response> {
  const timeout = AbortSignal.timeout(options.timeoutMs ?? config.apiTimeoutMs);
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;
  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
  if (needsRenewal()) await ensureFreshToken();
  const token = getSession()?.accessToken;
  if (token) headers.Authorization = `Bearer ${token}`;
  // A file upload (FormData) sets its own multipart Content-Type with the boundary.
  const isForm = options.body instanceof FormData;
  if (options.body !== undefined && !isForm) headers['Content-Type'] = 'application/json';

  let res: Response;
  try {
    res = await fetch(url, {
      method: options.method ?? 'GET',
      headers,
      body:
        options.body === undefined
          ? undefined
          : isForm
            ? (options.body as FormData)
            : JSON.stringify(options.body),
      signal,
    });
  } catch {
    if (options.signal?.aborted) throw new ApiError('cancelled', DEFAULT_MESSAGES.cancelled);
    if (timeout.aborted) throw new ApiError('timeout', DEFAULT_MESSAGES.timeout);
    throw new ApiError('network', DEFAULT_MESSAGES.network);
  }

  // The service no longer takes the token (e.g. its clock): renew once and send again. Nothing was
  // done by the refused request, so this is safe for changes too.
  if (res.status === 401 && !retried && token) {
    const renewed = await renewSession().then(
      () => true,
      () => false,
    );
    if (renewed) return exchange(url, options, true);
  }

  if (!res.ok) {
    const error = await toApiError(res);
    if (error.kind === 'unauthorized') unauthorizedListeners.forEach((l) => l());
    throw error;
  }
  return res;
}

/**
 * A file (e.g. an image) with the session token, as a Blob. An `<img src>` cannot send the token, so
 * protected images are loaded this way and shown through `URL.createObjectURL`.
 */
export async function getBlob(
  path: string,
  options: Omit<RequestOptions, 'method' | 'body'> = {},
): Promise<Blob> {
  const res = await exchange(buildUrl(path, options.query), {
    ...options,
    method: 'GET',
    headers: { Accept: '*/*', ...options.headers },
  });
  return res.blob();
}

/** A file made from the body sent (e.g. a PDF preview). */
export async function postForBlob(
  path: string,
  body: unknown,
  options: Omit<RequestOptions, 'method' | 'body'> = {},
): Promise<Blob> {
  const res = await exchange(buildUrl(path, options.query), {
    ...options,
    method: 'POST',
    body,
    headers: { Accept: '*/*', ...options.headers },
  });
  return res.blob();
}

/** Identical GETs already in flight share one request (no duplicate calls on re-render). */
const pendingGets = new Map<string, Promise<ApiResult<unknown>>>();

export function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<ApiResult<T>> {
  const url = buildUrl(path, options.query);
  const method = options.method ?? 'GET';
  // A caller with its own signal may cancel; sharing would cancel the others, so do not share.
  if (method !== 'GET' || options.signal) return send<T>(url, options);

  const session = peekSession();
  const key = `${session?.user.id ?? ''} ${url}`;
  let pending = pendingGets.get(key) as Promise<ApiResult<T>> | undefined;
  if (!pending) {
    pending = send<T>(url, options).finally(() => pendingGets.delete(key));
    pendingGets.set(key, pending as Promise<ApiResult<unknown>>);
  }
  return pending;
}

export const api = {
  get: <T>(path: string, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiRequest<T>(path, { ...options, method: 'GET' }),
  post: <T>(path: string, body?: unknown, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiRequest<T>(path, { ...options, method: 'POST', body }),
  put: <T>(path: string, body?: unknown, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiRequest<T>(path, { ...options, method: 'PUT', body }),
  patch: <T>(path: string, body?: unknown, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiRequest<T>(path, { ...options, method: 'PATCH', body }),
  delete: <T>(path: string, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiRequest<T>(path, { ...options, method: 'DELETE' }),
};
