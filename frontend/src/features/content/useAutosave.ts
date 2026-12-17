import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '@/shared/api/client';

export type SaveStatus = 'saved' | 'unsaved' | 'saving' | 'error' | 'conflict';

export interface AutosaveState {
  status: SaveStatus;
  /** Why the last save failed. */
  error: string | null;
  /** Something changed: save soon. */
  changed: () => void;
  /** Save now, waiting for one already under way; `checkpoint` keeps an earlier version. */
  saveNow: (checkpoint?: boolean) => Promise<boolean>;
}

/**
 * Saves a short while after the last change, never two saves at once, and again if something changed
 * during a save. A version conflict stops saving until the page is reloaded, so nobody's work is
 * overwritten.
 */
export function useAutosave(
  save: (checkpoint: boolean) => Promise<void>,
  delayMs = 1500,
): AutosaveState {
  const [status, setStatus] = useState<SaveStatus>('saved');
  const [error, setError] = useState<string | null>(null);
  const saveRef = useRef(save);
  saveRef.current = save;
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const running = useRef<Promise<boolean> | null>(null);
  const dirty = useRef(false);
  const stopped = useRef(false);

  const run = useCallback(async (checkpoint: boolean): Promise<boolean> => {
    if (stopped.current) return false;
    if (running.current) await running.current;
    if (!dirty.current && !checkpoint) return true;
    dirty.current = false;
    setStatus('saving');
    const attempt = (async () => {
      try {
        await saveRef.current(checkpoint);
        setError(null);
        setStatus(dirty.current ? 'unsaved' : 'saved');
        return true;
      } catch (err) {
        dirty.current = true;
        if (err instanceof ApiError && err.status === 409) {
          stopped.current = true;
          setStatus('conflict');
        } else {
          setStatus('error');
        }
        setError(err instanceof ApiError ? err.message : 'Could not save. Check your connection.');
        return false;
      }
    })();
    running.current = attempt;
    const ok = await attempt;
    running.current = null;
    return ok;
  }, []);

  const changed = useCallback(() => {
    if (stopped.current) return;
    dirty.current = true;
    setStatus((s) => (s === 'saving' ? s : 'unsaved'));
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      timer.current = null;
      void run(false);
    }, delayMs);
  }, [delayMs, run]);

  const saveNow = useCallback(
    (checkpoint = false) => {
      if (timer.current) {
        clearTimeout(timer.current);
        timer.current = null;
      }
      return run(checkpoint);
    },
    [run],
  );

  // warn before leaving with changes not yet saved
  useEffect(() => {
    const warn = (e: BeforeUnloadEvent) => {
      if (dirty.current || running.current) {
        e.preventDefault();
        e.returnValue = '';
      }
    };
    window.addEventListener('beforeunload', warn);
    return () => {
      window.removeEventListener('beforeunload', warn);
      if (timer.current) clearTimeout(timer.current);
    };
  }, []);

  return { status, error, changed, saveNow };
}

export const SAVE_STATUS_TEXT: Record<SaveStatus, string> = {
  saved: 'All changes saved',
  unsaved: 'Unsaved changes',
  saving: 'Saving…',
  error: 'Not saved',
  conflict: 'Changed elsewhere',
};
