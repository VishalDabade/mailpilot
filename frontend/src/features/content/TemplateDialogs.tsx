import { DesktopOutlined, MobileOutlined, TabletOutlined, UploadOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  Drawer,
  Empty,
  Flex,
  Input,
  Modal,
  Popconfirm,
  Radio,
  Segmented,
  Spin,
  Typography,
  Upload,
  theme,
  type InputRef,
} from 'antd';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { AUDIENCE_PERMS } from '@/features/audience/api';
import { PreviewAsContact } from './PersonalizeDialogs';
import { formatDateTime } from '@/shared/ui/format';
import { useToast } from '@/shared/ui/toast';
import { formatBytes } from './mediaApi';
import {
  byteSize,
  DEFAULT_TEMPLATE_NAME,
  MAX_HTML_BYTES,
  MAX_TEMPLATE_NAME,
  PREVIEW_WIDTH,
  type PreviewDevice,
  STARTER_HTML,
  templatesApi,
  type Revision,
  type TemplateDetail,
} from './templateApi';

/**
 * An email shown the way a mail program shows it: in a sandboxed frame with no scripts and no access to
 * the app, so own HTML cannot do anything here.
 */
export function EmailFrame({
  html,
  title,
  width = '100%',
  height = '100%',
}: {
  html: string;
  title: string;
  width?: number | string;
  height?: number | string;
}) {
  const { token } = theme.useToken();
  return (
    <iframe
      title={title}
      sandbox=""
      srcDoc={html}
      style={{
        width,
        height,
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadius,
        background: '#ffffff',
        display: 'block',
        boxSizing: 'border-box',
        margin: '0 auto',
      }}
    />
  );
}

export function DeviceSwitch({
  value,
  onChange,
}: {
  value: PreviewDevice;
  onChange: (d: PreviewDevice) => void;
}) {
  return (
    <Segmented<PreviewDevice>
      aria-label="Preview size"
      value={value}
      onChange={onChange}
      options={[
        { value: 'desktop', icon: <DesktopOutlined />, title: 'Desktop' },
        { value: 'tablet', icon: <TabletOutlined />, title: 'Tablet' },
        { value: 'mobile', icon: <MobileOutlined />, title: 'Mobile' },
      ]}
    />
  );
}

/** The finished email, as wide as a computer screen or a phone. */
export function PreviewModal({
  html,
  name,
  personalize = false,
  onClose,
}: {
  html: string | null;
  name: string;
  /** Offers "Preview as" a contact (to people who may see contacts). */
  personalize?: boolean;
  onClose: () => void;
}) {
  const { hasPermission } = useAuth();
  const [device, setDevice] = useState<PreviewDevice>('desktop');
  const [personal, setPersonal] = useState<{ of: string; html: string } | null>(null);
  const shown = html !== null && personal?.of === html ? personal.html : html;
  const canPick = personalize && html !== null && hasPermission(AUDIENCE_PERMS.contactView);
  return (
    <Modal
      open
      width={920}
      title={
        <Flex align="center" gap={16} wrap>
          <span>Preview: {name}</span>
          <DeviceSwitch value={device} onChange={setDevice} />
          {canPick && (
            <PreviewAsContact html={html} onShown={(h) => setPersonal({ of: html, html: h })} />
          )}
        </Flex>
      }
      footer={null}
      onCancel={onClose}
      styles={{ body: { height: '70vh' } }}
    >
      {shown === null ? (
        <Flex justify="center" style={{ padding: 48 }}>
          <Spin />
        </Flex>
      ) : (
        <EmailFrame html={shown} title={`Preview of ${name}`} width={PREVIEW_WIDTH[device]} />
      )}
    </Modal>
  );
}

