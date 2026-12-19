import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  InputNumber,
  Segmented,
  Select,
  Space,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import {
  arity,
  isGroup,
  newCondition,
  opLabel,
  opSuffix,
  SEGMENT_MAX_DEPTH,
  type FieldDef,
  type Match,
  type Op,
  type Rule,
  type RuleCondition,
  type RuleGroup,
} from './segmentApi';
import { conditionText, ENGAGEMENT_NOTE, type RuleOptions } from './segmentOptions';

// ---- editing

/**
 * Edits a segment's rules: a group whose conditions must all (or any) hold, with groups inside groups up
 * to three levels deep.
 */
export function RuleEditor({
  value,
  onChange,
  options,
}: {
  value: RuleGroup;
  onChange: (next: RuleGroup) => void;
  options: RuleOptions;
}) {
  return <GroupEditor group={value} onChange={onChange} options={options} depth={1} />;
}

function GroupEditor({
  group,
  onChange,
  onRemove,
  options,
  depth,
}: {
  group: RuleGroup;
  onChange: (next: RuleGroup) => void;
  onRemove?: () => void;
  options: RuleOptions;
  depth: number;
}) {
  const { token } = theme.useToken();
  const first = options.fields[0];
  const setAt = (i: number, next: Rule) =>
    onChange({ ...group, conditions: group.conditions.map((c, j) => (j === i ? next : c)) });
  const removeAt = (i: number) =>
    onChange({ ...group, conditions: group.conditions.filter((_, j) => j !== i) });
  const word = group.match === 'ALL' ? 'and' : 'or';
  const label = depth === 1 ? 'Contacts who match' : 'Match';

  return (
    <div
      role="group"
      aria-label={depth === 1 ? 'Conditions' : `Group at level ${depth}`}
      style={
        depth === 1
          ? undefined
          : {
              border: `1px solid ${token.colorBorderSecondary}`,
              borderLeft: `3px solid ${token.colorPrimaryBorder}`,
              borderRadius: token.borderRadius,
              padding: 12,
              background: token.colorFillQuaternary,
            }
      }
    >
      <Flex align="center" gap={8} wrap style={{ marginBottom: 12 }}>
        <Typography.Text>{label}</Typography.Text>
        <Segmented<Match>
          size="small"
          aria-label={depth === 1 ? 'Match all or any' : `Match all or any at level ${depth}`}
          value={group.match}
          options={[
            { value: 'ALL', label: 'all' },
            { value: 'ANY', label: 'any' },
          ]}
          onChange={(match) => onChange({ ...group, match })}
        />
        <Typography.Text>of these conditions</Typography.Text>
        <div style={{ flex: 1 }} />
        {onRemove && (
          <Tooltip title="Remove this group">
            <Button
              type="text"
              size="small"
              danger
              icon={<DeleteOutlined />}
              aria-label={`Remove the group at level ${depth}`}
              onClick={onRemove}
            />
          </Tooltip>
        )}
      </Flex>
      <Flex vertical gap={8}>
        {group.conditions.map((c, i) => (
          <div key={i}>
            {i > 0 && (
              <Typography.Text
                type="secondary"
                style={{
                  fontSize: 12,
                  textTransform: 'uppercase',
                  display: 'block',
                  margin: '2px 0 6px',
                }}
              >
                {word}
              </Typography.Text>
            )}
            {isGroup(c) ? (
              <GroupEditor
                group={c}
                onChange={(next) => setAt(i, next)}
                onRemove={() => removeAt(i)}
                options={options}
                depth={depth + 1}
              />
            ) : (
              <ConditionEditor
                condition={c}
                index={i + 1}
                onChange={(next) => setAt(i, next)}
                onRemove={() => removeAt(i)}
                options={options}
              />
            )}
          </div>
        ))}
      </Flex>
      <Space wrap style={{ marginTop: group.conditions.length ? 12 : 0 }}>
        <Button
          size="small"
          icon={<PlusOutlined />}
          disabled={!first}
          onClick={() =>
            first && onChange({ ...group, conditions: [...group.conditions, newCondition(first)] })
          }
        >
          Add condition
        </Button>
        {depth < SEGMENT_MAX_DEPTH && (
          <Button
            size="small"
            icon={<PlusOutlined />}
            disabled={!first}
            onClick={() =>
              first &&
              onChange({
                ...group,
                conditions: [
                  ...group.conditions,
                  {
                    match: group.match === 'ALL' ? 'ANY' : 'ALL',
                    conditions: [newCondition(first)],
                  },
                ],
              })
            }
          >
            Add group
          </Button>
        )}
      </Space>
    </div>
  );
}

