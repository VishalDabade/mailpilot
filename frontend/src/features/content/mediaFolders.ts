/** Folder helpers for the media library: tree order, the path to a folder, names for scopes. */
import type { FolderScope, MediaFolder } from './mediaApi';

/** Folders in tree order: each followed by its sub-folders, siblings by name. */
export function treeOrder(folders: MediaFolder[]): MediaFolder[] {
  const children = new Map<string | null, MediaFolder[]>();
  for (const f of folders) {
    const list = children.get(f.parentId) ?? [];
    list.push(f);
    children.set(f.parentId, list);
  }
  for (const list of children.values()) {
    list.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }));
  }
  const out: MediaFolder[] = [];
  const walk = (parent: string | null) => {
    for (const f of children.get(parent) ?? []) {
      out.push(f);
      walk(f.id);
    }
  };
  walk(null);
  return out;
}

/** The folders from the top down to `id`, `id` included; empty when unknown. */
export function folderPath(folders: MediaFolder[], id: string | null | undefined): MediaFolder[] {
  const byId = new Map(folders.map((f) => [f.id, f]));
  const path: MediaFolder[] = [];
  let current = id ? byId.get(id) : undefined;
  while (current && path.length < 10) {
    path.unshift(current);
    current = current.parentId ? byId.get(current.parentId) : undefined;
  }
  return path;
}

/** "Campaigns › 2026" for a folder id; "Not in a folder" for null. */
export function folderLabel(folders: MediaFolder[], id: string | null): string {
  if (!id) return 'Not in a folder';
  const path = folderPath(folders, id);
  return path.length ? path.map((f) => f.name).join(' › ') : 'A folder';
}

export function scopeLabel(folders: MediaFolder[], scope: FolderScope): string {
  if (scope === 'all') return 'All images';
  if (scope === 'none') return 'Not in a folder';
  return folderPath(folders, scope).at(-1)?.name ?? 'Folder';
}

/** Ids of a folder and every folder inside it. */
export function withDescendants(folders: MediaFolder[], id: string): Set<string> {
  const ids = new Set([id]);
  let grew = true;
  while (grew) {
    grew = false;
    for (const f of folders) {
      if (f.parentId && ids.has(f.parentId) && !ids.has(f.id)) {
        ids.add(f.id);
        grew = true;
      }
    }
  }
  return ids;
}

/** The drag payload type when images are dragged onto a folder. */
export const DRAG_TYPE = 'application/x-mailpilot-media';
