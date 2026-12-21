/**
 * The reply editor, in the reading pane like a desktop mail program's inline reply: a bar with Send and
 * Discard (and who it is from), To with Cc and Bcc on demand, the subject, the formatting bar, the message
 * and, folded away, the reply being answered (it goes out quoted under the message). Addresses are typed and
 * split on Enter, comma, semicolon or space; invalid ones show in red. The draft is kept in memory until it is sent or
 * discarded (contact data never goes into browser storage, coding-standards 12.6), so a reload loses it.
 * Ctrl+Enter sends. Reply answers the sender, Reply all everyone else on the email too. A template can be put
 * below the message (see ReplyTemplate).
 */
import { DeleteOutlined, EllipsisOutlined, LayoutOutlined, SendOutlined } from '@ant-design/icons';
import { Alert, App, Button, Flex, Input, Select, Tag, Tooltip, Typography, theme } from 'antd';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/client';
import { useAuth } from '@/shared/auth/useAuth';
import { ChooseDesignDialog, type DesignChoice } from '@/features/campaigns/CampaignContent';
import { TEMPLATE_PERMS, templatesApi } from '@/features/content/templateApi';
import { formatDateTime } from '@/shared/ui/format';
import { useToast } from '@/shared/ui/toast';
import { DEFAULT_FONT } from './editorCommands';
import { FormatToolbar } from './FormatToolbar';
import { isEmail, replyApi, type ReplyDetail } from './replyApi';
import { TemplateBlock, type ChosenTemplate } from './ReplyTemplate';

/** Who an answer starts out to: the sender, or everyone on the email. */
export type ReplyMode = 'reply' | 'replyAll';

const MAX_RECIPIENTS = 20;
const OLD_DRAFT_PREFIX = 'mailpilot:reply-draft:';

/** Drafts of answers being written, by reply id: in memory only, gone after a reload or sign-out. */
const drafts = new Map<string, Draft>();

/** Earlier versions kept drafts in localStorage: remove what is left there. */
function forgetStoredDrafts() {
  try {
    Object.keys(localStorage)
      .filter((k) => k.startsWith(OLD_DRAFT_PREFIX))
      .forEach((k) => localStorage.removeItem(k));
  } catch {
    // storage blocked by the browser: nothing can be left there either
  }
}
forgetStoredDrafts();

interface Draft {
  mode: ReplyMode;
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string;
  html: string;
  template: ChosenTemplate | null;
}

function readDraft(id: string): Draft | null {
  return drafts.get(id) ?? null;
}

function saveDraft(id: string, d: Draft | null) {
  if (d) drafts.set(id, d);
  else drafts.delete(id);
}

/** The editor's text without tags or spaces: empty means nothing was written. */
function plain(html: string): string {
  const div = document.createElement('div');
  div.innerHTML = html;
  return (div.textContent ?? '').replace(/\u00a0/g, ' ').trim();
}

function Recipients({
  label,
  value,
  onChange,
  extra,
  autoFocus,
}: {
  label: string;
  value: string[];
  onChange: (v: string[]) => void;
  extra?: ReactNode;
  autoFocus?: boolean;
}) {
  const { token } = theme.useToken();
  return (
    <Flex
      align="center"
      gap={8}
      style={{ borderBottom: `1px solid ${token.colorBorderSecondary}`, padding: '2px 8px' }}
    >
      <Typography.Text type="secondary" style={{ width: 52, flex: 'none' }}>
        {label}
      </Typography.Text>
      <Select
        mode="tags"
        variant="borderless"
        aria-label={label}
        value={value}
        open={false}
        suffix={null}
        autoFocus={autoFocus}
        tokenSeparators={[',', ';', ' ']}
        style={{ flex: 1, minWidth: 0 }}
        onChange={(v: string[]) => onChange(v.map((a) => a.trim()).filter(Boolean))}
        onBlur={(e) => {
          // an address typed but not yet split off is added on leaving the field
          const typed = (e.target as HTMLInputElement).value?.trim();
          if (typed && !value.includes(typed)) onChange([...value, typed]);
        }}
        tagRender={({ value: v, closable, onClose }) => {
          const address = String(v);
          const ok = isEmail(address);
          return (
            <Tooltip title={ok ? undefined : 'Not a valid address'}>
              <Tag
                closable={closable}
                onClose={onClose}
                color={ok ? undefined : 'error'}
                style={{ marginInlineEnd: 4, borderRadius: 12 }}
              >
                {address}
              </Tag>
            </Tooltip>
          );
        }}
      />
      {extra}
    </Flex>
  );
}

