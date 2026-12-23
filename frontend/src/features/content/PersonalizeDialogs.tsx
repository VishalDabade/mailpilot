import { Alert, Button, Flex, Input, Modal, Radio, Select, Typography, theme } from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { contactName, contactsApi, type ContactRow } from '@/features/audience/api';
import {
  describeRule,
  FIELD_OPS,
  opNeedsValue,
  renderForContact,
  variableToken,
  type ContentRule,
  type FieldOp,
  type PersonalizeContact,
  type RuleSubject,
  type VariableDef,
} from './personalize';

const MONO = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';

/** Picks a contact field (or custom field) and an optional fallback, and gives back the variable. */
export function InsertVariableDialog({
  variables,
  onInsert,
  onClose,
}: {
  variables: VariableDef[];
  onInsert: (token: string) => void;
  onClose: () => void;
}) {
  const { token } = theme.useToken();
  const [key, setKey] = useState<string>('first_name');
  const [fallback, setFallback] = useState('');
  const def = variables.find((v) => v.key === key);
  const text = variableToken(key, def?.fallback ? fallback : undefined);
  const groups = [...new Set(variables.map((v) => v.group))];

  return (
    <Modal
      open
      title="Insert variable"
      okText="Insert"
      onOk={() => onInsert(text)}
      onCancel={onClose}
      width={460}
    >
      <Typography.Paragraph type="secondary">
        Each contact sees their own value in its place.
      </Typography.Paragraph>
      <label
        htmlFor="variable-field"
        style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
      >
        Field
      </label>
      <Select
        id="variable-field"
        aria-label="Field"
        showSearch
        optionFilterProp="label"
        value={key}
        onChange={setKey}
        style={{ width: '100%', marginBottom: 16 }}
        options={groups.map((g) => ({
          label: g,
          title: g,
          options: variables
            .filter((v) => v.group === g)
            .map((v) => ({ value: v.key, label: v.label, title: v.label })),
        }))}
      />
      {def?.fallback && (
        <>
          <label
            htmlFor="variable-fallback"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            When a contact has none, show
          </label>
          <Input
            id="variable-fallback"
            placeholder="Nothing (leave empty)"
            maxLength={100}
            value={fallback}
            onChange={(e) => setFallback(e.target.value)}
            style={{ marginBottom: 16 }}
          />
        </>
      )}
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Inserted as
      </Typography.Text>
      <div
        style={{
          fontFamily: MONO,
          padding: '6px 10px',
          marginTop: 4,
          borderRadius: token.borderRadius,
          background: token.colorFillTertiary,
        }}
      >
        {text}
      </div>
    </Modal>
  );
}

const SUBJECTS: { value: RuleSubject; label: string }[] = [
  { value: 'tag', label: 'Have a tag' },
  { value: 'list', label: 'Are on a list' },
  { value: 'field', label: 'Have a field value' },
];

/** Who sees a row: everyone, only contacts that match, or everyone but them. */
export function RowRuleDialog({
  rule,
  variables,
  tags,
  lists,
  onSave,
  onClose,
}: {
  rule: ContentRule | null;
  variables: VariableDef[];
  tags: { id: string; name: string }[] | null;
  lists: { id: string; name: string }[] | null;
  onSave: (rule: ContentRule | null) => void;
  onClose: () => void;
}) {
  const [mode, setMode] = useState<'all' | 'show' | 'hide'>(rule?.mode ?? 'all');
  const [subject, setSubject] = useState<RuleSubject>(rule?.subject ?? (tags ? 'tag' : 'field'));
  const [id, setId] = useState<string | undefined>(rule?.id);
  const [field, setField] = useState<string>(rule?.field ?? 'first_name');
  const [op, setOp] = useState<FieldOp>(rule?.op ?? 'is');
  const [value, setValue] = useState(rule?.value ?? '');
  const [error, setError] = useState<string | null>(null);
  const fields = variables.filter((v) => v.group !== 'Email');
  const choices = subject === 'tag' ? tags : subject === 'list' ? lists : null;

  const build = (): ContentRule | null => {
    if (mode === 'all') return null;
    if (subject === 'field') {
      if (opNeedsValue(op) && !value.trim()) throw new Error('Type the value to compare with.');
      return {
        mode,
        subject,
        field,
        fieldLabel: fields.find((f) => f.key === field)?.label ?? field,
        op,
        ...(opNeedsValue(op) ? { value: value.trim() } : {}),
      };
    }
    const choice = choices?.find((c) => c.id === id);
    if (!choice) throw new Error(subject === 'tag' ? 'Choose a tag.' : 'Choose a list.');
    return { mode, subject, id: choice.id, name: choice.name };
  };

  let summary: string | null = null;
  try {
    const r = build();
    summary = r ? describeRule(r) : 'Everyone sees this row.';
  } catch {
    summary = null;
  }

  return (
    <Modal
      open
      title="Who sees this row"
      okText="Save"
      onOk={() => {
        try {
          onSave(build());
        } catch (e) {
          setError((e as Error).message);
        }
      }}
      onCancel={onClose}
      width={520}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Radio.Group
        aria-label="Who sees this row"
        value={mode}
        onChange={(e) => {
          setMode(e.target.value as typeof mode);
          setError(null);
        }}
        style={{ display: 'flex', flexDirection: 'column', gap: 8, marginBottom: 16 }}
      >
        <Radio value="all">Everyone</Radio>
        <Radio value="show">Only contacts who…</Radio>
        <Radio value="hide">Everyone except contacts who…</Radio>
      </Radio.Group>
      {mode !== 'all' && (
        <Flex vertical gap={12}>
          <Select<RuleSubject>
            aria-label="Rule kind"
            value={subject}
            onChange={(s) => {
              setSubject(s);
              setId(undefined);
              setError(null);
            }}
            options={SUBJECTS.map((s) => ({
              ...s,
              title: s.label,
              disabled: (s.value === 'tag' && !tags) || (s.value === 'list' && !lists),
            }))}
          />
          {subject !== 'field' &&
            (choices ? (
              <Select
                aria-label={subject === 'tag' ? 'Tag' : 'List'}
                showSearch
                optionFilterProp="label"
                placeholder={subject === 'tag' ? 'Choose a tag' : 'Choose a list'}
                value={id}
                onChange={(v) => {
                  setId(v);
                  setError(null);
                }}
                options={choices.map((c) => ({ value: c.id, label: c.name, title: c.name }))}
                notFoundContent={subject === 'tag' ? 'No tags yet' : 'No lists yet'}
              />
            ) : (
              <Typography.Text type="secondary">
                You cannot see {subject === 'tag' ? 'tags' : 'lists'}.
              </Typography.Text>
            ))}
          {subject === 'field' && (
            <Flex gap={8} wrap>
              <Select
                aria-label="Field"
                showSearch
                optionFilterProp="label"
                value={field}
                onChange={setField}
                style={{ flex: '1 1 160px' }}
                options={fields.map((f) => ({ value: f.key, label: f.label, title: f.label }))}
              />
              <Select<FieldOp>
                aria-label="Comparison"
                value={op}
                onChange={setOp}
                style={{ width: 140 }}
                options={FIELD_OPS.map((o) => ({ ...o, title: o.label }))}
              />
              {opNeedsValue(op) && (
                <Input
                  aria-label="Value"
                  value={value}
                  maxLength={200}
                  onChange={(e) => {
                    setValue(e.target.value);
                    setError(null);
                  }}
                  style={{ flex: '1 1 140px' }}
                />
              )}
            </Flex>
          )}
        </Flex>
      )}
      {summary && (
        <Typography.Paragraph type="secondary" style={{ marginTop: 16, marginBottom: 0 }}>
          {summary}
          {mode !== 'all' && ' The row is left out of the email for everyone else.'}
        </Typography.Paragraph>
      )}
    </Modal>
  );
}

