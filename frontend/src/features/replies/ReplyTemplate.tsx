/**
 * An email template inside an answer, below the message: it goes out as designed, filled in for the contact.
 * It is shown in a sandboxed frame (no scripts), so its styles stay apart from the app's, and its text can be
 * changed there; the formatting bar works on it while it has the focus.
 */
import { DeleteOutlined, LayoutOutlined, SwapOutlined } from '@ant-design/icons';
import { Button, Flex, Typography, theme } from 'antd';
import { useRef, useState } from 'react';
import { framedHtml, type ReplyDesign } from './replyApi';

/** The template chosen: its name, and its content as last changed. */
export interface ChosenTemplate extends ReplyDesign {
  name: string;
}

export function TemplateBlock({
  template,
  disabled,
  onChange,
  onFocus,
  onReplace,
  onRemove,
  onSend,
}: {
  template: ChosenTemplate;
  disabled: boolean;
  onChange: (html: string) => void;
  /** The editable area, when it gets the focus. */
  onFocus: (body: HTMLElement) => void;
  onReplace: () => void;
  onRemove: () => void;
  /** Ctrl+Enter inside the frame. */
  onSend: () => void;
}) {
  const { token } = theme.useToken();
  // the frame's content is set once per template; afterwards the browser owns it
  const [page] = useState(() => framedHtml(`<style>${template.css}</style>${template.html}`, true));
  const [height, setHeight] = useState(320);
  const latest = useRef({ onChange, onFocus, onSend });
  latest.current = { onChange, onFocus, onSend };

  const ready = (frame: HTMLIFrameElement) => {
    const body = frame.contentDocument?.body;
    if (!body) return;
    const fit = () => setHeight(Math.min(Math.max(body.scrollHeight + 24, 160), 900));
    const root = body.ownerDocument.createElement('div');
    root.append(...Array.from(body.childNodes).filter((n) => n.nodeName !== 'STYLE'));
    root.contentEditable = 'true';
    root.style.outline = 'none';
    root.setAttribute('role', 'textbox');
    root.setAttribute('aria-multiline', 'true');
    root.setAttribute('aria-label', 'Template text');
    body.append(root);
    root.addEventListener('input', () => {
      latest.current.onChange(root.innerHTML);
      fit();
    });
    root.addEventListener('focus', () => latest.current.onFocus(root));
    root.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
        e.preventDefault();
        latest.current.onSend();
      }
    });
    // links are part of the email being written: they do not open from here
    root.addEventListener('click', (e) => {
      if ((e.target as Element).closest?.('a')) e.preventDefault();
    });
    body.querySelectorAll('img').forEach((img) => img.addEventListener('load', fit));
    fit();
  };

  return (
    <div style={{ padding: '0 12px 12px' }}>
      <Flex
        align="center"
        justify="space-between"
        gap={8}
        wrap
        style={{
          padding: '6px 10px',
          border: `1px solid ${token.colorBorderSecondary}`,
          borderBottom: 'none',
          borderRadius: `${token.borderRadius}px ${token.borderRadius}px 0 0`,
          background: token.colorFillQuaternary,
        }}
      >
        <Typography.Text style={{ fontSize: 13 }} ellipsis>
          <LayoutOutlined /> Template: <b>{template.name}</b>{' '}
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            click its text to change it
          </Typography.Text>
        </Typography.Text>
        <Flex gap={4}>
          <Button
            size="small"
            type="text"
            icon={<SwapOutlined />}
            disabled={disabled}
            onClick={onReplace}
          >
            Change
          </Button>
          <Button
            size="small"
            type="text"
            danger
            icon={<DeleteOutlined />}
            disabled={disabled}
            aria-label="Remove template"
            onClick={onRemove}
          >
            Remove
          </Button>
        </Flex>
      </Flex>
      <iframe
        title={`Template ${template.name}`}
        // same origin only so the app can read the changed text; scripts stay off
        sandbox="allow-same-origin"
        referrerPolicy="no-referrer"
        srcDoc={page}
        onLoad={(e) => ready(e.currentTarget)}
        style={{
          display: 'block',
          width: '100%',
          height,
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: `0 0 ${token.borderRadius}px ${token.borderRadius}px`,
          background: '#fff',
        }}
      />
    </div>
  );
}
