import { Select } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { workspacesApi } from '@/features/workspaces/api';
import { useApiQuery } from '@/shared/api/useApiQuery';

/**
 * Chooses the workspace sent as X-Workspace-Id. Lists the workspaces in the user's token; names come
 * from platform-service when the user may view workspaces.
 */
export function WorkspaceSwitcher() {
  const { user, workspaceId, selectWorkspace, hasPermission } = useAuth();
  const canList = hasPermission('workspace.view');
  const ids = user?.workspaceIds ?? [];
  const { data } = useApiQuery(`workspace-switcher:${canList}:${ids.join(',')}`, (signal) =>
    canList ? workspacesApi.list(signal) : Promise.resolve({ data: [] }),
  );
  if (ids.length === 0) return <span />;
  const names = new Map((data ?? []).map((w) => [w.id, w.name]));
  return (
    <Select
      aria-label="Workspace"
      value={workspaceId}
      onChange={selectWorkspace}
      style={{ minWidth: 220 }}
      disabled={ids.length < 2}
      options={ids.map((id) => ({ value: id, label: names.get(id) ?? `Workspace ${id.slice(-6)}` }))}
    />
  );
}