/** Edits the HTML of a Custom HTML block. Scripts are not allowed in emails. */
export function CustomHtmlDialog({
  html,
  onSave,
  onClose,
}: {
  html: string;
  onSave: (html: string) => void;
  onClose: () => void;
}) {
  const [text, setText] = useState(html);
  const [error, setError] = useState<string | null>(null);

  const save = () => {
    if (/<\s*script\b/i.test(text) || /(href|src)\s*=\s*["']?\s*javascript:/i.test(text)) {
      setError('Emails cannot contain scripts or javascript: links. Remove them and try again.');
      return;
    }
    onSave(text);
  };

  return (
    <Modal open title="Custom HTML" okText="Save" onOk={save} onCancel={onClose} width={680}>
      <Typography.Paragraph type="secondary">
        This HTML goes into the email as it is. Keep it simple: tables and inline styles work in the
        most email programs.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
      )}
      <Input.TextArea
        aria-label="Custom HTML"
        value={text}
        onChange={(e) => {
          setText(e.target.value);
          setError(null);
        }}
        autoSize={{ minRows: 10, maxRows: 20 }}
        style={{ fontFamily: MONO, fontSize: 13 }}
        spellCheck={false}
      />
    </Modal>
  );
}

/**
 * "Preview as": search a contact and see the email as they would get it. Reads the contact only;
 * nothing is sent.
 */
export function PreviewAsContact({
  html,
  onShown,
  onContact,
}: {
  html: string;
  onShown?: (html: string) => void;
  /** The contact chosen (null for none), for a preview that keeps changing with the email. */
  onContact?: (contact: PersonalizeContact | null) => void;
}) {
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [options, setOptions] = useState<ContactRow[]>([]);
  const [chosen, setChosen] = useState<string | undefined>();
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const ctrl = new AbortController();
    contactsApi
      .list(
        { page: 0, size: 10, sort: 'email', direction: 'asc', q: q || undefined, cf: [] },
        ctrl.signal,
      )
      .then((r) => setOptions(r.data))
      .catch(() => {
        if (!ctrl.signal.aborted) setOptions([]);
      });
    return () => ctrl.abort();
  }, [q]);

  const choose = async (id: string | undefined) => {
    setChosen(id);
    setError(null);
    if (!id) {
      onShown?.(html);
      onContact?.(null);
      return;
    }
    try {
      const c = await contactsApi.get(id);
      onShown?.(renderForContact(html, c.data));
      onContact?.(c.data);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not load the contact.');
    }
  };

  return (
    <Flex align="center" gap={8}>
      <Select
        aria-label="Preview as"
        allowClear
        showSearch
        filterOption={false}
        placeholder="Preview as a contact"
        style={{ width: 260 }}
        value={chosen}
        onSearch={setSearch}
        onChange={(v) => void choose(v)}
        options={options.map((c) => ({
          value: c.id,
          label: contactName(c) === c.email ? c.email : `${contactName(c)} · ${c.email}`,
          title: c.email,
        }))}
        notFoundContent="No contacts found"
      />
      {error && <Typography.Text type="danger">{error}</Typography.Text>}
      {chosen && (
        <Button size="small" type="link" onClick={() => void choose(undefined)}>
          Show variables
        </Button>
      )}
    </Flex>
  );
}
