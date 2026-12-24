/**
 * The drag-and-drop email editor: GrapesJS with its MJML plugin, behind a small interface so the builder
 * page stays plain React (and testable without a browser canvas). GrapesJS draws the canvas, the layer
 * list and the style and settings panels into the elements given; blocks and images use our own panels.
 */
import grapesjs, {
  type AssetsCustomData,
  type Block,
  type BlocksCustomData,
  type Component,
  type Editor,
  type ProjectData,
} from 'grapesjs';
import grapesjsMjml from 'grapesjs-mjml';
import 'grapesjs/dist/css/grapes.min.css';
import { BUILDER_BLOCKS, IMAGE_PLACEHOLDER, isPlaceholder, STARTER_MJML } from './builderBlocks';
import type { CheckPart } from './emailCheck';
import { describeRule, RULE_END, ruleStart, type ContentRule } from './personalize';
import type { PreviewDevice } from './templateApi';

export interface EditorMounts {
  canvas: HTMLElement;
  layers: HTMLElement;
  styles: HTMLElement;
  traits: HTMLElement;
}

export interface EditorContent {
  project: string;
  mjml: string;
  html: string;
  /** What MJML said it could not lay out as asked. */
  problems: string[];
}

export type EditorDevice = PreviewDevice;

export interface EmailEditorOptions {
  mounts: EditorMounts;
  /** Saved project data (JSON text); a new template starts from the starter email. */
  project: string | null;
  /** Without project data: MJML to start from (a starter design); otherwise the starter email. */
  mjml?: string | null;
  onChange: () => void;
  onBlocks: (data: BlocksCustomData) => void;
  onAssets: (data: AssetsCustomData) => void;
  onHistory: (state: { undo: boolean; redo: boolean }) => void;
  /** The selected part's name and type, or nulls when nothing is selected. */
  onSelect: (name: string | null, type: string | null) => void;
  /** "Insert variable" in the text toolbar: show the picker, then call insert with the variable. */
  onVariable: (insert: (token: string) => void) => void;
  onReady?: () => void;
}

export interface EmailEditor {
  content: () => EditorContent;
  /**
   * Ends the editing of a text, so what was typed or inserted there (such as a variable) is in the design.
   * Until then the editor keeps it in the text box only, and content() would miss it.
   */
  flush: () => Promise<void>;
  undo: () => void;
  redo: () => void;
  setDevice: (d: EditorDevice) => void;
  /** Adds a block without dragging: into the selected column, or as a new row at the end. */
  add: (blockId: string) => void;
  /** Opens the image picker for the selected image. */
  chooseImage: () => void;
  /** Sources of the images in the email (placeholders left out), for reading their colors. */
  imageSources: () => string[];
  /** Sets a color attribute (such as background-color) on the selected part. */
  applyColor: (attribute: string, hex: string) => void;
  /** Adds a saved section (MJML of one row) below the selected row, or at the end. */
  addSection: (mjml: string) => void;
  /** The row of what is selected, as MJML, to save it as a section; null when none. */
  rowMjml: () => string | null;
  /** The rule of the selected row: undefined when no row is selected, null when it has none. */
  rowRule: () => ContentRule | null | undefined;
  setRowRule: (rule: ContentRule | null) => void;
  /** The HTML of the selected Custom HTML block, or null when another part is selected. */
  rawHtml: () => string | null;
  setRawHtml: (html: string) => void;
  /** The parts "Check email" looks at. */
  checkParts: () => CheckPart[];
  /** Selects a part found by the check and scrolls to it. */
  selectPart: (cid: string) => void;
  /** Replaces everything, as when an earlier version is restored. */
  load: (project: string | null, mjml?: string | null) => void;
  destroy: () => void;
  /** For the browser checks only. */
  raw: Editor;
}

/** Where a row keeps its rule (saved with the project, not in the MJML attributes). */
const RULE_PROP = 'mp-rule';
const CHECKED_TYPES = ['mj-button', 'mj-image', 'mj-text', 'mj-raw'];

/** Rows with a rule get a dashed outline and their rule as a label in the canvas (not in the email). */
const CANVAS_CSS = `
[data-mp-rule] { outline: 2px dashed #1677ff; outline-offset: -2px; position: relative; }
[data-mp-rule]::before {
  content: attr(data-mp-rule); position: absolute; top: 0; left: 0; z-index: 2; max-width: 90%;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; pointer-events: none;
  background: #1677ff; color: #fff; font: 600 11px/1.7 Arial, sans-serif; padding: 0 8px;
  border-radius: 0 0 4px 0;
}`;

