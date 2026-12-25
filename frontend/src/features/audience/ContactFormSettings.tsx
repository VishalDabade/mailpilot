import {
  HolderOutlined,
  LockOutlined,
  QuestionCircleOutlined,
  UndoOutlined,
} from '@ant-design/icons';
import {
  Button,
  Flex,
  Popconfirm,
  Space,
  Switch,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useEffect, useState, type DragEvent } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS, FIELD_TYPES, fieldsApi, type ContactFormField } from './api';

const same = (a: ContactFormField[], b: ContactFormField[]) =>
  a.length === b.length &&
  a.every(
    (f, i) =>
      f.key === b[i]?.key &&
      f.kind === b[i]?.kind &&
      f.shown === b[i]?.shown &&
      f.required === b[i]?.required,
  );

const SHOWN_HELP =
  'On: the field is in the Add and Edit contact form. Off: it is left out of the form only; its values are kept, and imports, exports, filters and the contact page still use it.';
const REQUIRED_HELP =
  'On: the form cannot be saved without it, and an import needs a column for it. Only a field shown on the form can be required.';

/** A column heading with its explanation on hover or focus. */
function HelpTitle({ title, help }: { title: string; help: string }) {
  return (
    <Space size={4}>
      {title}
      <Tooltip title={help}>
        <QuestionCircleOutlined aria-label={`About ${title}`} tabIndex={0} />
      </Tooltip>
    </Space>
  );
}

function typeText(f: ContactFormField) {
  if (f.type === 'EMAIL') return 'Email address';
  return FIELD_TYPES.find((t) => t.value === f.type)?.label ?? f.type;
}

/**
 * Which fields the Add / Edit contact form shows, which are required, and their order. Built-in and
 * custom fields together; email always comes first and is always required.
 */
