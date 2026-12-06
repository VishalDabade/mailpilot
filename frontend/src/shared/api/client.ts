import { config } from '@/shared/config';

/** Pagination block of the success envelope (plan 10.1). */
export interface PageMeta {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
  first: boolean;
  last: boolean;
}

export interface ApiResult<T> {
  data: T;
  meta?: PageMeta;
  traceId?: string;
}

export interface FieldError {
  field: string;
  message: string;
}

export type ApiErrorKind =
  | 'unauthorized'
  | 'forbidden'
  | 'notFound'
  | 'validation'
  | 'badRequest'
  | 'conflict'
  | 'businessRule'
  | 'rateLimited'
  | 'unavailable'
  | 'server'
  | 'network'
  | 'timeout'
  | 'cancelled';

/** Every failed call becomes an ApiError (reference client.ts). */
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

type Query = Record<string, string | number | boolean | undefined | null>;

export interface RequestOptions {
  query?: Query;
  body?: unknown;
  signal?: AbortSignal;
  headers?: Record<string, string>;
}

/**
 * Supplies the access token. Wired to the in-memory OIDC session in Phase 1; until then no token
 * is sent. The app never sends X-User-Id / X-Tenant-Id: the gateway sets them from the token.
 */
type TokenProvider = () => Promise<string | null>;
let tokenProvider: TokenProvider = async () => null;
let workspaceProvider: () => string | null = () => null;

export function setAccessTokenProvider(provider: TokenProvider): void {
  tokenProvider = provider;
}

export function setWorkspaceProvider(provider: () => string | null): void {
  workspaceProvider = provider;
}

const inFlightGets = new Map<string, Promise<ApiResult<unknown>>>();

function buildUrl(path: string, query?: Query): string {
  const params = new URLSearchParams();
  Object.entries(query ?? {}).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params.append(k, String(v));
  });
  const qs = params.toString();
  return `${config.apiBaseUrl}${path}${qs ? `?${qs}` : ''}`;
}

function kindFor(status: number): ApiErrorKind {
  if (status === 401) return 'unauthorized';
  if (status === 403) return 'forbidden';
  if (status === 404) return 'notFound';
  if (status === 409) return 'conflict';
  if (status === 422) return 'businessRule';
  if (status === 429) return 'rateLimited';
  if (status === 503) return 'unavailable';
  if (status >= 500) return 'server';
  return 'badRequest';
}

async function toError(response: Response): Promise<ApiError> {
  let body: { error?: { code?: string; message?: string; details?: FieldError[] }; traceId?: string } = {};
  try {
    body = await response.json();
  } catch {
    // Non-JSON error body: keep the defaults below.
  }
  const code = body.error?.code;
  const kind = code === 'VALIDATION_FAILED' ? 'validation' : kindFor(response.status);
  return new ApiError(
    kind,
    body.error?.message ?? `Request failed (${response.status}).`,
    response.status,
    code,
    body.error?.details ?? [],
    body.traceId ?? response.headers.get('X-Correlation-Id') ?? undefined,
  );
}

async function send<T>(method: string, path: string, options: RequestOptions = {}): Promise<ApiResult<T>> {
  const timeout = AbortSignal.timeout(config.apiTimeoutMs);
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;
  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
  const token = await tokenProvider();
  if (token) headers.Authorization = `Bearer ${token}`;
  const workspace = workspaceProvider();
  if (workspace) headers['X-Workspace-Id'] = workspace;
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';

  let response: Response;
  try {
    response = await fetch(buildUrl(path, options.query), {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal,
    });
  } catch {
    if (options.signal?.aborted) throw new ApiError('cancelled', 'The request was cancelled.');
    if (timeout.aborted) throw new ApiError('timeout', 'The server took too long to answer.');
    throw new ApiError('network', 'Cannot reach the server. Check your connection.', undefined, undefined, [], undefined);
  }
  if (!response.ok) throw await toError(response);
  if (response.status === 204) return { data: undefined as T };
  return (await response.json()) as ApiResult<T>;
}

/** The one HTTP client of the app. Identical GETs in flight are shared. */
export const api = {
  get<T>(path: string, options: Omit<RequestOptions, 'body'> = {}): Promise<ApiResult<T>> {
    const key = buildUrl(path, options.query);
    if (options.signal) return send<T>('GET', path, options);
    const existing = inFlightGets.get(key);
    if (existing) return existing as Promise<ApiResult<T>>;
    const pending = send<T>('GET', path, options).finally(() => inFlightGets.delete(key));
    inFlightGets.set(key, pending as Promise<ApiResult<unknown>>);
    return pending;
  },
  post<T>(path: string, body?: unknown, options: RequestOptions = {}) {
    return send<T>('POST', path, { ...options, body });
  },
  put<T>(path: string, body?: unknown, options: RequestOptions = {}) {
    return send<T>('PUT', path, { ...options, body });
  },
  patch<T>(path: string, body?: unknown, options: RequestOptions = {}) {
    return send<T>('PATCH', path, { ...options, body });
  },
  delete<T>(path: string, options: RequestOptions = {}) {
    return send<T>('DELETE', path, options);
  },
};