/** Rows and other top-level parts of an email; anything else dropped on the email is put in a new row. */
const ROW_TYPES = new Set(['mj-section', 'mj-wrapper', 'mj-hero', 'mj-raw']);

function parseProject(project: string | null): ProjectData | null {
  if (!project) return null;
  try {
    return JSON.parse(project) as ProjectData;
  } catch {
    return null;
  }
}

/**
 * A block dropped straight on the email body (not in a column) gets a one-column row around it.
 * The row is built in one step: moving content into a freshly added, empty row breaks the MJML view.
 * Returns the content in its new place.
 */
function wrapLooseContent(component: Component | undefined): Component | undefined {
  const parent = component?.parent();
  if (!component || !parent || parent.get('type') !== 'mj-body') return component;
  const type = component.get('type') as string;
  if (ROW_TYPES.has(type)) return component;
  const at = parent.components().indexOf(component);
  // built from MJML text: added as objects, the MJML types lose their tags and render as plain divs
  const inner = component.toHTML();
  const columns = type === 'mj-column' ? inner : `<mj-column>${inner}</mj-column>`;
  component.remove();
  const added = parent
    .components()
    .add(`<mj-section background-color="#ffffff">${columns}</mj-section>`, { at });
  const section = Array.isArray(added) ? added[0] : added;
  if (!section) return undefined;
  return type === 'mj-column' ? section.components().at(0) : section.findType(type)[0];
}

