/**
 * Reads the main colors of images in the browser, so the builder can offer an email's brand colors
 * (from a logo, say) as one-click swatches. Nothing leaves the browser.
 */

type Rgb = [number, number, number];

/** Images are shrunk to this many pixels a side before counting; plenty for main colors. */
const SAMPLE_SIDE = 64;
/** Colors covering less of the image than this are edges and blends, not colors of their own. */
const MIN_SHARE = 0.02;
/** Colors closer than this (RGB distance) count as the same color. */
const MIN_DISTANCE = 48;

function distance(a: Rgb, b: Rgb): number {
  return Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
}

function hexToRgb(hex: string): Rgb {
  const n = Number.parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

export function toHex([r, g, b]: Rgb): string {
  return `#${[r, g, b].map((v) => Math.round(v).toString(16).padStart(2, '0')).join('')}`;
}

/**
 * The most common colors in RGBA pixel data, most common first, each clearly different from the
 * others and covering at least 2% of the image. Nearly transparent pixels are ignored.
 */
export function dominantColors(pixels: Uint8ClampedArray, max = 6): string[] {
  const buckets = new Map<number, { r: number; g: number; b: number; n: number }>();
  for (let i = 0; i + 3 < pixels.length; i += 4) {
    if ((pixels[i + 3] ?? 0) < 128) continue;
    const r = pixels[i] ?? 0;
    const g = pixels[i + 1] ?? 0;
    const b = pixels[i + 2] ?? 0;
    // 16 levels a channel: near shades of one color land together
    const key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
    const e = buckets.get(key);
    if (e) {
      e.r += r;
      e.g += g;
      e.b += b;
      e.n += 1;
    } else {
      buckets.set(key, { r, g, b, n: 1 });
    }
  }
  let counted = 0;
  for (const e of buckets.values()) counted += e.n;
  const picked: Rgb[] = [];
  for (const e of [...buckets.values()].sort((a, b) => b.n - a.n)) {
    if (e.n < counted * MIN_SHARE) break;
    const c: Rgb = [e.r / e.n, e.g / e.n, e.b / e.n];
    if (picked.every((p) => distance(p, c) >= MIN_DISTANCE)) picked.push(c);
    if (picked.length >= max) break;
  }
  return picked.map(toHex);
}

/** Joins color lists, dropping colors that look the same as one already in. */
export function mergeColors(lists: string[][], max = 8): string[] {
  const out: string[] = [];
  for (const hex of lists.flat()) {
    const c = hexToRgb(hex);
    if (out.every((o) => distance(hexToRgb(o), c) >= MIN_DISTANCE)) out.push(hex);
    if (out.length >= max) break;
  }
  return out;
}

const fromImage = new Map<string, Promise<string[]>>();

/**
 * The main colors of one image, or none when it cannot be read (not loaded, or from another site
 * that does not allow reading its pixels). Results are kept for the session.
 */
export function colorsFromImage(src: string): Promise<string[]> {
  const known = fromImage.get(src);
  if (known) return known;
  const work = new Promise<string[]>((resolve) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.onload = () => {
      try {
        const scale = Math.min(1, SAMPLE_SIDE / Math.max(img.naturalWidth, img.naturalHeight, 1));
        const w = Math.max(1, Math.round(img.naturalWidth * scale));
        const h = Math.max(1, Math.round(img.naturalHeight * scale));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (!ctx) return resolve([]);
        ctx.drawImage(img, 0, 0, w, h);
        resolve(dominantColors(ctx.getImageData(0, 0, w, h).data));
      } catch {
        resolve([]);
      }
    };
    img.onerror = () => resolve([]);
    img.src = src;
  });
  fromImage.set(src, work);
  return work;
}

/** What a color can be used for on the selected part of the email (MJML attribute and label). */
export interface ColorTarget {
  attribute: string;
  label: string;
}

const TARGETS: Record<string, ColorTarget[]> = {
  'mj-body': [{ attribute: 'background-color', label: 'Email background' }],
  'mj-section': [{ attribute: 'background-color', label: 'Row background' }],
  'mj-wrapper': [{ attribute: 'background-color', label: 'Background' }],
  'mj-column': [{ attribute: 'background-color', label: 'Column background' }],
  'mj-text': [
    { attribute: 'color', label: 'Text color' },
    { attribute: 'container-background-color', label: 'Background' },
  ],
  'mj-button': [
    { attribute: 'background-color', label: 'Button color' },
    { attribute: 'color', label: 'Button text color' },
  ],
  'mj-divider': [{ attribute: 'border-color', label: 'Line color' }],
  'mj-image': [{ attribute: 'container-background-color', label: 'Background' }],
  'mj-spacer': [{ attribute: 'container-background-color', label: 'Background' }],
};

export function colorTargets(type: string | null | undefined): ColorTarget[] {
  return (type && TARGETS[type]) || [];
}

interface EyeDropperResult {
  sRGBHex: string;
}

/** The browser's eyedropper (Chrome and Edge), or null where there is none. */
export function eyeDropper(): { open: () => Promise<EyeDropperResult> } | null {
  const Ctor = (
    window as unknown as { EyeDropper?: new () => { open: () => Promise<EyeDropperResult> } }
  ).EyeDropper;
  return Ctor ? new Ctor() : null;
}
