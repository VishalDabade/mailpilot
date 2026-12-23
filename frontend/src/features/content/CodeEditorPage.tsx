import {
  DownOutlined,
  ArrowLeftOutlined,
  CheckCircleOutlined,
  CloudSyncOutlined,
  ExclamationCircleOutlined,
  HistoryOutlined,
  SendOutlined,
  UploadOutlined,
  WarningOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Dropdown,
  Flex,
  Space,
  Spin,
  Tag,
  Tooltip,
  Typography,
  Upload,
  theme,
} from 'antd';
import { useCallback, useEffect, useRef, useState } from 'react';
import { SendTestDialog } from '@/features/delivery/SendTestDialog';
import { TEST_EMAIL_PERM } from '@/features/delivery/providerApi';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { formatBytes } from './mediaApi';
import { InsertVariableDialog, PreviewAsContact } from './PersonalizeDialogs';
import { renderForContact, testContact, type PersonalizeContact } from './personalize';
import { usePersonalizeData } from './usePersonalizeData';
import { DeviceSwitch, EmailFrame, VersionHistoryDrawer } from './TemplateDialogs';
import {
  exitPath,
  byteSize,
  GMAIL_CLIP_BYTES,
  MAX_HTML_BYTES,
  PREVIEW_WIDTH,
  type PreviewDevice,
  TEMPLATE_PERMS,
  templatesApi,
  type TemplateDetail,
} from './templateApi';
import { SAVE_STATUS_TEXT, useAutosave } from './useAutosave';

const MONO = 'ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace';

/** Own HTML: the code on the right, the email as it will look on the left. Saves on its own. */
export function CodeEditorPage() {
  const { id = '' } = useParams();
  const detail = useApiQuery(`template:${id}`, (s) => templatesApi.get(id, s));
  if (detail.error && !detail.data) {
    return (
      <div style={{ padding: 48 }}>
        <ErrorState error={detail.error} onRetry={detail.reload} />
      </div>
    );
  }
  if (!detail.data) {
    return (
      <Flex justify="center" align="center" style={{ height: 'var(--mp-vh, 100vh)' }}>
        <Spin size="large" aria-label="Loading template" />
      </Flex>
    );
  }
  return <CodeEditor key={id} initial={detail.data} />;
}

