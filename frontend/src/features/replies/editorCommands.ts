/** Fonts, sizes and the editing command used by the reply editor. */
export const FONTS = [
  { value: 'Calibri, Arial, sans-serif', label: 'Calibri' },
  { value: 'Arial, sans-serif', label: 'Arial' },
  { value: 'Georgia, serif', label: 'Georgia' },
  { value: "'Times New Roman', serif", label: 'Times New Roman' },
  { value: 'Verdana, sans-serif', label: 'Verdana' },
  { value: "'Courier New', monospace", label: 'Courier New' },
];

/** The editor's default font. */
export const DEFAULT_FONT = 'Calibri, Arial, sans-serif';

/** Point sizes, and the browser's size steps (1–7) they map to. */
export const SIZES = [
  { value: '1', label: '8' },
  { value: '2', label: '10' },
  { value: '3', label: '12' },
  { value: '4', label: '14' },
  { value: '5', label: '18' },
  { value: '6', label: '24' },
  { value: '7', label: '36' },
];

/** Runs an editing command on the document's selection; a no-op where the browser has none. */
export function exec(command: string, value?: string, doc: Document = document): void {
  if (typeof doc.execCommand !== 'function') return;
  try {
    doc.execCommand('styleWithCSS', false, 'true');
    doc.execCommand(command, false, value);
  } catch {
    // an unsupported command changes nothing
  }
}