export function createEmailEditor(o: EmailEditorOptions): EmailEditor {
  const project = parseProject(o.project);
  const editor = grapesjs.init({
    container: o.mounts.canvas,
    height: '100%',
    width: 'auto',
    fromElement: false,
    storageManager: false,
    panels: { defaults: [] },
    blockManager: { custom: true },
    assetManager: { custom: true },
    layerManager: { appendTo: o.mounts.layers },
    styleManager: { appendTo: o.mounts.styles },
    traitManager: { appendTo: o.mounts.traits },
    ...(project ? { projectData: project } : { components: o.mjml || STARTER_MJML }),
    plugins: [
      (e: Editor) =>
        grapesjsMjml(e, {
          blocks: [],
          resetBlocks: true,
          useCustomTheme: false,
          imagePlaceholderSrc: IMAGE_PLACEHOLDER,
        }),
    ],
  });

  // the MJML plugin adds its own device and option buttons; the builder's top bar has these
  for (const panel of ['devices-c', 'options']) {
    if (editor.Panels.getPanel(panel)) editor.Panels.removePanel(panel);
  }

  // content can be dropped anywhere in the email; loose content is wrapped in a row afterwards
  editor.Components.addType('mj-body', { model: { defaults: { droppable: true } } });

  editor.Devices.add({ id: 'tablet', name: 'Tablet', width: '768px', widthMedia: '992px' });

  /** Ends the editing of a text, so what is in its box is in the design (GrapesJS copies it only then). */
  const endTextEditing = async () => {
    const view = editor.getEditing()?.getView() as
      | { disableEditing?: () => Promise<void> }
      | undefined;
    await view?.disableEditing?.();
  };

  // "Insert variable" in the text toolbar: the selection is kept while the picker is open
  editor.RichTextEditor.add('mp-variable', {
    icon: '<span style="font: 700 12px/1 ui-monospace, Consolas, monospace">{x}</span>',
    attributes: { title: 'Insert variable' },
    result: (rte: unknown) => {
      const r = rte as { doc: Document; el: HTMLElement; insertHTML: (html: string) => void };
      const sel = r.doc.getSelection();
      const range = sel && sel.rangeCount > 0 ? sel.getRangeAt(0).cloneRange() : null;
      // the text the variable goes into: its editing may end while the picker is open
      const text = editor.getEditing();
      o.onVariable((token) => {
        r.el.focus();
        const now = r.doc.getSelection();
        if (range && now) {
          now.removeAllRanges();
          now.addRange(range);
        }
        r.insertHTML(token.replace(/&/g, '&amp;').replace(/</g, '&lt;'));
        // GrapesJS copies a text box into the design only when its editing ends, and not at all when it
        // ended already (the picker took the focus): copy it now, so the variable is in the design at
        // once and the next autosave keeps it, however the page is left afterwards
        void (async () => {
          const view = text?.getView() as
            | { disableEditing?: () => Promise<void>; syncContent?: (o: object) => Promise<void> }
            | undefined;
          if (text && editor.getEditing() === text) await view?.disableEditing?.();
          else await view?.syncContent?.({ force: true });
          o.onChange();
        })();
      });
    },
  });

  const body = () => editor.getWrapper()?.findType('mj-body')[0];
  const rows = () =>
    (body()
      ?.components()
      .filter((c: Component) => ['mj-section', 'mj-wrapper'].includes(c.get('type') as string)) ??
      []) as Component[];
  const selectedRow = (): Component | undefined => {
    const sel = editor.getSelected();
    if (!sel) return undefined;
    const t = sel.get('type') as string;
    return t === 'mj-section' || t === 'mj-wrapper' ? sel : sel.closestType('mj-section');
  };
  const ruleOf = (row: Component) => (row.get(RULE_PROP) as ContentRule | undefined) ?? null;
  const markRules = () => {
    for (const row of rows()) {
      const el = row.getEl();
      const rule = ruleOf(row);
      if (!el) continue;
      if (rule) el.setAttribute('data-mp-rule', describeRule(rule));
      else el.removeAttribute('data-mp-rule');
    }
  };
  let markPending = false;
  const markSoon = () => {
    if (markPending) return;
    markPending = true;
    window.requestAnimationFrame(() => {
      markPending = false;
      markRules();
    });
  };
  editor.on('component:update component:add component:remove', markSoon);

  /** The MJML with each ruled row between rule markers, as sending reads it. */
  const mjmlWithRules = () => {
    let out = editor.getHtml();
    let from = 0;
    for (const row of rows()) {
      const rule = ruleOf(row);
      if (!rule) continue;
      const part = row.toHTML();
      const at = out.indexOf(part, from);
      if (at < 0) continue;
      const wrapped = `<mj-raw>${ruleStart(rule)}</mj-raw>${part}<mj-raw>${RULE_END}</mj-raw>`;
      out = out.slice(0, at) + wrapped + out.slice(at + part.length);
      from = at + wrapped.length;
    }
    return out;
  };

  /** What the last check looked at, to select a part it found. */
  let checked = new Map<string, Component>();

  /** Adds content into the selected column, or as a new row after the selected row (or at the end). */
  const insert = (content: string, activate: boolean) => {
    const b = body();
    if (!b) return;
    const selected = editor.getSelected();
    const isRow = /^\s*<mj-section/.test(content);
    const column =
      selected?.get('type') === 'mj-column' ? selected : selected?.closestType('mj-column');
    let added: Component | undefined;
    if (!isRow && column) {
      const inColumn = selected && selected !== column ? selected : undefined;
      const at = inColumn ? column.components().indexOf(inColumn) + 1 : undefined;
      added = [column.append(content, at === undefined ? {} : { at })].flat()[0];
    } else {
      const row = selectedRow();
      const at = row && row.parent() === b ? b.components().indexOf(row) + 1 : undefined;
      const rowContent = isRow
        ? content
        : `<mj-section background-color="#ffffff"><mj-column>${content}</mj-column></mj-section>`;
      const newRow = [b.append(rowContent, at === undefined ? {} : { at })].flat()[0];
      added = isRow ? newRow : (newRow?.findType('mj-column')[0]?.components().at(0) ?? newRow);
    }
    if (added) {
      editor.select(added);
      if (activate) editor.runCommand('open-assets', { target: added, types: ['image'] });
    }
  };

  for (const b of BUILDER_BLOCKS) {
    editor.Blocks.add(b.id, {
      label: b.label,
      category: b.category,
      content: b.content,
      select: true,
      activate: b.icon === 'image',
    });
  }

  editor.on('block:custom', (data: BlocksCustomData) => o.onBlocks(data));
  editor.on('asset:custom', (data: AssetsCustomData) => o.onAssets(data));
  editor.on('block:drag:stop', (component?: Component, block?: Block) => {
    const placed = wrapLooseContent(component);
    if (!placed || placed === component) return;
    editor.select(placed);
    if (block?.get('activate'))
      editor.runCommand('open-assets', { target: placed, types: ['image'] });
  });
  editor.on('component:drag:end', (ev: { target?: Component }) => {
    const placed = wrapLooseContent(ev?.target);
    if (placed && placed !== ev?.target) editor.select(placed);
  });
  editor.on('component:toggled', () => {
    const selected = editor.getSelected();
    o.onSelect(
      selected ? selected.getName() : null,
      selected ? (selected.get('type') as string) : null,
    );
  });
  const history = () =>
    o.onHistory({ undo: editor.UndoManager.hasUndo(), redo: editor.UndoManager.hasRedo() });
  editor.on('update', () => {
    history();
    o.onChange();
  });
  editor.on('undo redo', history);
  // the layer list starts at the email body, not at the page and <mjml> parts above it
  const rootLayers = () => {
    const body = editor.getWrapper()?.findType('mj-body')[0];
    if (body) editor.Layers.setRoot(body);
  };

  editor.on('load', () => {
    const doc = editor.Canvas.getDocument();
    if (doc) {
      const style = doc.createElement('style');
      style.textContent = CANVAS_CSS;
      doc.head.appendChild(style);
    }
    markRules();
    rootLayers();
    (editor.Blocks as unknown as { __trgCustom?: () => void }).__trgCustom?.();
    history();
    o.onReady?.();
  });

  return {
    raw: editor,
    flush: endTextEditing,
    content: () => {
      const mjml = mjmlWithRules();
      const result = editor.runCommand('mjml-code-to-html', { mjml }) as {
        html: string;
        errors?: { formattedMessage?: string; message?: string }[];
      };
      return {
        project: JSON.stringify(editor.getProjectData()),
        mjml,
        html: result.html,
        problems: (result.errors ?? []).map(
          (e) => e.formattedMessage ?? e.message ?? 'Layout problem',
        ),
      };
    },
    add: (blockId) => {
      const block = editor.Blocks.get(blockId);
      if (block) insert(block.getContent() as string, Boolean(block.get('activate')));
    },
    addSection: (mjml) => insert(mjml, false),
    rowMjml: () => selectedRow()?.toHTML() ?? null,
    rowRule: () => {
      const row = selectedRow();
      return row ? ruleOf(row) : undefined;
    },
    setRowRule: (rule) => {
      const row = selectedRow();
      if (!row) return;
      if (rule) {
        row.set(RULE_PROP, rule);
        row.set('custom-name', `Row (${describeRule(rule)})`);
      } else {
        row.unset(RULE_PROP);
        row.unset('custom-name');
      }
      markRules();
      editor.Layers.render();
      o.onChange();
    },
    rawHtml: () => {
      const sel = editor.getSelected();
      return sel?.get('type') === 'mj-raw' ? sel.getInnerHTML() : null;
    },
    setRawHtml: (html) => {
      const sel = editor.getSelected();
      if (sel?.get('type') !== 'mj-raw') return;
      sel.components(html);
      o.onChange();
    },
    checkParts: () => {
      checked = new Map();
      const b = body();
      if (!b) return [];
      return CHECKED_TYPES.flatMap((type) =>
        b.findType(type).map((c) => {
          checked.set(c.cid, c);
          const attributes: Record<string, string> = {};
          for (const [k, v] of Object.entries(c.getAttributes())) attributes[k] = String(v ?? '');
          return { cid: c.cid, type, attributes, inner: c.getInnerHTML() };
        }),
      );
    },
    selectPart: (cid) => {
      const c = checked.get(cid);
      if (!c || !c.parent()) return;
      editor.select(c);
      c.getEl()?.scrollIntoView({ block: 'center', behavior: 'smooth' });
    },
    chooseImage: () => {
      const selected = editor.getSelected();
      if (selected?.get('type') === 'mj-image') {
        editor.runCommand('open-assets', { target: selected, types: ['image'] });
      }
    },
    imageSources: () => {
      const srcs = (editor.getWrapper()?.findType('mj-image') ?? [])
        .map((img) => img.getAttributes().src as string | undefined)
        .filter((src): src is string => Boolean(src) && !isPlaceholder(src ?? ''));
      return [...new Set(srcs)];
    },
    applyColor: (attribute, hex) => {
      const selected = editor.getSelected();
      if (!selected) return;
      selected.addAttributes({ [attribute]: hex });
      // the style panel reads the same values; keep it showing the new one
      editor.trigger('component:update', selected);
    },
    undo: () => editor.UndoManager.undo(),
    redo: () => editor.UndoManager.redo(),
    setDevice: (d) => {
      if (d === 'tablet') editor.setDevice('Tablet');
      else editor.runCommand(d === 'mobile' ? 'set-device-mobile' : 'set-device-desktop');
    },
    load: (p, m) => {
      const data = parseProject(p);
      if (data) editor.loadProjectData(data);
      else editor.setComponents(m || STARTER_MJML);
      editor.UndoManager.clear();
      rootLayers();
      markSoon();
      history();
    },
    destroy: () => editor.destroy(),
  };
}