/** The reply being answered, folded: it goes out quoted under the message. */
function History({ detail }: { detail: ReplyDetail }) {
  const { token } = theme.useToken();
  const [open, setOpen] = useState(false);
  const r = detail.reply;
  return (
    <div style={{ padding: '0 12px 12px' }}>
      <Tooltip title={open ? 'Hide the message being answered' : 'Show the message being answered'}>
        <Button
          size="small"
          icon={<EllipsisOutlined />}
          aria-label={open ? 'Hide message history' : 'Show message history'}
          aria-expanded={open}
          onClick={() => setOpen((o) => !o)}
        />
      </Tooltip>
      {open && (
        <div
          style={{
            marginTop: 8,
            paddingTop: 8,
            borderTop: `1px solid ${token.colorBorderSecondary}`,
            fontSize: 13,
          }}
        >
          <div>
            <b>From:</b> {r.fromName ? `${r.fromName} <${r.fromEmail}>` : r.fromEmail}
          </div>
          <div>
            <b>Sent:</b> {formatDateTime(r.receivedAt)}
          </div>
          <div>
            <b>To:</b> {detail.to.length ? detail.to.join('; ') : detail.mailboxAddress}
          </div>
          {detail.cc.length > 0 && (
            <div>
              <b>Cc:</b> {detail.cc.join('; ')}
            </div>
          )}
          <div>
            <b>Subject:</b> {r.subject ?? ''}
          </div>
          <Typography.Paragraph
            style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', margin: '8px 0 0' }}
          >
            {detail.text || r.snippet || ''}
          </Typography.Paragraph>
        </div>
      )}
    </div>
  );
}

