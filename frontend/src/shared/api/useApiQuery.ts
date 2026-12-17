import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, type ApiResult, type PageMeta } from './client';

export interface QueryState<T> {
  data: T | undefined;
  meta: PageMeta | undefined;
  error: ApiError | undefined;
  /** First load: nothing to show yet (show a skeleton). */
  isLoading: boolean;
  /** Reloading while older data stays on screen (e.g. changing page or filter). */
  isRefreshing: boolean;
  reload: () => void;
}

interface Internal<T> {
  result?: ApiResult<T>;
  error?: ApiError;
  loading: boolean;
}

/**
 * Loads data for a screen. A new `key` cancels the outdated request (coding standards 12.5), the
 * previous data stays visible while the next page loads, and errors never leave a loader running.
 * Pass `key = null` to skip loading.
 */
export function useApiQuery<T>(
  key: string | null,
  fetcher: (signal: AbortSignal) => Promise<ApiResult<T>>,
): QueryState<T> {
  const [state, setState] = useState<Internal<T>>({ loading: key !== null });
  const [attempt, setAttempt] = useState(0);
  const fetcherRef = useRef(fetcher);
  fetcherRef.current = fetcher;

  useEffect(() => {
    if (key === null) return undefined;
    const controller = new AbortController();
    setState((s) => ({ ...s, loading: true, error: undefined }));
    fetcherRef
      .current(controller.signal)
      .then((result) => setState({ result, loading: false }))
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const error =
          err instanceof ApiError
            ? err
            : new ApiError('server', 'Unexpected error. Please try again.');
        setState((s) => ({ ...s, error, loading: false }));
      });
    return () => controller.abort();
  }, [key, attempt]);

  const reload = useCallback(() => setAttempt((n) => n + 1), []);
  const hasData = state.result !== undefined;
  return {
    data: state.result?.data,
    meta: state.result?.meta,
    error: state.error,
    isLoading: state.loading && !hasData,
    isRefreshing: state.loading && hasData,
    reload,
  };
}
