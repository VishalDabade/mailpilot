/**
 * Copies text; rejects when the browser refuses. Over http:// (except on localhost) browsers have no
 * `navigator.clipboard`, so there the text is copied from a hidden field, as "Copy" in the menu does.
 */
export async function copyText(text: string): Promise<void> {
  const clipboard = navigator.clipboard as Clipboard | undefined;
  if (clipboard) {
    await clipboard.writeText(text);
    return;
  }
  const active = document.activeElement as HTMLElement | null;
  const field = document.createElement('textarea');
  field.value = text;
  field.readOnly = true;
  field.setAttribute('aria-hidden', 'true');
  field.style.cssText = 'position:fixed;top:0;left:0;opacity:0;pointer-events:none';
  // inside the open dialog: a dialog takes the focus back from anything outside it
  (active?.closest('[role="dialog"]') ?? document.body).append(field);
  try {
    field.focus({ preventScroll: true });
    field.select();
    if (!document.execCommand('copy')) throw new Error('The browser did not copy');
  } finally {
    field.remove();
    active?.focus({ preventScroll: true });
  }
}
