/**
 * The reply editor's formatting bar: font, size, bold, italic, underline, strike-through, text colour,
 * highlight, lists, indent, alignment, links, clear formatting, undo and redo. It works on the browser's
 * editable area, the message or the template in its frame (`document.execCommand`), keeping the selection while a button is pressed. On narrow screens
 * the bar scrolls sideways instead of wrapping.
 */
import {
  AlignCenterOutlined,
  AlignLeftOutlined,
  AlignRightOutlined,
  BoldOutlined,
  ClearOutlined,
  DisconnectOutlined,
  FontColorsOutlined,
  HighlightOutlined,
  ItalicOutlined,
  LinkOutlined,
  MenuFoldOutlined,
  MenuUnfoldOutlined,
  OrderedListOutlined,
  RedoOutlined,
  StrikethroughOutlined,
  UnderlineOutlined,
  UndoOutlined,
  UnorderedListOutlined,
} from '@ant-design/icons';
import { Button, Divider, Flex, Input, Modal, Popover, Select, Tooltip, theme } from 'antd';
import { useState, type ReactNode } from 'react';
import { DEFAULT_FONT, exec, FONTS, SIZES } from './editorCommands';

const COLORS = [
  '#000000',
  '#595959',
  '#c00000',
  '#e36c09',
  '#bf8f00',
  '#00a650',
  '#0070c0',
  '#002060',
  '#7030a0',
  '#ffffff',
];
const HIGHLIGHTS = [
  '#ffff00',
  '#00ff00',
  '#00ffff',
  '#ff00ff',
  '#ffc000',
  '#d9d9d9',
  'transparent',
];

function Tool({
  title,
  icon,
  onRun,
  shortcut,
}: {
  title: string;
  icon: ReactNode;
  onRun: () => void;
  shortcut?: string;
}) {
  return (
    <Tooltip title={shortcut ? `${title} (${shortcut})` : title} mouseEnterDelay={0.4}>
      <Button
        type="text"
        size="small"
        icon={icon}
        aria-label={title}
        // keeps the editor's selection: the command applies to what was selected
        onMouseDown={(e) => e.preventDefault()}
        onClick={onRun}
      />
    </Tooltip>
  );
}

function Swatches({
  colors,
  onPick,
  label,
}: {
  colors: string[];
  onPick: (c: string) => void;
  label: string;
}) {
  return (
    <Flex gap={4} wrap style={{ maxWidth: 156 }} role="group" aria-label={label}>
      {colors.map((c) => (
        <button
          key={c}
          type="button"
          aria-label={c === 'transparent' ? 'No highlight' : c}
          onMouseDown={(e) => e.preventDefault()}
          onClick={() => onPick(c)}
          style={{
            width: 22,
            height: 22,
            borderRadius: 4,
            cursor: 'pointer',
            border: '1px solid #d9d9d9',
            background:
              c === 'transparent'
                ? 'linear-gradient(135deg, #fff 45%, #ff4d4f 45%, #ff4d4f 55%, #fff 55%)'
                : c,
          }}
        />
      ))}
    </Flex>
  );
}

/** Saves the selection inside the editor, to put it back after a dialog took the focus. */
function saveRange(editor: HTMLElement | null): Range | null {
  const sel = (editor?.ownerDocument ?? document).getSelection();
  return sel && sel.rangeCount > 0 ? sel.getRangeAt(0).cloneRange() : null;
}

function restoreRange(range: Range | null, editor: HTMLElement | null) {
  editor?.focus();
  if (!range) return;
  const sel = (editor?.ownerDocument ?? document).getSelection();
  sel?.removeAllRanges();
  sel?.addRange(range);
}