export function ContactFormSettings() {
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const canEdit = hasPermission(AUDIENCE_PERMS.fieldUpdate);
  const { data, error, isLoading, reload } = useApiQuery('audience:contact-form', (signal) =>
    fieldsApi.form(signal),
  );
  const [draft, setDraft] = useState<ContactFormField[]>([]);
  const [busy, setBusy] = useState(false);
  // drag and drop: the row being dragged and the row it would take the place of
  const [dragging, setDragging] = useState<number | null>(null);
  const [over, setOver] = useState<number | null>(null);

  useEffect(() => {
    if (data) setDraft(data);
  }, [data]);

  const dirty = !!data && !same(data, draft);

  const change = (index: number, patch: Partial<ContactFormField>) =>
    setDraft((d) =>
      d.map((f, i) => {
        if (i !== index) return f;
        const next = { ...f, ...patch };
        if (!next.shown) next.required = false;
        return next;
      }),
    );

  /** Puts the field at `from` in the place of the one at `to`; nothing goes above the locked email. */
  const moveTo = (from: number, to: number) =>
    setDraft((d) => {
      const target = Math.max(1, Math.min(to, d.length - 1));
      if (from === target || d[from]?.locked) return d;
      const next = [...d];
      const [moved] = next.splice(from, 1);
      next.splice(target, 0, moved as ContactFormField);
      return next;
    });
  const canMove = (f: ContactFormField) => canEdit && !f.locked && !busy;

  const run = async (work: () => Promise<{ data: ContactFormField[] }>, done: string) => {
    setBusy(true);
    try {
      const r = await work();
      setDraft(r.data);
      toast.success(done);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work.');
    } finally {
      setBusy(false);
    }
  };

  const save = () =>
    run(
      () =>
        fieldsApi.saveForm(
          draft
            .filter((f) => !f.locked)
            .map(({ kind, key, shown, required }) => ({ kind, key, shown, required })),
        ),
      'Contact form saved.',
    );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <>
      <Flex justify="space-between" align="center" gap={12} wrap style={{ marginBottom: 16 }}>
        <Typography.Text type="secondary" style={{ maxWidth: 640 }}>
          Choose what the Add and Edit contact form asks for, and in which order: drag a field by
          its handle <HolderOutlined aria-hidden /> (or focus the handle and press the up and down
          arrow keys).
          <br />
          <Typography.Text strong>Shown on form</Typography.Text>: the field is in the form. Turned
          off, it only leaves the form: its values are kept, and imports, exports, filters and the
          contact page still use it.
          <br />
          <Typography.Text strong>Required</Typography.Text>: the form cannot be saved without it,
          and an import needs a column for it. Only a field shown on the form can be required.
        </Typography.Text>
        {canEdit && (
          <Space>
            <Popconfirm
              title="Put the contact form back to its defaults?"
              description="Every built-in field shown, only first name required, custom fields after them."
              okText="Reset"
              onConfirm={() => void run(() => fieldsApi.resetForm(), 'Contact form reset.')}
            >
              <Button icon={<UndoOutlined />} disabled={busy}>
                Reset to defaults
              </Button>
            </Popconfirm>
            <Button disabled={!dirty || busy} onClick={() => data && setDraft(data)}>
              Undo changes
            </Button>
            <Button type="primary" disabled={!dirty} loading={busy} onClick={() => void save()}>
              Save form
            </Button>
          </Space>
        )}
      </Flex>
      <Table<ContactFormField>
        rowKey={(f) => `${f.kind}:${f.key}`}
        onRow={(f, index = 0) => ({
          draggable: canMove(f),
          onDragStart: (e: DragEvent) => {
            e.dataTransfer.effectAllowed = 'move';
            e.dataTransfer.setData('text/plain', f.label);
            setDragging(index);
          },
          onDragOver: (e: DragEvent) => {
            if (dragging === null || index === 0) return;
            e.preventDefault();
            e.dataTransfer.dropEffect = 'move';
            if (over !== index) setOver(index);
          },
          onDrop: (e: DragEvent) => {
            e.preventDefault();
            if (dragging !== null && index > 0) moveTo(dragging, index);
            setDragging(null);
            setOver(null);
          },
          onDragEnd: () => {
            setDragging(null);
            setOver(null);
          },
          style: {
            opacity: dragging === index ? 0.5 : 1,
            boxShadow:
              over === index && dragging !== null && dragging !== index
                ? `inset 0 ${dragging < index ? -2 : 2}px 0 ${token.colorPrimary}`
                : undefined,
          },
        })}
        loading={isLoading || busy}
        dataSource={draft}
        pagination={false}
        scroll={{ x: 'max-content' }}
        columns={[
          ...(canEdit
            ? [
                {
                  title: <span className="sr-only">Order</span>,
                  key: 'order',
                  width: 44,
                  render: (_: unknown, f: ContactFormField, index: number) =>
                    f.locked ? null : (
                      <Tooltip title="Drag to move, or press the up and down arrow keys">
                        <Button
                          type="text"
                          size="small"
                          icon={<HolderOutlined />}
                          aria-label={`Move ${f.label}`}
                          aria-keyshortcuts="ArrowUp ArrowDown"
                          disabled={busy}
                          style={{ cursor: 'grab' }}
                          onKeyDown={(e) => {
                            if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') return;
                            e.preventDefault();
                            moveTo(index, index + (e.key === 'ArrowUp' ? -1 : 1));
                          }}
                        />
                      </Tooltip>
                    ),
                },
              ]
            : []),
          {
            title: 'Field',
            key: 'label',
            render: (_: unknown, f) => (
              <Space size={8}>
                <Typography.Text strong>{f.label}</Typography.Text>
                {f.kind === 'CUSTOM' ? <Tag>Custom</Tag> : <Tag color="blue">Built-in</Tag>}
                {f.locked && <LockOutlined aria-label="Always shown and required" />}
              </Space>
            ),
          },
          { title: 'Type', key: 'type', render: (_: unknown, f) => typeText(f) },
          {
            title: <HelpTitle title="Shown on form" help={SHOWN_HELP} />,
            key: 'shown',
            render: (_: unknown, f, index) => (
              <Switch
                size="small"
                checked={f.shown}
                disabled={!canEdit || f.locked || busy}
                aria-label={`Show ${f.label}`}
                onChange={(shown) => change(index, { shown })}
              />
            ),
          },
          {
            title: <HelpTitle title="Required" help={REQUIRED_HELP} />,
            key: 'required',
            render: (_: unknown, f, index) => (
              <Switch
                size="small"
                checked={f.required}
                disabled={!canEdit || f.locked || !f.shown || busy}
                aria-label={`${f.label} required`}
                onChange={(required) => change(index, { required })}
              />
            ),
          },
        ]}
      />
    </>
  );
}
