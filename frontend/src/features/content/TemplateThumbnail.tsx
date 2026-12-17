import { FileOutlined } from '@ant-design/icons';
import { Spin, theme } from 'antd';
import { useEffect, useRef, useState, type Ref } from 'react';
import { templatesApi, type TemplateSummary } from './templateApi';

/** Emails are laid out for 600 px; the thumbnail shows the top of one, scaled down. */
const EMAIL_WIDTH = 600;
const RATIO = 4 / 3;
const CACHE_LIMIT = 60;

/** HTML already loaded, by template id and version, so paging back and forth loads nothing again. */
const loadedHtml = new Map<string, string>();

function remember(key: string, html: string) {
  if (loadedHtml.size >= CACHE_LIMIT) {
    const oldest = loadedHtml.keys().next().value;
    if (oldest !== undefined) loadedHtml.delete(oldest);
  }
  loadedHtml.set(key, html);
}

/**
 * A small picture of a template: its saved HTML in a sandboxed frame, scaled down. The HTML is loaded
 * only when the thumbnail scrolls into view. Clicking it opens the preview.
 */
export function TemplateThumbnail({
  template,
  width,
  onOpen,
}: {
  template: Pick<TemplateSummary, 'id' | 'version' | 'htmlBytes' | 'name'>;
  width: number;
  onOpen: () => void;
}) {
  const key = `${template.id}:${template.version}`;
  const [loaded, setLoaded] = useState<{ key: string; html: string | null } | null>(null);
  const box = useRef<HTMLButtonElement>(null);
  const cached = loadedHtml.get(key);
  const html = cached ?? (loaded?.key === key ? loaded.html : undefined);

  useEffect(() => {
    if (loadedHtml.has(key) || template.htmlBytes === 0) return undefined;
    const el = box.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const ctrl = new AbortController();
    const io = new IntersectionObserver(
      (entries) => {
        if (!entries.some((e) => e.isIntersecting)) return;
        io.disconnect();
        templatesApi
          .html(template.id, ctrl.signal)
          .then((r) => {
            remember(key, r.data.html);
            setLoaded({ key, html: r.data.html });
          })
          .catch(() => {
            if (!ctrl.signal.aborted) setLoaded({ key, html: null });
          });
      },
      { rootMargin: '200px' },
    );
    io.observe(el);
    return () => {
      io.disconnect();
      ctrl.abort();
    };
  }, [key, template.id, template.htmlBytes]);

  // without IntersectionObserver (very old browsers) the thumbnail stays a plain icon
  const empty =
    template.htmlBytes === 0 ||
    html === null ||
    html === '' ||
    typeof IntersectionObserver === 'undefined';

  return (
    <ThumbnailFrame
      boxRef={box}
      label={`Preview ${template.name}`}
      html={html}
      empty={empty}
      width={width}
      onOpen={onOpen}
    />
  );
}

/** A thumbnail of HTML already at hand (starter designs); undefined html shows a spinner. */
export function HtmlThumbnail({
  html,
  label,
  width,
  onOpen,
}: {
  html: string | null | undefined;
  label: string;
  width: number;
  onOpen: () => void;
}) {
  return (
    <ThumbnailFrame
      label={label}
      html={html}
      empty={html === null || html === ''}
      width={width}
      onOpen={onOpen}
    />
  );
}

function ThumbnailFrame({
  boxRef,
  label,
  html,
  empty,
  width,
  onOpen,
}: {
  boxRef?: Ref<HTMLButtonElement>;
  label: string;
  html: string | null | undefined;
  empty: boolean;
  width: number;
  onOpen: () => void;
}) {
  const { token } = theme.useToken();
  const height = Math.round(width * RATIO);
  return (
    <button
      ref={boxRef}
      type="button"
      className="mp-focus"
      aria-label={label}
      onClick={onOpen}
      style={{
        all: 'unset',
        boxSizing: 'border-box',
        cursor: 'pointer',
        display: 'block',
        position: 'relative',
        width,
        height,
        flex: 'none',
        overflow: 'hidden',
        borderRadius: token.borderRadius,
        border: `1px solid ${token.colorBorderSecondary}`,
        background: '#ffffff',
      }}
    >
      {html ? (
        <iframe
          title=""
          aria-hidden
          tabIndex={-1}
          sandbox=""
          srcDoc={html}
          loading="lazy"
          style={{
            width: EMAIL_WIDTH,
            height: Math.round(EMAIL_WIDTH * RATIO),
            border: 0,
            transform: `scale(${width / EMAIL_WIDTH})`,
            transformOrigin: '0 0',
            pointerEvents: 'none',
          }}
        />
      ) : (
        <span
          style={{
            position: 'absolute',
            inset: 0,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            // the thumbnail is always white (as emails are), so the icon is a fixed gray
            color: '#bfbfbf',
            fontSize: Math.max(16, width / 5),
          }}
        >
          {empty ? <FileOutlined /> : <Spin size="small" />}
        </span>
      )}
    </button>
  );
}
