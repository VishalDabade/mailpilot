import { groupsApi } from './api';
import { DeletedPage } from './DeletedPage';

/** Deleted groups that can still be restored; after 30 days they are removed for good. */
export function DeletedGroupsPage() {
  return (
    <DeletedPage
      noun="group"
      plural="Groups"
      path="/groups"
      load={(page, size, signal) => groupsApi.deleted(page, size, signal)}
      restore={(id) => groupsApi.restore(id)}
    />
  );
}