function CodeEditor({ initial }: { initial: TemplateDetail }) {
  const { token } = theme.useToken();
  const toast = useToast();
  const navigate = useNavigate();
  const exit = exitPath(initial.template);
  const { hasPermission, user } = useAuth();
  const [sendingTest, setSendingTest] = useState(false);
  const id = initial.template.id;
  const version = useRef(initial.template.version);
  const [name, setName] = useState(initial.template.name);
  const [html, setHtml] = useState(initial.html);
  const htmlRef = useRef(html);
  htmlRef.current = html;
  const shown = useDebouncedValue(html, 400);
  const [device, setDevice] = useState<PreviewDevice>('desktop');
  const [showHistory, setShowHistory] = useState(false);
  const personalize = usePersonalizeData();
  const [choosingVariable, setChoosingVariable] = useState(false);
  // the preview as one contact gets the email: their values, or each fallback
  const [previewContact, setPreviewContact] = useState<PersonalizeContact | null>(null);
  const code = useRef<HTMLTextAreaElement>(null);
  const bytes = byteSize(html);
  const tooBig = bytes > MAX_HTML_BYTES;

  const save = useCallback(
    async (checkpoint: boolean) => {
      const r = await templatesApi.save(
        id,
        version.current,
        { project: null, mjml: null, html: htmlRef.current },
        checkpoint,
      );
      version.current = r.data.version;
    },
    [id],
  );
  const autosave = useAutosave(save);
  const first = useRef(true);
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    if (!tooBig) autosave.changed();
    // autosave on each change of the HTML only; `autosave` and `tooBig` follow from it
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [html]);

  const rename = async (next: string) => {
    const n = next.trim();
    if (!n || n === name) return;
    try {
      await autosave.saveNow();
      const r = await templatesApi.rename(id, version.current, n);
      version.current = r.data.version;
      setName(r.data.name);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not rename the template.');
    }
  };

  const saveAndExit = async () => {
    if (await autosave.saveNow(true)) {
      toast.success(`${name} saved.`);
      navigate(exit.to);
    }
  };

  const status = autosave.status;
  const lines = html.split('\n').length;

  return (
    <Flex vertical style={{ height: 'var(--mp-vh, 100vh)', background: token.colorBgLayout }}>
      <Flex
        align="center"
        gap={12}
        wrap
        style={{
          padding: '8px 16px',
          background: token.colorBgContainer,
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
        }}
      >
        <Tooltip title={exit.label}>
          <Button
            type="text"
            icon={<ArrowLeftOutlined />}
            aria-label={exit.label}
            onClick={() => void autosave.saveNow().then(() => navigate(exit.to))}
          />
        </Tooltip>
        <Typography.Title
          level={5}
          style={{ margin: 0, maxWidth: 360 }}
          editable={{ onChange: (v) => void rename(v), tooltip: 'Rename', maxLength: 200 }}
        >
          {name}
        </Typography.Title>
        <Tag>Own HTML</Tag>
        <Flex align="center" gap={6} role="status" aria-live="polite">
          {status === 'saved' ? (
            <CheckCircleOutlined style={{ color: token.colorSuccess }} />
          ) : status === 'error' || status === 'conflict' ? (
            <ExclamationCircleOutlined style={{ color: token.colorError }} />
          ) : (
            <CloudSyncOutlined />
          )}
          <Typography.Text
            type={status === 'error' || status === 'conflict' ? 'danger' : 'secondary'}
          >
            {tooBig ? 'Not saved: larger than 1 MB' : SAVE_STATUS_TEXT[status]}
          </Typography.Text>
          {status === 'error' && autosave.error && (
            <Tooltip title={autosave.error}>
              <Button size="small" type="link" onClick={() => void autosave.saveNow()}>
                Try again
              </Button>
            </Tooltip>
          )}
        </Flex>
        <div style={{ flex: 1 }} />
        <Tooltip
          title={bytes > GMAIL_CLIP_BYTES ? 'Gmail cuts emails larger than 102 KB' : 'Email size'}
        >
          <Tag
            icon={bytes > GMAIL_CLIP_BYTES ? <WarningOutlined /> : undefined}
            color={tooBig ? 'error' : bytes > GMAIL_CLIP_BYTES ? 'warning' : undefined}
          >
            {formatBytes(bytes)}
          </Tag>
        </Tooltip>
        <DeviceSwitch value={device} onChange={setDevice} />
        <Upload
          accept=".html,.htm,text/html"
          showUploadList={false}
          beforeUpload={(f) => {
            void f.text().then((text) => setHtml(text));
            return false;
          }}
        >
          <Button icon={<UploadOutlined />}>Import file</Button>
        </Upload>
        <Tooltip title="Version history">
          <Button
            aria-label="Version history"
            icon={<HistoryOutlined />}
            onClick={() => void autosave.saveNow().then(() => setShowHistory(true))}
          />
        </Tooltip>
        {hasPermission(TEST_EMAIL_PERM) && (
          <Button icon={<SendOutlined />} onClick={() => setSendingTest(true)}>
            Send test
          </Button>
        )}
        <Space.Compact>
          <Button
            type="primary"
            disabled={status === 'conflict' || tooBig}
            onClick={() => void saveAndExit()}
          >
            Save and exit
          </Button>
          <Dropdown
            disabled={status === 'conflict' || tooBig}
            menu={{
              items: [{ key: 'save', label: 'Save and keep editing' }],
              onClick: () =>
                void autosave
                  .saveNow(true)
                  .then((ok) => ok && toast.success('Saved. A version was kept.')),
            }}
          >
            <Button type="primary" icon={<DownOutlined />} aria-label="More save options" />
          </Dropdown>
        </Space.Compact>
      </Flex>
      {status === 'conflict' && (
        <Alert
          type="error"
          banner
          title="Someone else changed this template, so your changes since then were not saved."
          action={
            <Button size="small" onClick={() => window.location.reload()}>
              Reload
            </Button>
          }
        />
      )}
      {status === 'error' && autosave.error && <Alert type="error" banner title={autosave.error} />}

      <Flex style={{ flex: 1, minHeight: 0 }}>
        <section
          aria-label="Preview"
          style={{ flex: 1, minWidth: 0, padding: 16, overflow: 'auto' }}
        >
          {personalize.canPreviewContacts && (
            <Flex justify="flex-end" style={{ marginBottom: 12 }}>
              <PreviewAsContact html={shown} onContact={setPreviewContact} />
            </Flex>
          )}
          <EmailFrame
            html={previewContact ? renderForContact(shown, previewContact) : shown}
            title={`Preview of ${name}`}
            width={PREVIEW_WIDTH[device]}
          />
        </section>
        <section
          aria-label="Code"
          style={{
            flex: 1,
            minWidth: 0,
            display: 'flex',
            flexDirection: 'column',
            borderLeft: `1px solid ${token.colorBorderSecondary}`,
            background: token.colorBgContainer,
          }}
        >
          <Flex
            justify="space-between"
            style={{ padding: '6px 12px', borderBottom: `1px solid ${token.colorBorderSecondary}` }}
          >
            <Typography.Text strong>HTML</Typography.Text>
            <Space size={12}>
              <Typography.Text type="secondary" className="tabular">
                {lines.toLocaleString()} lines
              </Typography.Text>
              <Button size="small" onClick={() => setChoosingVariable(true)}>
                Insert variable
              </Button>
            </Space>
          </Flex>
          <textarea
            ref={code}
            aria-label="HTML code"
            spellCheck={false}
            value={html}
            onChange={(e) => setHtml(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Tab') {
                e.preventDefault();
                const t = e.currentTarget;
                const { selectionStart: a, selectionEnd: b } = t;
                const next = `${html.slice(0, a)}  ${html.slice(b)}`;
                setHtml(next);
                requestAnimationFrame(() => {
                  t.selectionStart = t.selectionEnd = a + 2;
                });
              }
              if ((e.ctrlKey || e.metaKey) && e.key === 's') {
                e.preventDefault();
                void autosave
                  .saveNow(true)
                  .then((ok) => ok && toast.success('Saved. A version was kept.'));
              }
            }}
            style={{
              flex: 1,
              resize: 'none',
              border: 0,
              outline: 'none',
              padding: 12,
              fontFamily: MONO,
              fontSize: 13,
              lineHeight: 1.5,
              tabSize: 2,
              whiteSpace: 'pre',
              background: token.colorBgContainer,
              color: token.colorText,
            }}
          />
        </section>
      </Flex>
      {showHistory && (
        <VersionHistoryDrawer
          templateId={id}
          version={() => version.current}
          canRestore={hasPermission(TEMPLATE_PERMS.update)}
          onClose={() => setShowHistory(false)}
          onRestored={(d) => {
            version.current = d.template.version;
            first.current = true;
            setHtml(d.html);
            setShowHistory(false);
          }}
        />
      )}
      {choosingVariable && (
        <InsertVariableDialog
          variables={personalize.variables}
          onClose={() => setChoosingVariable(false)}
          onInsert={(variable) => {
            setChoosingVariable(false);
            // at the cursor (or in place of the selected text); the end when the code was never clicked
            const t = code.current;
            const a = t ? t.selectionStart : html.length;
            const b = t ? t.selectionEnd : html.length;
            setHtml(`${html.slice(0, a)}${variable}${html.slice(b)}`);
            requestAnimationFrame(() => {
              t?.focus();
              if (t) t.selectionStart = t.selectionEnd = a + variable.length;
            });
          }}
        />
      )}
      {sendingTest && (
        <SendTestDialog
          subject={name}
          html={() => renderForContact(htmlRef.current, testContact(user?.name, user?.email))}
          onClose={() => setSendingTest(false)}
        />
      )}
    </Flex>
  );
}
