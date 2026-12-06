import { api } from '@/shared/api/client';

export interface PingResult {
  status: string;
}

export const systemStatusApi = {
  /** Public endpoint through gateway → hello-service (Phase 0 sample). */
  ping: (signal?: AbortSignal) => api.get<PingResult>('/api/v1/hello/ping', { signal }),
};