export function ReplyComposer({
  detail,
  mode,
  onSent,
  onClose,
}: {
  detail: ReplyDetail;
  mode: ReplyMode;
  onSent: (d: ReplyDetail) => void;
  onClose: () => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { modal } = App.useApp();
  const id = detail.reply.id;
  const saved = useRef(readDraft(id));
  const subjectOf = detail.reply.subject ?? '';
  // switching between Reply and Reply all keeps what was written, and starts the addresses again
  const kept = saved.current?.mode === mode ? saved.current : null;
  const first =
    mode === 'replyAll' ? detail.replyAll : { to: [detail.reply.fromEmail], cc: [] as string[] };
  const [to, setTo] = useState<string[]>(kept?.to ?? first.to);
  const [cc, setCc] = useState<string[]>(kept?.cc ?? first.cc);
  const [bcc, setBcc] = useState<string[]>(kept?.bcc ?? []);
  const [showCc, setShowCc] = useState(cc.length > 0);
  const [showBcc, setShowBcc] = useState(bcc.length > 0);
  const [subject, setSubject] = useState(
    saved.current?.subject ?? (/^re:/i.test(subjectOf) ? subjectOf : `Re: ${subjectOf}`.trim()),
  );
  const [html, setHtml] = useState(saved.current?.html ?? '');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const editor = useRef<HTMLDivElement>(null);
  const [template, setTemplate] = useState<ChosenTemplate | null>(saved.current?.template ?? null);
  // a new number shows a newly chosen template; changing its text does not reload the frame
  const [templateKey, setTemplateKey] = useState(0);
  const [choosing, setChoosing] = useState(false);
  const templateBody = useRef<HTMLElement | null>(null);
  const inTemplate = useRef(false);
  const { hasPermission } = useAuth();
  const canUseTemplates = hasPermission(TEMPLATE_PERMS.view);
  const from = detail.mailboxAddress.includes('@') ? detail.mailboxAddress : null;

  // the editor's content is set once; afterwards the browser owns it
  useEffect(() => {
    if (editor.current) {
      editor.current.innerHTML = saved.current?.html ?? '';
      editor.current.focus();
    }
  }, []);

  useEffect(() => {
    saveDraft(id, { mode, to, cc, bcc, subject, html, template });
  }, [id, mode, to, cc, bcc, subject, html, template]);

  const readEditor = useCallback(() => setHtml(editor.current?.innerHTML ?? ''), []);
  const changeTemplate = useCallback(
    (next: string) => setTemplate((t) => (t ? { ...t, html: next } : t)),
    [],
  );
  /** What the formatting bar works on: the template while it has the focus, else the message. */
  const activeEditor = () => (inTemplate.current ? templateBody.current : null) ?? editor.current;
  const formatted = () => {
    if (inTemplate.current && templateBody.current) changeTemplate(templateBody.current.innerHTML);
    else readEditor();
  };

  const chooseTemplate = async (choice: DesignChoice) => {
    if (choice.kind === 'blank') return;
    const source =
      choice.kind === 'template'
        ? {
            name: choice.template.name,
            html: (await templatesApi.html(choice.template.id)).data.html,
          }
        : choice;
    const ready = (await replyApi.template(id, source.html)).data;
    setTemplate({ name: source.name, ...ready });
    setTemplateKey((k) => k + 1);
    templateBody.current = null;
    inTemplate.current = false;
    setChoosing(false);
    setError(null);
  };

  const removeTemplate = () => {
    setTemplate(null);
    templateBody.current = null;
    inTemplate.current = false;
  };

  const discard = () => {
    const empty = !plain(html) && !template;
    const close = () => {
      saveDraft(id, null);
      onClose();
    };
    if (empty) {
      close();
      return;
    }
    modal.confirm({
      title: 'Discard this answer?',
      content: 'What you wrote will be lost.',
      okText: 'Discard',
      okButtonProps: { danger: true },
      onOk: close,
    });
  };

  const send = async () => {
    const all = [...to, ...cc, ...bcc];
    const bad = all.find((a) => !isEmail(a));
    const content = editor.current?.innerHTML ?? html;
    if (to.length === 0) return setError('Add at least one address in To.');
    if (bad) return setError(`Not a valid address: ${bad}`);
    if (all.length > MAX_RECIPIENTS)
      return setError(`Send an answer to at most ${MAX_RECIPIENTS} addresses.`);
    if (!plain(content) && !template) return setError('Write your answer first.');
    setSending(true);
    setError(null);
    try {
      const res = await replyApi.answer(id, {
        to,
        cc,
        bcc,
        subject,
        html: content,
        design: template ? { css: template.css, html: template.html } : undefined,
      });
      saveDraft(id, null);
      toast.success(`Answer sent to ${to.join(', ')}.`);
      onSent(res.data);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Your answer could not be sent.');
    } finally {
      setSending(false);
    }
  };

  const toggle = (label: string, shown: boolean, show: () => void) =>
    shown ? null : (
      <Button
        type="link"
        size="small"
        onClick={show}
        style={{ paddingInline: 4 }}
        aria-label={`Add ${label}`}
      >
        {label}
      </Button>
    );

  return (
    <section
      aria-label="Reply"
      style={{
        border: `1px solid ${token.colorBorder}`,
        borderRadius: token.borderRadiusLG,
        background: token.colorBgContainer,
        boxShadow: token.boxShadowTertiary,
        overflow: 'hidden',
      }}
      onKeyDown={(e) => {
        if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
          e.preventDefault();
          void send();
        }
      }}
    >
      <Flex
        align="center"
        justify="space-between"
        gap={8}
        wrap
        style={{ padding: '8px 8px', borderBottom: `1px solid ${token.colorBorderSecondary}` }}
      >
        <Flex gap={8}>
          <Tooltip title="Send (Ctrl+Enter)">
            <Button
              type="primary"
              icon={<SendOutlined />}
              loading={sending}
              onClick={() => void send()}
            >
              Send
            </Button>
          </Tooltip>
          <Tooltip title="Discard">
            <Button icon={<DeleteOutlined />} onClick={discard} disabled={sending}>
              Discard
            </Button>
          </Tooltip>
          {canUseTemplates && (
            <Tooltip title="Put one of your templates in this answer">
              <Button
                icon={<LayoutOutlined />}
                aria-label="Use template"
                onClick={() => setChoosing(true)}
                disabled={sending}
              >
                Use template
              </Button>
            </Tooltip>
          )}
        </Flex>
        {from && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }} ellipsis>
            From: {from}
          </Typography.Text>
        )}
      </Flex>

      <Recipients
        label="To"
        value={to}
        onChange={setTo}
        extra={
          <Flex gap={0} style={{ flex: 'none' }}>
            {toggle('Cc', showCc, () => setShowCc(true))}
            {toggle('Bcc', showBcc, () => setShowBcc(true))}
          </Flex>
        }
      />
      {showCc && <Recipients label="Cc" value={cc} onChange={setCc} autoFocus={cc.length === 0} />}
      {showBcc && (
        <Recipients label="Bcc" value={bcc} onChange={setBcc} autoFocus={bcc.length === 0} />
      )}
      <Input
        variant="borderless"
        aria-label="Subject"
        placeholder="Add a subject"
        value={subject}
        maxLength={300}
        onChange={(e) => setSubject(e.target.value)}
        style={{
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: 0,
          padding: '8px 12px',
        }}
      />

      <FormatToolbar editor={activeEditor} onChange={formatted} />
      <div
        ref={editor}
        role="textbox"
        aria-multiline="true"
        aria-label="Message"
        contentEditable={!sending}
        suppressContentEditableWarning
        data-placeholder="Write your answer"
        className="mp-reply-editor"
        onFocus={() => (inTemplate.current = false)}
        onInput={readEditor}
        onBlur={readEditor}
        style={{
          minHeight: template ? 90 : 180,
          maxHeight: '50vh',
          overflowY: 'auto',
          padding: '12px',
          outline: 'none',
          fontFamily: DEFAULT_FONT,
          fontSize: 14,
          lineHeight: 1.5,
          overflowWrap: 'anywhere',
        }}
      />
      <style>{`.mp-reply-editor:empty:before{content:attr(data-placeholder);color:${token.colorTextPlaceholder};pointer-events:none}
.mp-reply-editor blockquote{margin:0 0 0 12px;padding-left:10px;border-left:2px solid ${token.colorBorder}}
.mp-reply-editor ul,.mp-reply-editor ol{padding-left:24px;margin:4px 0}`}</style>

      {template && (
        <TemplateBlock
          key={templateKey}
          template={template}
          disabled={sending}
          onChange={changeTemplate}
          onFocus={(body) => {
            templateBody.current = body;
            inTemplate.current = true;
          }}
          onReplace={() => setChoosing(true)}
          onRemove={removeTemplate}
          onSend={() => void send()}
        />
      )}
      {choosing && (
        <ChooseDesignDialog
          title="Use a template"
          blank={false}
          onChoose={chooseTemplate}
          onClose={() => setChoosing(false)}
        />
      )}

      {error && (
        <Alert
          type="error"
          showIcon
          title={error}
          closable
          onClose={() => setError(null)}
          style={{ margin: '0 12px 12px' }}
        />
      )}
      <History detail={detail} />
    </section>
  );
}
