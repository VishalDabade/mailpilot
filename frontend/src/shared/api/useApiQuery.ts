import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, type ApiResult } from './client';

export interface ApiQueryState<T> {
  data: T | undefined;
  meta: ApiResult<T>['meta'];
  error: ApiError | undefined;
  isLoading: boolean;
  reload: () => void;
}

/**
 * Loads data with cancellation on unmount or when `key` changes (reference useApiQuery).
 * `key` must change whenever the request parameters change.
 */
export function useApiQuery<T>(key: string, load: (signal: AbortSignal) => Promise<ApiResult<T>>): ApiQueryState<T> {
  const [result, setResult] = useState<ApiResult<T>>();
  const [error, setError] = useState<ApiError>();
  const [isLoading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  const loadRef = useRef(load);
  loadRef.current = load;

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(undefined);
    loadRef
      .current(controller.signal)
      .then((r) => {
        if (!controller.signal.aborted) setResult(r);
      })
      .catch((e: unknown) => {
        if (controller.signal.aborted) return;
        setError(e instanceof ApiError ? e : new ApiError('server', 'Unexpected error.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [key, attempt]);

  const reload = useCallback(() => setAttempt((n) => n + 1), []);
  return { data: result?.data, meta: result?.meta, error, isLoading, reload };
}
