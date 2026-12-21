import { afterEach, expect, it, vi } from 'vitest';
import { copyText } from './copyText';

function browser(clipboard: unknown, copies = true) {
  Object.defineProperty(navigator, 'clipboard', { value: clipboard, configurable: true });
  const copied: string[] = [];
  document.execCommand = vi.fn(() => {
    copied.push((document.activeElement as HTMLTextAreaElement).value);
    return copies;
  });
  return copied;
}

afterEach(() => {
  Reflect.deleteProperty(navigator, 'clipboard');
  Reflect.deleteProperty(document, 'execCommand');
  document.body.innerHTML = '';
});

it('uses the clipboard where the browser has one', async () => {
  const writeText = vi.fn().mockResolvedValue(undefined);
  const copied = browser({ writeText });
  await copyText('a link');
  expect(writeText).toHaveBeenCalledWith('a link');
  expect(copied).toEqual([]);
});

it('copies over http, from inside the open dialog, and gives the focus back', async () => {
  const copied = browser(undefined);
  document.body.innerHTML = '<div role="dialog"><button>Copy</button></div>';
  const button = document.querySelector('button');
  button?.focus();
  await copyText('http://server/invite?token=x');
  expect(copied).toEqual(['http://server/invite?token=x']);
  expect(document.activeElement).toBe(button);
  expect(document.querySelector('textarea')).toBeNull();
});

it('rejects when the browser refuses, and leaves nothing behind', async () => {
  browser(undefined, false);
  await expect(copyText('x')).rejects.toThrow();
  expect(document.querySelector('textarea')).toBeNull();
});
