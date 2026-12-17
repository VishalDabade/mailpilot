import { Form, Input, Modal, Select } from 'antd';
import { CUSTOM_OPERATORS, type CustomField } from './api';

interface Values {
  key: string;
  op: string;
  value?: string;
}

/** Builds one custom field condition for the contact list: `key:op:value`. */
export function CustomConditionDialog({
  fields,
  onClose,
  onAdd,
}: {
  fields: CustomField[];
  onClose: () => void;
  onAdd: (condition: string) => void;
}) {
  const [form] = Form.useForm<Values>();
  const key = Form.useWatch('key', form);
  const op = Form.useWatch('op', form);
  const field = fields.find((f) => f.key === key);

  const submit = async () => {
    let v: Values;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    onAdd(`${v.key}:${v.op}:${v.op === 'null' ? 'true' : (v.value ?? '').trim()}`);
  };

  const valueInput = () => {
    if (!field) return <Input disabled />;
    if (field.type === 'BOOLEAN')
      return (
        <Select
          aria-label="Value"
          options={[
            { value: 'true', label: 'Yes', title: 'Yes' },
            { value: 'false', label: 'No', title: 'No' },
          ]}
        />
      );
    if (field.type === 'CHOICE')
      return (
        <Select
          aria-label="Value"
          options={field.choices.map((c) => ({ value: c, label: c, title: c }))}
        />
      );
    if (field.type === 'DATE') return <Input type="date" aria-label="Value" />;
    return (
      <Input
        aria-label="Value"
        inputMode={field.type === 'NUMBER' ? 'decimal' : undefined}
        maxLength={200}
      />
    );
  };

  return (
    <Modal
      open
      title="Filter on a custom field"
      okText="Add filter"
      onOk={() => void submit()}
      onCancel={onClose}
      destroyOnHidden
    >
      <Form
        form={form}
        layout="vertical"
        noValidate
        onValuesChange={(changed: Partial<Values>) => {
          if ('key' in changed) form.setFieldsValue({ op: 'eq', value: undefined });
        }}
        onFinish={() => void submit()}
      >
        <Form.Item
          label="Field"
          name="key"
          rules={[{ required: true, message: 'Choose a field.' }]}
        >
          <Select
            aria-label="Field"
            showSearch
            optionFilterProp="label"
            options={fields.map((f) => ({ value: f.key, label: f.label, title: f.label }))}
          />
        </Form.Item>
        <Form.Item label="Condition" name="op" initialValue="eq">
          <Select
            aria-label="Condition"
            options={(field ? CUSTOM_OPERATORS[field.type] : []).map((o) => ({
              ...o,
              title: o.label,
            }))}
          />
        </Form.Item>
        {op !== 'null' && (
          <Form.Item
            label="Value"
            name="value"
            rules={[
              { required: true, whitespace: true, message: 'Enter a value.' },
              ...(field?.type === 'NUMBER'
                ? [{ pattern: /^-?\d+(\.\d+)?$/, message: 'Enter a number.' }]
                : []),
            ]}
          >
            {valueInput()}
          </Form.Item>
        )}
      </Form>
    </Modal>
  );
}