function ConditionEditor({
  condition,
  index,
  onChange,
  onRemove,
  options,
}: {
  condition: RuleCondition;
  index: number;
  onChange: (next: RuleCondition) => void;
  onRemove: () => void;
  options: RuleOptions;
}) {
  const field = options.byKey.get(condition.field);
  const categories = [...new Set(options.fields.map((f) => f.category))];
  const fieldOptions = categories.map((cat) => ({
    label: cat,
    title: cat,
    options: options.fields
      .filter((f) => f.category === cat)
      .map((f) => ({ value: f.key, label: f.label, title: f.label })),
  }));

  const changeField = (key: string) => {
    const f = options.byKey.get(key);
    if (f) onChange(newCondition(f));
  };
  /** Values are kept when they fit the new comparison: a day stays a day, never a number of days. */
  const changeOp = (op: Op) => {
    const shape = (o: Op) => {
      const suffix = opSuffix(o);
      if (suffix === 'campaigns') return 'campaigns';
      return suffix ? 'days' : arity(o);
    };
    const from = shape(condition.op);
    const to = shape(op);
    let values: string[] = [];
    if (from === to) values = condition.values;
    else if ((from === 1 || from === 2) && (to === 1 || to === 2))
      values = condition.values.slice(0, to);
    onChange({ ...condition, op, values });
  };

  return (
    <Flex gap={8} wrap align="start" aria-label={`Condition ${index}`} role="group">
      <Select
        aria-label={`Field of condition ${index}`}
        showSearch
        optionFilterProp="title"
        style={{ width: 200 }}
        value={field ? condition.field : undefined}
        placeholder={field ? undefined : 'Deleted field'}
        status={field ? undefined : 'error'}
        options={fieldOptions}
        onChange={changeField}
      />
      {field && (
        <Select<Op>
          aria-label={`Comparison of condition ${index}`}
          style={{ width: 170 }}
          value={condition.op}
          options={field.ops.map((op) => ({ value: op, label: opLabel(op, field.kind) }))}
          onChange={changeOp}
        />
      )}
      {field && (
        <ValueInput
          field={field}
          condition={condition}
          index={index}
          options={options}
          onChange={(values) => onChange({ ...condition, values })}
        />
      )}
      {field?.kind === 'ENGAGEMENT' && condition.op === 'NOT_IN' && (
        <Typography.Text type="secondary" style={{ lineHeight: '32px' }}>
          {ENGAGEMENT_NOTE}
        </Typography.Text>
      )}
      <div style={{ flex: 1 }} />
      <Tooltip title="Remove this condition">
        <Button
          type="text"
          danger
          icon={<DeleteOutlined />}
          aria-label={`Remove condition ${index}`}
          onClick={onRemove}
        />
      </Tooltip>
    </Flex>
  );
}

function ValueInput({
  field,
  condition,
  index,
  options,
  onChange,
}: {
  field: FieldDef;
  condition: RuleCondition;
  index: number;
  options: RuleOptions;
  onChange: (values: string[]) => void;
}) {
  const { op, values } = condition;
  const a = arity(op);
  const label = `Value of condition ${index}`;
  if (a === 0) return null;
  if (a === 'many') {
    return (
      <Select
        mode="multiple"
        aria-label={label}
        placeholder="Choose"
        allowClear
        virtual={false}
        optionFilterProp="label"
        loading={options.loading}
        style={{ minWidth: 220, flex: '1 1 220px', maxWidth: 420 }}
        value={values}
        options={options.choices(field.kind, field).map((o) => ({ ...o, title: o.label }))}
        onChange={(v: string[]) => onChange(v)}
      />
    );
  }
  const suffix = opSuffix(op);
  if (suffix) {
    return (
      <InputNumber
        aria-label={label}
        min={1}
        max={suffix === 'campaigns' ? 100 : 3650}
        precision={0}
        style={{ width: 170 }}
        suffix={suffix}
        value={values[0] ? Number(values[0]) : null}
        onChange={(n) => onChange(n == null ? [] : [String(n)])}
      />
    );
  }
  const one = (i: number, aria: string) => {
    const v = values[i] ?? '';
    const set = (next: string) => {
      const out = [...values];
      while (out.length < i) out.push('');
      out[i] = next;
      onChange(out);
    };
    if (field.kind === 'DATE' || field.kind === 'DAY') {
      return (
        <Input
          type="date"
          aria-label={aria}
          style={{ width: 160 }}
          value={v}
          onChange={(e) => set(e.target.value)}
        />
      );
    }
    if (field.kind === 'NUMBER') {
      return (
        <Input
          inputMode="decimal"
          aria-label={aria}
          style={{ width: 140 }}
          value={v}
          onChange={(e) => set(e.target.value)}
        />
      );
    }
    return (
      <Input
        aria-label={aria}
        maxLength={field.kind === 'LINK' ? 500 : 200}
        placeholder={field.kind === 'LINK' ? 'Part of the link, such as /sale' : undefined}
        style={{ width: 220 }}
        value={v}
        onChange={(e) => set(e.target.value)}
      />
    );
  };
  if (a === 2) {
    return (
      <Flex gap={8} align="center">
        {one(0, `${label}, from`)}
        <Typography.Text type="secondary">and</Typography.Text>
        {one(1, `${label}, to`)}
      </Flex>
    );
  }
  return one(0, label);
}

// ---- reading

/** The rules in words, groups indented. */
export function RuleSummary({ rules, options }: { rules: RuleGroup; options: RuleOptions }) {
  return <SummaryGroup group={rules} options={options} depth={1} />;
}

function SummaryGroup({
  group,
  options,
  depth,
}: {
  group: RuleGroup;
  options: RuleOptions;
  depth: number;
}) {
  const { token } = theme.useToken();
  const heading =
    group.match === 'ALL' ? 'All of these must be true:' : 'At least one of these must be true:';
  const content = (
    <>
      <Typography.Text strong>{heading}</Typography.Text>
      <ul style={{ margin: '6px 0 0', paddingLeft: 20 }}>
        {group.conditions.map((c, i) => (
          <li key={i} style={{ marginBottom: 6 }}>
            {isGroup(c) ? (
              <SummaryGroup group={c} options={options} depth={depth + 1} />
            ) : (
              conditionText(c, options)
            )}
          </li>
        ))}
      </ul>
    </>
  );
  if (depth === 1) return <div>{content}</div>;
  return (
    <Card
      size="small"
      style={{ background: token.colorFillQuaternary, marginTop: 4 }}
      styles={{ body: { padding: 10 } }}
    >
      {content}
    </Card>
  );
}
