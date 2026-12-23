import {
  DownOutlined,
  AlignLeftOutlined,
  AppstoreOutlined,
  ArrowLeftOutlined,
  BgColorsOutlined,
  BorderOutlined,
  CheckCircleOutlined,
  CloudSyncOutlined,
  CodeOutlined,
  FilterOutlined,
  SafetyCertificateOutlined,
  SaveOutlined,
  ColumnHeightOutlined,
  ExclamationCircleOutlined,
  EyeOutlined,
  FileTextOutlined,
  FontSizeOutlined,
  HistoryOutlined,
  MinusOutlined,
  PictureOutlined,
  RedoOutlined,
  SendOutlined,
  UndoOutlined,
  UnorderedListOutlined,
  WarningOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Badge,
  Button,
  Dropdown,
  Flex,
  Space,
  Spin,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import type { AssetsCustomData, BlocksCustomData } from 'grapesjs';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { SendTestDialog } from '@/features/delivery/SendTestDialog';
import { TEST_EMAIL_PERM } from '@/features/delivery/providerApi';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { BUILDER_BLOCKS, type BlockIcon, type BuilderBlock } from './builderBlocks';
import { createEmailEditor, type EditorDevice, type EmailEditor } from './emailEditor';
import { MediaPickerModal } from './MediaPickerModal';
import { formatBytes } from './mediaApi';
import { DeviceSwitch, PreviewModal, VersionHistoryDrawer } from './TemplateDialogs';
import {
  exitPath,
  byteSize,
  GMAIL_CLIP_BYTES,
  sectionsApi,
  TEMPLATE_PERMS,
  templatesApi,
  type TemplateDetail,
} from './templateApi';
import { SAVE_STATUS_TEXT, useAutosave } from './useAutosave';
import { colorsFromImage, mergeColors } from './imageColors';
import { ImageColorsPanel } from './ImageColorsPanel';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { checkEmail, type EmailIssue } from './emailCheck';
import { EmailCheckPanel } from './EmailCheckPanel';
import { CustomHtmlDialog, InsertVariableDialog, RowRuleDialog } from './PersonalizeDialogs';
import { describeRule, renderForContact, testContact } from './personalize';
import { SavedSections } from './SavedSections';
import { TemplateNameDialog } from './TemplateDialogs';
import { usePersonalizeData } from './usePersonalizeData';

type Panel = 'blocks' | 'layers' | 'style' | 'check';

const ICONS: Record<BlockIcon, ReactNode> = {
  heading: <FontSizeOutlined />,
  paragraph: <AlignLeftOutlined />,
  image: <PictureOutlined />,
  button: <BorderOutlined />,
  divider: <MinusOutlined />,
  spacer: <ColumnHeightOutlined />,
  footer: <FileTextOutlined />,
  html: <CodeOutlined />,
  columns: null,
};

const BY_ID = new Map(BUILDER_BLOCKS.map((b) => [b.id, b]));

/** The little picture of a column block: bars as wide as its columns. */
function Ratio({ ratio }: { ratio: number[] }) {
  const { token } = theme.useToken();
  return (
    <span style={{ display: 'inline-flex', gap: 2, width: 36, height: 14 }} aria-hidden>
      {ratio.map((r, i) => (
        <span
          key={i}
          style={{ flex: r, border: `1.5px solid ${token.colorTextSecondary}`, borderRadius: 2 }}
        />
      ))}
    </span>
  );
}

/** The drag-and-drop email builder for one template (C-02). Saves on its own while people work. */
export function BuilderPage() {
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
  if (detail.data.template.editor === 'CODE') {
    return (
      <div style={{ padding: 48 }}>
        <Alert
          type="info"
          showIcon
          title="This template is written in HTML. Open it in the code editor."
          action={<a href={`/builder/${id}/code`}>Open</a>}
        />
      </div>
    );
  }
  return <Builder key={id} initial={detail.data} />;
}

function Builder({ initial }: { initial: TemplateDetail }) {
  const { token } = theme.useToken();
  const toast = useToast();
  const navigate = useNavigate();
  const exit = exitPath(initial.template);
  const { hasPermission, user } = useAuth();
  const [sendingTest, setSendingTest] = useState(false);
  const id = initial.template.id;
  const version = useRef(initial.template.version);
  const [name, setName] = useState(initial.template.name);
  const [panel, setPanel] = useState<Panel>('blocks');
  const [device, setDevice] = useState<EditorDevice>('desktop');
  const [ready, setReady] = useState(false);
  const [history, setHistory] = useState({ undo: false, redo: false });
  const [selected, setSelected] = useState<{ name: string; type: string } | null>(null);
  const [blocks, setBlocks] = useState<BlocksCustomData | null>(null);
  const [assets, setAssets] = useState<AssetsCustomData | null>(null);
  const [preview, setPreview] = useState<string | null>(null);
  const [showHistory, setShowHistory] = useState(false);
  const [problems, setProblems] = useState<string[]>([]);
  const [bytes, setBytes] = useState(initial.template.htmlBytes);
  const personalize = usePersonalizeData();
  const [insertVariable, setInsertVariable] = useState<((token: string) => void) | null>(null);
  const [ruleOpen, setRuleOpen] = useState(false);
  const [ruleTick, setRuleTick] = useState(0);
  const [rawHtml, setRawHtml] = useState<string | null>(null);
  const [sectionMjml, setSectionMjml] = useState<string | null>(null);
  const [sectionsKey, setSectionsKey] = useState(0);
  const [issues, setIssues] = useState<EmailIssue[]>([]);

  const canvas = useRef<HTMLDivElement>(null);
  const layers = useRef<HTMLDivElement>(null);
  const styles = useRef<HTMLDivElement>(null);
  const traits = useRef<HTMLDivElement>(null);
  const editor = useRef<EmailEditor | null>(null);

  const save = useCallback(
    async (checkpoint: boolean) => {
      const ed = editor.current;
      if (!ed) return;
      const c = ed.content();
      setProblems(c.problems);
      const r = await templatesApi.save(
        id,
        version.current,
        { project: c.project, mjml: c.mjml, html: c.html },
        checkpoint,
      );
      version.current = r.data.version;
      setBytes(r.data.htmlBytes);
    },
    [id],
  );
  const autosave = useAutosave(save);
  /** Saves now, with the text being edited (and any variable just inserted there) taken in first. */
  const saveNow = async (checkpoint?: boolean) => {
    await editor.current?.flush();
    return autosave.saveNow(checkpoint);
  };
  const changedRef = useRef(autosave.changed);
  changedRef.current = autosave.changed;
  // colors of the images in the email, read again a moment after the email changes
  const [changeTick, setChangeTick] = useState(0);
  const colorTick = useDebouncedValue(changeTick, 800);
  const [imageColors, setImageColors] = useState<string[]>([]);

  useEffect(() => {
    if (!canvas.current || !layers.current || !styles.current || !traits.current) return undefined;
    const ed = createEmailEditor({
      mounts: {
        canvas: canvas.current,
        layers: layers.current,
        styles: styles.current,
        traits: traits.current,
      },
      project: initial.project,
      mjml: initial.mjml,
      onChange: () => {
        changedRef.current();
        setChangeTick((t) => t + 1);
      },
      onBlocks: setBlocks,
      onAssets: (data) => setAssets(data.open ? data : null),
      onHistory: setHistory,
      onSelect: (n, t) => setSelected(n && t ? { name: n, type: t } : null),
      onVariable: (insert) => setInsertVariable(() => insert),
      onReady: () => setReady(true),
    });
    editor.current = ed;
    return () => {
      editor.current = null;
      ed.destroy();
    };
    // the editor is made once per template; later content comes from the editor itself
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!ready) return undefined;
    const sources = (editor.current?.imageSources() ?? []).slice(0, 10);
    let live = true;
    void Promise.all(sources.map(colorsFromImage)).then((lists) => {
      if (live) setImageColors(mergeColors(lists));
    });
    return () => {
      live = false;
    };
  }, [ready, colorTick]);

  // "Check email", again a moment after each change
  useEffect(() => {
    const ed = editor.current;
    if (!ready || !ed) return;
    const c = ed.content();
    setIssues(
      checkEmail({
        parts: ed.checkParts(),
        html: c.html,
        htmlBytes: byteSize(c.html),
        known: personalize.known,
        customFieldsKnown: personalize.customFieldsKnown,
      }),
    );
  }, [ready, colorTick, personalize]);
  const errorCount = issues.filter((i) => i.level === 'error').length;

  // the selected row's rule: undefined when no row is selected
  const rowRule = selected ? editor.current?.rowRule() : undefined;
  void ruleTick;

  const rename = async (next: string) => {
    const n = next.trim();
    if (!n || n === name) return;
    try {
      await saveNow();
      const r = await templatesApi.rename(id, version.current, n);
      version.current = r.data.version;
      setName(r.data.name);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not rename the template.');
    }
  };

  const saveAndExit = async () => {
    if (await saveNow(true)) {
      toast.success(`${name} saved.`);
      navigate(exit.to);
    }
  };

  const openPreview = async () => {
    await editor.current?.flush();
    const c = editor.current?.content();
    if (c) setPreview(c.html);
  };

  const status = autosave.status;
  const statusIcon =
    status === 'saved' ? (
      <CheckCircleOutlined style={{ color: token.colorSuccess }} />
    ) : status === 'error' || status === 'conflict' ? (
      <ExclamationCircleOutlined style={{ color: token.colorError }} />
    ) : (
      <CloudSyncOutlined />
    );

  const rail: { key: Panel; label: string; icon: ReactNode }[] = [
    { key: 'blocks', label: 'Blocks', icon: <AppstoreOutlined /> },
    { key: 'layers', label: 'Layers', icon: <UnorderedListOutlined /> },
    { key: 'style', label: 'Style', icon: <BgColorsOutlined /> },
    {
      key: 'check',
      label: 'Check',
      icon: (
        <Badge count={errorCount} size="small" offset={[4, -2]}>
          <SafetyCertificateOutlined style={{ fontSize: 18, color: 'inherit' }} />
        </Badge>
      ),
    },
  ];

  const blockTiles = (category: BuilderBlock['category']) =>
    (blocks?.blocks ?? [])
      .filter((b) => BY_ID.get(b.getId())?.category === category)
      .map((b) => {
        const def = BY_ID.get(b.getId());
        if (!def) return null;
        return (
          <button
            key={def.id}
            type="button"
            draggable
            className="mp-block mp-focus"
            aria-label={category === 'Columns' ? `Add ${def.label} columns` : `Add ${def.label}`}
            onDragStart={(e) => blocks?.dragStart(b, e.nativeEvent)}
            onDragEnd={() => blocks?.dragStop(false)}
            onClick={() => editor.current?.add(def.id)}
            style={{
              all: 'unset',
              boxSizing: 'border-box',
              cursor: 'grab',
              display: 'flex',
              flexDirection: category === 'Columns' ? 'row' : 'column',
              alignItems: 'center',
              justifyContent: category === 'Columns' ? 'flex-start' : 'center',
              gap: category === 'Columns' ? 8 : 6,
              padding: category === 'Columns' ? '6px 10px' : '14px 4px',
              border: `1px solid ${token.colorBorderSecondary}`,
              borderRadius: token.borderRadius,
              background: token.colorBgContainer,
              fontSize: 12,
              color: token.colorText,
            }}
          >
            {def.ratio ? (
              <Ratio ratio={def.ratio} />
            ) : (
              <span style={{ fontSize: 18 }}>{ICONS[def.icon]}</span>
            )}
            {def.label}
          </button>
        );
      });

  return (
    <Flex vertical style={{ height: 'var(--mp-vh, 100vh)', background: token.colorBgLayout }}>
      {/* top bar */}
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
            onClick={() => void saveNow().then(() => navigate(exit.to))}
          />
        </Tooltip>
        <Typography.Title
          level={5}
          style={{ margin: 0, maxWidth: 360 }}
          editable={{
            onChange: (v) => void rename(v),
            tooltip: 'Rename',
            maxLength: 200,
            triggerType: ['icon', 'text'],
          }}
        >
          {name}
        </Typography.Title>
        <Flex align="center" gap={6} role="status" aria-live="polite">
          {statusIcon}
          <Typography.Text
            type={status === 'error' || status === 'conflict' ? 'danger' : 'secondary'}
          >
            {SAVE_STATUS_TEXT[status]}
          </Typography.Text>
          {status === 'error' && (
            <Button size="small" type="link" onClick={() => void saveNow()}>
              Try again
            </Button>
          )}
        </Flex>
        <div style={{ flex: 1 }} />
        <Tooltip
          title={bytes > GMAIL_CLIP_BYTES ? 'Gmail cuts emails larger than 102 KB' : 'Email size'}
        >
          <Tag
            icon={bytes > GMAIL_CLIP_BYTES ? <WarningOutlined /> : undefined}
            color={bytes > GMAIL_CLIP_BYTES ? 'warning' : undefined}
          >
            {formatBytes(bytes)}
          </Tag>
        </Tooltip>
        {problems.length > 0 && (
          <Tooltip title={problems.slice(0, 5).join('\n')}>
            <Tag color="warning" icon={<WarningOutlined />}>
              {problems.length} layout {problems.length === 1 ? 'warning' : 'warnings'}
            </Tag>
          </Tooltip>
        )}
        <Tooltip title="Undo">
          <Button
            aria-label="Undo"
            icon={<UndoOutlined />}
            disabled={!history.undo}
            onClick={() => editor.current?.undo()}
          />
        </Tooltip>
        <Tooltip title="Redo">
          <Button
            aria-label="Redo"
            icon={<RedoOutlined />}
            disabled={!history.redo}
            onClick={() => editor.current?.redo()}
          />
        </Tooltip>
        <DeviceSwitch
          value={device}
          onChange={(d) => {
            setDevice(d);
            editor.current?.setDevice(d);
          }}
        />
        <Button icon={<EyeOutlined />} onClick={() => void openPreview()} disabled={!ready}>
          Preview
        </Button>
        <Tooltip title="Version history">
          <Button
            aria-label="Version history"
            icon={<HistoryOutlined />}
            onClick={() => void saveNow().then(() => setShowHistory(true))}
          />
        </Tooltip>
        {hasPermission(TEST_EMAIL_PERM) && (
          <Button
            icon={<SendOutlined />}
            onClick={() => void editor.current?.flush().then(() => setSendingTest(true))}
          >
            Send test
          </Button>
        )}
        <Space.Compact>
          <Button
            type="primary"
            disabled={status === 'conflict'}
            onClick={() => void saveAndExit()}
          >
            Save and exit
          </Button>
          <Dropdown
            disabled={status === 'conflict'}
            menu={{
              items: [{ key: 'save', label: 'Save and keep editing' }],
              onClick: () =>
                void saveNow(true).then((ok) => ok && toast.success('Saved. A version was kept.')),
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

      <Flex style={{ flex: 1, minHeight: 0 }}>
        {/* left rail */}
        <nav
          aria-label="Builder panels"
          style={{
            width: 72,
            background: token.colorBgContainer,
            borderRight: `1px solid ${token.colorBorderSecondary}`,
            paddingTop: 8,
          }}
        >
          {rail.map((r) => (
            <button
              key={r.key}
              type="button"
              className="mp-focus"
              aria-pressed={panel === r.key}
              aria-label={
                r.key === 'check' && errorCount ? `Check (${errorCount} errors)` : r.label
              }
              onClick={() => setPanel(r.key)}
              style={{
                all: 'unset',
                cursor: 'pointer',
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                gap: 4,
                width: '100%',
                padding: '10px 0',
                fontSize: 12,
                color: panel === r.key ? token.colorPrimary : token.colorTextSecondary,
                background: panel === r.key ? token.colorPrimaryBg : undefined,
              }}
            >
              <span style={{ fontSize: 18 }}>{r.icon}</span>
              {r.label}
            </button>
          ))}
        </nav>

        {/* panel */}
        <aside
          aria-label={rail.find((r) => r.key === panel)?.label}
          className="mp-builder-panel"
          style={{
            width: 300,
            overflow: 'auto',
            background: token.colorBgContainer,
            borderRight: `1px solid ${token.colorBorderSecondary}`,
            padding: 16,
          }}
        >
          <div hidden={panel !== 'blocks'}>
            <Typography.Title level={5} style={{ marginTop: 0, marginBottom: 2 }}>
              Content blocks
            </Typography.Title>
            <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
              Drag a block into the email, or click it to add it below what is selected.
            </Typography.Paragraph>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
              {blockTiles('Content')}
            </div>
            <Typography.Title level={5} style={{ marginTop: 20, marginBottom: 2 }}>
              Columns
            </Typography.Title>
            <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
              Add a row with columns, then drop content into them.
            </Typography.Paragraph>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: 8 }}>
              {blockTiles('Columns')}
            </div>
            <SavedSections
              reloadKey={sectionsKey}
              canDelete={hasPermission(TEMPLATE_PERMS.delete)}
              onAdd={(mjml) => editor.current?.addSection(mjml)}
            />
          </div>
          <div hidden={panel !== 'layers'}>
            <Typography.Title level={5} style={{ marginTop: 0 }}>
              Layers
            </Typography.Title>
            <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
              Every row, column and block in the email. Drag to reorder; click to select.
            </Typography.Paragraph>
            <div ref={layers} className="mp-gjs-panel" />
          </div>
          <div hidden={panel !== 'style'}>
            <Typography.Title level={5} style={{ marginTop: 0 }}>
              {selected ? `Style: ${selected.name}` : 'Style'}
            </Typography.Title>
            {!selected && (
              <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
                Select something in the email to change its settings and look.
              </Typography.Paragraph>
            )}
            {selected?.type === 'mj-image' && (
              <Button
                block
                icon={<PictureOutlined />}
                onClick={() => editor.current?.chooseImage()}
                style={{ marginBottom: 12 }}
              >
                Choose image
              </Button>
            )}
            {selected?.type === 'mj-raw' && (
              <Button
                block
                icon={<CodeOutlined />}
                onClick={() => setRawHtml(editor.current?.rawHtml() ?? '')}
                style={{ marginBottom: 12 }}
              >
                Edit HTML
              </Button>
            )}
            {rowRule !== undefined && (
              <Flex vertical gap={8} style={{ marginBottom: 12 }}>
                {rowRule && <Alert type="info" showIcon title={describeRule(rowRule)} />}
                <Button block icon={<FilterOutlined />} onClick={() => setRuleOpen(true)}>
                  {rowRule ? 'Change who sees this row' : 'Show or hide this row'}
                </Button>
                {hasPermission(TEMPLATE_PERMS.create) && (
                  <Button
                    block
                    icon={<SaveOutlined />}
                    onClick={() => setSectionMjml(editor.current?.rowMjml() ?? null)}
                  >
                    Save row as section
                  </Button>
                )}
              </Flex>
            )}
            <ImageColorsPanel
              colors={imageColors}
              selectedType={selected?.type ?? null}
              onApply={(attribute, hex) => editor.current?.applyColor(attribute, hex)}
            />
            <div ref={traits} className="mp-gjs-panel" />
            <div ref={styles} className="mp-gjs-panel" />
          </div>
          <div hidden={panel !== 'check'}>
            <EmailCheckPanel issues={issues} onShow={(cid) => editor.current?.selectPart(cid)} />
          </div>
        </aside>

        {/* canvas */}
        <main aria-label="Email" style={{ flex: 1, minWidth: 0, position: 'relative' }}>
          {!ready && (
            <Flex
              justify="center"
              align="center"
              style={{ position: 'absolute', inset: 0, zIndex: 1 }}
            >
              <Spin size="large" aria-label="Loading the builder" />
            </Flex>
          )}
          <div ref={canvas} style={{ height: '100%' }} />
        </main>
      </Flex>

      {assets && (
        <MediaPickerModal
          onClose={() => {
            assets.close();
            setAssets(null);
          }}
          onChoose={(a) => {
            const target = assets.options?.target as
              | {
                  getAttributes: () => Record<string, string>;
                  addAttributes: (x: object) => void;
                  set: (k: string, v: string) => void;
                }
              | undefined;
            // keep the image in the asset list; the source is set here because the default select
            // callback does not update MJML images
            assets.am.add({ src: a.url, name: a.name });
            if (target) {
              target.addAttributes({
                src: a.url,
                ...(a.altText && !target.getAttributes().alt ? { alt: a.altText } : {}),
              });
              target.set('src', a.url);
            }
            assets.close();
            setAssets(null);
          }}
        />
      )}
      {preview !== null && (
        <PreviewModal html={preview} name={name} personalize onClose={() => setPreview(null)} />
      )}
      {insertVariable && (
        <InsertVariableDialog
          variables={personalize.variables}
          onClose={() => setInsertVariable(null)}
          onInsert={(token) => {
            insertVariable(token);
            setInsertVariable(null);
          }}
        />
      )}
      {ruleOpen && (
        <RowRuleDialog
          rule={rowRule ?? null}
          variables={personalize.variables}
          tags={personalize.tags}
          lists={personalize.lists}
          onClose={() => setRuleOpen(false)}
          onSave={(rule) => {
            editor.current?.setRowRule(rule);
            setRuleTick((t) => t + 1);
            setRuleOpen(false);
          }}
        />
      )}
      {rawHtml !== null && (
        <CustomHtmlDialog
          html={rawHtml}
          onClose={() => setRawHtml(null)}
          onSave={(html) => {
            editor.current?.setRawHtml(html);
            setRawHtml(null);
          }}
        />
      )}
      {sectionMjml !== null && (
        <TemplateNameDialog
          title="Save row as section"
          okText="Save"
          label="Section name"
          initial="Untitled section"
          onClose={() => setSectionMjml(null)}
          onSubmit={async (sectionName) => {
            await sectionsApi.create(sectionName, sectionMjml);
            toast.success(`${sectionName} saved. Find it under Saved sections in Blocks.`);
            setSectionsKey((k) => k + 1);
            setSectionMjml(null);
          }}
        />
      )}
      {showHistory && (
        <VersionHistoryDrawer
          templateId={id}
          version={() => version.current}
          canRestore={hasPermission(TEMPLATE_PERMS.update)}
          onClose={() => setShowHistory(false)}
          onRestored={(d) => {
            version.current = d.template.version;
            editor.current?.load(d.project, d.mjml);
            setShowHistory(false);
          }}
        />
      )}
      {sendingTest && (
        <SendTestDialog
          subject={name}
          html={() =>
            renderForContact(
              editor.current?.content().html ?? '',
              testContact(user?.name, user?.email),
            )
          }
          onClose={() => setSendingTest(false)}
        />
      )}
    </Flex>
  );
}