export function FormatToolbar({
  editor,
  onChange,
}: {
  editor: () => HTMLElement | null;
  onChange: () => void;
}) {
  const { token } = theme.useToken();
  const [colorOpen, setColorOpen] = useState(false);
  const [highlightOpen, setHighlightOpen] = useState(false);
  const [link, setLink] = useState<{ range: Range | null; url: string } | null>(null);

  const run = (command: string, value?: string) => {
    editor()?.focus();
    exec(command, value, editor()?.ownerDocument);
    onChange();
  };

  const addLink = () => {
    if (!link) return;
    let url = link.url.trim();
    if (url && !/^(https?:\/\/|mailto:)/i.test(url))
      url = url.includes('@') ? `mailto:${url}` : `https://${url}`;
    restoreRange(link.range, editor());
    if (url) {
      const doc = editor()?.ownerDocument ?? document;
      if (doc.getSelection()?.isCollapsed)
        exec('insertHTML', `<a href="${url.replace(/"/g, '%22')}">${url}</a>`, doc);
      else exec('createLink', url, doc);
      onChange();
    }
    setLink(null);
  };

  const divider = <Divider orientation="vertical" style={{ marginInline: 2, height: 18 }} />;

  return (
    <>
      <Flex
        align="center"
        gap={2}
        role="toolbar"
        aria-label="Formatting"
        style={{
          overflowX: 'auto',
          padding: '4px 6px',
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
          background: token.colorFillQuaternary,
          scrollbarWidth: 'thin',
        }}
      >
        <Select
          size="small"
          variant="borderless"
          aria-label="Font"
          defaultValue={DEFAULT_FONT}
          options={FONTS}
          popupMatchSelectWidth={false}
          style={{ width: 118, flex: 'none' }}
          onChange={(v) => run('fontName', v)}
        />
        <Select
          size="small"
          variant="borderless"
          aria-label="Font size"
          defaultValue="4"
          options={SIZES}
          style={{ width: 58, flex: 'none' }}
          onChange={(v) => run('fontSize', v)}
        />
        {divider}
        <Tool title="Bold" shortcut="Ctrl+B" icon={<BoldOutlined />} onRun={() => run('bold')} />
        <Tool
          title="Italic"
          shortcut="Ctrl+I"
          icon={<ItalicOutlined />}
          onRun={() => run('italic')}
        />
        <Tool
          title="Underline"
          shortcut="Ctrl+U"
          icon={<UnderlineOutlined />}
          onRun={() => run('underline')}
        />
        <Tool
          title="Strikethrough"
          icon={<StrikethroughOutlined />}
          onRun={() => run('strikeThrough')}
        />
        <Popover
          trigger="click"
          open={highlightOpen}
          onOpenChange={setHighlightOpen}
          content={
            <Swatches
              label="Highlight colours"
              colors={HIGHLIGHTS}
              onPick={(c) => {
                run('hiliteColor', c);
                setHighlightOpen(false);
              }}
            />
          }
        >
          <span>
            <Tool title="Highlight" icon={<HighlightOutlined />} onRun={() => undefined} />
          </span>
        </Popover>
        <Popover
          trigger="click"
          open={colorOpen}
          onOpenChange={setColorOpen}
          content={
            <Swatches
              label="Font colours"
              colors={COLORS}
              onPick={(c) => {
                run('foreColor', c);
                setColorOpen(false);
              }}
            />
          }
        >
          <span>
            <Tool title="Font colour" icon={<FontColorsOutlined />} onRun={() => undefined} />
          </span>
        </Popover>
        {divider}
        <Tool
          title="Bullets"
          icon={<UnorderedListOutlined />}
          onRun={() => run('insertUnorderedList')}
        />
        <Tool
          title="Numbering"
          icon={<OrderedListOutlined />}
          onRun={() => run('insertOrderedList')}
        />
        <Tool title="Decrease indent" icon={<MenuFoldOutlined />} onRun={() => run('outdent')} />
        <Tool title="Increase indent" icon={<MenuUnfoldOutlined />} onRun={() => run('indent')} />
        {divider}
        <Tool title="Align left" icon={<AlignLeftOutlined />} onRun={() => run('justifyLeft')} />
        <Tool title="Center" icon={<AlignCenterOutlined />} onRun={() => run('justifyCenter')} />
        <Tool title="Align right" icon={<AlignRightOutlined />} onRun={() => run('justifyRight')} />
        {divider}
        <Tool
          title="Insert link"
          icon={<LinkOutlined />}
          onRun={() => setLink({ range: saveRange(editor()), url: '' })}
        />
        <Tool title="Remove link" icon={<DisconnectOutlined />} onRun={() => run('unlink')} />
        <Tool title="Clear formatting" icon={<ClearOutlined />} onRun={() => run('removeFormat')} />
        {divider}
        <Tool title="Undo" shortcut="Ctrl+Z" icon={<UndoOutlined />} onRun={() => run('undo')} />
        <Tool title="Redo" shortcut="Ctrl+Y" icon={<RedoOutlined />} onRun={() => run('redo')} />
      </Flex>
      <Modal
        title="Insert link"
        open={!!link}
        okText="Insert"
        onOk={addLink}
        onCancel={() => {
          restoreRange(link?.range ?? null, editor());
          setLink(null);
        }}
        destroyOnHidden
      >
        <Input
          aria-label="Web address"
          placeholder="https://example.com"
          autoFocus
          value={link?.url ?? ''}
          onChange={(e) => setLink((l) => (l ? { ...l, url: e.target.value } : l))}
          onPressEnter={addLink}
        />
      </Modal>
    </>
  );
}
