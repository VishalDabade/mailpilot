/** Filing templates (C-03): categories, stars, sharing badges and MailPilot's starter designs. */
import {
  DeleteOutlined,
  EditOutlined,
  EyeOutlined,
  LockOutlined,
  PlusOutlined,
  StarFilled,
  StarOutlined,
  TagOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Flex,
  Input,
  Modal,
  Popconfirm,
  Select,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { HtmlThumbnail } from './TemplateThumbnail';
import { PreviewModal, TemplateNameDialog } from './TemplateDialogs';
import { compileMjml, STARTER_DESIGNS, type StarterDesign } from './starterDesigns';
import {
  categoriesApi,
  MAX_CATEGORIES,
  MAX_CATEGORY_NAME,
  templatesApi,
  type TemplateCategory,
  type TemplateSummary,
} from './templateApi';

const NONE = '';

/** Picks one category, or none. */
export function CategorySelect({
  id,
  categories,
  value,
  onChange,
}: {
  id: string;
  categories: TemplateCategory[];
  value: string | null;
  onChange: (categoryId: string | null) => void;
}) {
  return (
    <Select<string>
      id={id}
      showSearch={{ optionFilterProp: 'label' }}
      style={{ width: '100%' }}
      value={value ?? NONE}
      onChange={(v) => onChange(v === NONE ? null : v)}
      options={[
        { value: NONE, label: 'No category' },
        ...categories.map((c) => ({ value: c.id, label: c.name })),
      ]}
    />
  );
}

/** The category field of the "new template" dialogs. */
export function CategoryField({
  categories,
  value,
  onChange,
}: {
  categories: TemplateCategory[];
  value: string | null;
  onChange: (categoryId: string | null) => void;
}) {
  return (
    <div>
      <label
        htmlFor="template-category"
        style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
      >
        Category
      </label>
      <CategorySelect
        id="template-category"
        categories={categories}
        value={value}
        onChange={onChange}
      />
    </div>
  );
}

/** "Move to category": one category per template, or none. Leaves the template's version alone. */
export function MoveToCategoryDialog({
  template,
  categories,
  onMoved,
  onClose,
}: {
  template: TemplateSummary;
  categories: TemplateCategory[];
  onMoved: (t: TemplateSummary) => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const [value, setValue] = useState<string | null>(template.categoryId);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = await templatesApi.setCategory(template.id, value);
      toast.success(
        r.data.categoryName
          ? `${template.name} moved to ${r.data.categoryName}.`
          : `${template.name} has no category now.`,
      );
      onMoved(r.data);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not move the template.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Move ${template.name}`}
      okText="Move"
      okButtonProps={{ loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={420}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <label htmlFor="move-category" style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}>
        Category
      </label>
      <CategorySelect
        id="move-category"
        categories={categories}
        value={value}
        onChange={setValue}
      />
    </Modal>
  );
}

/** Add, rename and delete categories (a flat list shared by everyone, at most 50). */
export function CategoriesDialog({
  categories,
  onChanged,
  onClose,
}: {
  categories: TemplateCategory[];
  onChanged: () => void;
  onClose: () => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const [name, setName] = useState('');
  const [editing, setEditing] = useState<{ id: string; name: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const full = categories.length >= MAX_CATEGORIES;

  const run = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setError(null);
    try {
      await work();
      toast.success(done);
      onChanged();
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'That did not work. Try again.');
      return false;
    } finally {
      setBusy(false);
    }
  };

  const add = async () => {
    const n = name.trim();
    if (!n) return;
    if (await run(() => categoriesApi.create(n), `${n} added.`)) setName('');
  };

  const rename = async (c: TemplateCategory) => {
    const n = editing?.name.trim() ?? '';
    if (!n || n === c.name) {
      setEditing(null);
      return;
    }
    if (await run(() => categoriesApi.rename(c.id, c.version, n), `Renamed to ${n}.`)) {
      setEditing(null);
    }
  };

  return (
    <Modal
      open
      title="Categories"
      footer={<Button onClick={onClose}>Done</Button>}
      onCancel={onClose}
      width={480}
    >
      <Typography.Paragraph type="secondary">
        One list for everyone. A template can be in one category. Deleting a category keeps its
        templates, without a category.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
      )}
      <Flex gap={8} style={{ marginBottom: 12 }}>
        <Input
          aria-label="New category name"
          placeholder={full ? `At most ${MAX_CATEGORIES} categories` : 'New category name'}
          value={name}
          disabled={full}
          maxLength={MAX_CATEGORY_NAME}
          onChange={(e) => setName(e.target.value)}
          onPressEnter={() => void add()}
        />
        <Button
          icon={<PlusOutlined />}
          disabled={full || !name.trim()}
          loading={busy && !editing}
          onClick={() => void add()}
        >
          Add
        </Button>
      </Flex>
      {categories.length === 0 ? (
        <Typography.Text type="secondary">No categories yet.</Typography.Text>
      ) : (
        <ul
          aria-label="Categories"
          style={{ listStyle: 'none', margin: 0, padding: 0, maxHeight: 360, overflow: 'auto' }}
        >
          {categories.map((c) => (
            <li
              key={c.id}
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: 8,
                padding: '6px 0',
                borderBottom: `1px solid ${token.colorBorderSecondary}`,
              }}
            >
              {editing?.id === c.id ? (
                <Input
                  autoFocus
                  size="small"
                  aria-label={`New name for ${c.name}`}
                  value={editing.name}
                  maxLength={MAX_CATEGORY_NAME}
                  onChange={(e) => setEditing({ id: c.id, name: e.target.value })}
                  onPressEnter={() => void rename(c)}
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') {
                      e.stopPropagation();
                      setEditing(null);
                    }
                  }}
                  onBlur={() => void rename(c)}
                  style={{ flex: 1 }}
                />
              ) : (
                <Typography.Text style={{ flex: 1 }} ellipsis>
                  {c.name}
                </Typography.Text>
              )}
              <Typography.Text type="secondary" className="tabular" style={{ fontSize: 12 }}>
                {c.templates} {c.templates === 1 ? 'template' : 'templates'}
              </Typography.Text>
              <Tooltip title="Rename">
                <Button
                  size="small"
                  type="text"
                  icon={<EditOutlined />}
                  aria-label={`Rename ${c.name}`}
                  onClick={() => setEditing({ id: c.id, name: c.name })}
                />
              </Tooltip>
              <Popconfirm
                title={`Delete ${c.name}?`}
                description="Its templates stay, without a category."
                okText="Delete"
                okButtonProps={{ danger: true }}
                onConfirm={() => run(() => categoriesApi.remove(c.id), `${c.name} deleted.`)}
              >
                <Button
                  size="small"
                  type="text"
                  danger
                  icon={<DeleteOutlined />}
                  aria-label={`Delete ${c.name}`}
                />
              </Popconfirm>
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}

/** A personal star; starred templates come first. */
export function StarButton({
  template,
  onChanged,
}: {
  template: TemplateSummary;
  onChanged: (t: TemplateSummary) => void;
}) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const label = template.favorite
    ? `Remove ${template.name} from favorites`
    : `Add ${template.name} to favorites`;
  return (
    <Tooltip title={template.favorite ? 'Remove from favorites' : 'Add to favorites'}>
      <Button
        size="small"
        type="text"
        aria-label={label}
        aria-pressed={template.favorite}
        loading={busy}
        icon={template.favorite ? <StarFilled style={{ color: '#faad14' }} /> : <StarOutlined />}
        onClick={async () => {
          setBusy(true);
          try {
            onChanged((await templatesApi.setFavorite(template.id, !template.favorite)).data);
          } catch (err) {
            toast.error(err instanceof ApiError ? err.message : 'Could not change the favorite.');
          } finally {
            setBusy(false);
          }
        }}
      />
    </Tooltip>
  );
}

/** The category and "only me" badges of a template. */
export function TemplateBadges({ template }: { template: TemplateSummary }) {
  return (
    <>
      {template.categoryName && (
        <Tag icon={<TagOutlined />} color="green" style={{ marginInlineEnd: 0 }}>
          {template.categoryName}
        </Tag>
      )}
      {!template.shared && (
        <Tooltip title="Only its maker (and a Super Admin) can see this template">
          <Tag icon={<LockOutlined />} style={{ marginInlineEnd: 0 }}>
            Only me
          </Tag>
        </Tooltip>
      )}
    </>
  );
}

/** MailPilot's own designs: preview one, or make an editable copy with a name and a category. */
export function StarterDesigns({
  canCreate,
  willFile,
  onUse,
}: {
  canCreate: boolean;
  /** Whether a copy can go in this category (it exists, or the person may make it). */
  willFile: (category: string) => boolean;
  /** Makes the copy; throws to keep the name dialog open with the error. */
  onUse: (design: StarterDesign, name: string, html: string) => Promise<void>;
}) {
  const { token } = theme.useToken();
  const [html, setHtml] = useState<Record<string, string | null>>({});
  const [preview, setPreview] = useState<StarterDesign | null>(null);
  const [using, setUsing] = useState<StarterDesign | null>(null);

  useEffect(() => {
    let live = true;
    for (const d of STARTER_DESIGNS) {
      compileMjml(d.mjml)
        .then((h) => live && setHtml((m) => ({ ...m, [d.id]: h })))
        .catch(() => live && setHtml((m) => ({ ...m, [d.id]: null })));
    }
    return () => {
      live = false;
    };
  }, []);

  return (
    <>
      <div
        role="list"
        aria-label="Starter designs"
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fill, minmax(240px, 1fr))',
          gap: 16,
          padding: 16,
        }}
      >
        {STARTER_DESIGNS.map((d) => (
          <div
            key={d.id}
            role="listitem"
            style={{
              border: `1px solid ${token.colorBorderSecondary}`,
              borderRadius: token.borderRadiusLG,
              overflow: 'hidden',
              display: 'flex',
              flexDirection: 'column',
            }}
          >
            <Flex
              justify="center"
              style={{ background: token.colorFillQuaternary, padding: '16px 0' }}
            >
              <HtmlThumbnail
                html={html[d.id]}
                label={`Preview ${d.name}`}
                width={168}
                onOpen={() => setPreview(d)}
              />
            </Flex>
            <Flex vertical gap={4} style={{ padding: 12, flex: 1 }}>
              <Flex align="center" gap={8} wrap>
                <Typography.Text strong>{d.name}</Typography.Text>
                {d.category && (
                  <Tag icon={<TagOutlined />} color="green" style={{ marginInlineEnd: 0 }}>
                    {d.category}
                  </Tag>
                )}
              </Flex>
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {d.description}
              </Typography.Text>
              <Flex gap={8} justify="flex-end" style={{ marginTop: 'auto', paddingTop: 8 }}>
                <Button size="small" icon={<EyeOutlined />} onClick={() => setPreview(d)}>
                  Preview
                </Button>
                {canCreate && (
                  <Button
                    size="small"
                    type="primary"
                    disabled={!html[d.id]}
                    aria-label={`Use the ${d.name} design`}
                    onClick={() => setUsing(d)}
                  >
                    Use this design
                  </Button>
                )}
              </Flex>
            </Flex>
          </div>
        ))}
      </div>
      {preview && (
        <PreviewModal
          html={html[preview.id] ?? null}
          name={preview.name}
          onClose={() => setPreview(null)}
        />
      )}
      {using && (
        <TemplateNameDialog
          title={`Use the ${using.name} design`}
          okText="Create"
          initial={using.id === 'blank' ? undefined : `${using.name} email`}
          onClose={() => setUsing(null)}
          onSubmit={(name) => onUse(using, name, html[using.id] ?? '')}
        >
          {using.category && willFile(using.category) && (
            <Typography.Text type="secondary">
              It goes in the {using.category} category; you can move it later.
            </Typography.Text>
          )}
        </TemplateNameDialog>
      )}
    </>
  );
}
