import { listsApi } from './api';
import { DeletedPage } from './DeletedPage';

/** Deleted lists that can still be restored; after 30 days they are removed for good. */
export function DeletedListsPage() {
  return (
    <DeletedPage
      noun="list"
      plural="Lists"
      path="/lists"
      load={(page, size, signal) => listsApi.deleted(page, size, signal)}
      restore={(id) => listsApi.restore(id)}
    />
  );
}