/** Earlier versions, newest first: look at one and put it back. */
export function VersionHistoryDrawer({
  templateId,
  version,
  canRestore,
  onClose,
  onRestored,
}: {
  templateId: string;
  version: () => number;
  canRestore: boolean;
  onClose: () => void;
  onRestored: (d: TemplateDetail) => void;
}) {
  const toast = useToast();
  const list = useApiQuery(`template-revisions:${templateId}`, (s) =>
    templatesApi.revisions(templateId, s),
  );
  const [chosen, setChosen] = useState<Revision | null>(null);
  const html = useApiQuery(chosen ? `template-revision:${chosen.id}` : null, (s) =>
    templatesApi.revisionHtml(templateId, chosen?.id ?? '', s),
  );
  const [busy, setBusy] = useState(false);

  const restore = async (r: Revision) => {
    setBusy(true);
    try {
      const d = await templatesApi.restore(templateId, r.id, version());
      toast.success(`Version ${r.number} restored.`);
      onRestored(d.data);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not restore this version.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Drawer open size={chosen ? 960 : 420} title="Version history" onClose={onClose}>
      <Typography.Paragraph type="secondary">
        A version is kept each time you press Save, and every 10 minutes while you edit. The latest
        30 are kept.
      </Typography.Paragraph>
      <Flex gap={16} align="stretch" style={{ height: 'calc(100% - 60px)' }}>
        <div style={{ width: 360, flexShrink: 0, overflow: 'auto' }}>
          {list.isLoading ? (
            <Spin />
          ) : (list.data ?? []).length === 0 ? (
            <Empty description="No versions yet" />
          ) : (
            <ul aria-label="Versions" style={{ listStyle: 'none', margin: 0, padding: 0 }}>
              {(list.data ?? []).map((r) => (
                <li key={r.id}>
                  <Flex
                    align="center"
                    gap={8}
                    style={{
                      padding: '8px',
                      borderRadius: 6,
                      background: chosen?.id === r.id ? 'rgba(22,119,255,0.08)' : undefined,
                    }}
                  >
                    <button
                      type="button"
                      onClick={() => setChosen(r)}
                      aria-label={`Show version ${r.number}`}
                      style={{ all: 'unset', cursor: 'pointer', flex: 1, minWidth: 0 }}
                    >
                      <Typography.Text strong={chosen?.id === r.id}>
                        Version {r.number}
                      </Typography.Text>
                      <br />
                      <Typography.Text
                        type="secondary"
                        className="tabular"
                        style={{ fontSize: 12 }}
                      >
                        {formatDateTime(r.savedAt)} · {r.savedByName} · {formatBytes(r.htmlBytes)}
                      </Typography.Text>
                    </button>
                    {canRestore && (
                      <Popconfirm
                        title={`Restore version ${r.number}?`}
                        description="What you have now is kept as a version first."
                        okText="Restore"
                        onConfirm={() => void restore(r)}
                      >
                        <Button
                          size="small"
                          loading={busy}
                          aria-label={`Restore version ${r.number}`}
                        >
                          Restore
                        </Button>
                      </Popconfirm>
                    )}
                  </Flex>
                </li>
              ))}
            </ul>
          )}
        </div>
        {chosen && (
          <div style={{ flex: 1, minWidth: 0 }}>
            {html.data ? (
              <EmailFrame html={html.data.html} title={`Version ${chosen.number}`} />
            ) : (
              <Spin />
            )}
          </div>
        )}
      </Flex>
    </Drawer>
  );
}

type CodeStart = 'starter' | 'file' | 'paste';

/** Own HTML: start from a simple layout, an .html file or pasted code. */
export function CodeYourOwnDialog({
  onClose,
  onCreate,
}: {
  onClose: () => void;
  onCreate: (html: string, name: string) => Promise<void>;
}) {
  const [name, setName] = useState(DEFAULT_TEMPLATE_NAME);
  const [nameTyped, setNameTyped] = useState(false);
  const [start, setStart] = useState<CodeStart>('starter');
  const [pasted, setPasted] = useState('');
  const [file, setFile] = useState<{ name: string; html: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const html = start === 'starter' ? STARTER_HTML : start === 'file' ? (file?.html ?? '') : pasted;
  const ready = start === 'starter' || html.trim().length > 0;

  const submit = async () => {
    if (!name.trim()) {
      setError('Give the template a name.');
      return;
    }
    if (byteSize(html) > MAX_HTML_BYTES) {
      setError('This HTML is larger than 1 MB. Emails that big cannot be sent.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await onCreate(html, name.trim());
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The template could not be created.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Code your own"
      okText="Continue"
      okButtonProps={{ disabled: !ready, loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
        title="Templates written in HTML stay in the code editor. They cannot be opened in the drag-and-drop builder later."
      />
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <TemplateNameField
        value={name}
        onChange={(v) => {
          setName(v);
          setNameTyped(true);
        }}
        onEnter={() => void submit()}
      />
      <Radio.Group
        value={start}
        onChange={(e) => setStart(e.target.value as CodeStart)}
        style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
        aria-label="Start from"
      >
        <Radio value="starter">Start from a simple layout</Radio>
        <Radio value="file">Import an HTML file</Radio>
        <Radio value="paste">Paste HTML</Radio>
      </Radio.Group>
      {start === 'file' && (
        <div style={{ marginTop: 12 }}>
          <Upload
            accept=".html,.htm,text/html"
            maxCount={1}
            showUploadList={false}
            beforeUpload={(f) => {
              void f.text().then((text) => {
                setFile({ name: f.name, html: text });
                // the file's name is a better start than "Untitled template", unless one was typed
                if (!nameTyped)
                  setName(f.name.replace(/\.html?$/i, '').slice(0, MAX_TEMPLATE_NAME));
              });
              return false;
            }}
          >
            <Button icon={<UploadOutlined />}>Choose file</Button>
          </Upload>
          {file && (
            <Typography.Text type="secondary" style={{ marginLeft: 12 }}>
              {file.name} · {formatBytes(byteSize(file.html))}
            </Typography.Text>
          )}
        </div>
      )}
      {start === 'paste' && (
        <Input.TextArea
          aria-label="HTML"
          value={pasted}
          onChange={(e) => setPasted(e.target.value)}
          autoSize={{ minRows: 6, maxRows: 12 }}
          style={{
            marginTop: 12,
            fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
          }}
          placeholder="<!doctype html>…"
        />
      )}
    </Modal>
  );
}

/** The labelled name box used when creating and renaming templates; selects its text on focus. */
function TemplateNameField({
  value,
  onChange,
  onEnter,
  label = 'Template name',
}: {
  value: string;
  onChange: (v: string) => void;
  onEnter: () => void;
  label?: string;
}) {
  const box = useRef<InputRef>(null);
  // select the whole name once the dialog has opened, so typing replaces it
  useEffect(() => {
    const timer = window.setTimeout(() => box.current?.focus({ cursor: 'all' }), 150);
    return () => window.clearTimeout(timer);
  }, []);
  return (
    <div style={{ marginBottom: 16 }}>
      <label htmlFor="template-name" style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}>
        {label}
      </label>
      <Input
        id="template-name"
        ref={box}
        value={value}
        maxLength={MAX_TEMPLATE_NAME}
        onChange={(e) => onChange(e.target.value)}
        onPressEnter={onEnter}
      />
    </div>
  );
}

/** Asks for a template's name: before a new one is created, and to rename one. */
export function TemplateNameDialog({
  title,
  okText,
  initial = DEFAULT_TEMPLATE_NAME,
  label,
  children,
  onSubmit,
  onClose,
}: {
  title: string;
  okText: string;
  initial?: string;
  label?: string;
  /** More fields under the name (for example the category of a new template). */
  children?: ReactNode;
  /** Throws to keep the dialog open with the error. */
  onSubmit: (name: string) => Promise<void>;
  onClose: () => void;
}) {
  const [name, setName] = useState(initial);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    const trimmed = name.trim();
    if (!trimmed) {
      setError(`Give the ${(label ?? 'Template name').split(' ')[0]!.toLowerCase()} a name.`);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await onSubmit(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'That did not work. Try again.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={title}
      okText={okText}
      okButtonProps={{ loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={440}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <TemplateNameField
        value={name}
        onChange={setName}
        onEnter={() => void submit()}
        label={label}
      />
      {children}
    </Modal>
  );
}
