import { api } from '@/shared/api/client';

export interface Workspace {
  id: string;
  name: string;
  slug: string;
  defaultWorkspace: boolean;
  timeZone: string;
  locale: string;
  version: number;
}

export type WorkspaceInput = Pick<Workspace, 'name' | 'timeZone' | 'locale'>;

const BASE = '/api/v1/platform/workspaces';

export const workspacesApi = {
  list: (signal?: AbortSignal) => api.get<Workspace[]>(BASE, { signal }),
  create: (input: WorkspaceInput) => api.post<Workspace>(BASE, input),
  update: (id: string, input: WorkspaceInput) => api.patch<Workspace>(`${BASE}/${id}`, input),
  remove: (id: string) => api.delete<void>(`${BASE}/${id}`),
};
