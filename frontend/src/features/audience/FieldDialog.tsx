import { Alert, Form, Input, Modal, Select, Switch } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { serverFieldErrors } from '@/shared/ui/formErrors';
import { useToast } from '@/shared/ui/toast';
import { FIELD_TYPES, fieldsApi, type CustomField, type FieldInput, type FieldType } from './api';

/** Adds a custom field, or changes one (its type stays once made). */
export function FieldDialog({
  field,
  onClose,
  onDone,
}: {
  field?: CustomField;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<FieldInput>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const type = Form.useWatch('type', form) as FieldType | undefined;

  const submit = async () => {
    if (busy) return;
    let v: FieldInput;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    const input = {
      ...v,
      label: v.label.trim(),
      choices: v.choices ?? [],
      required: Boolean(v.required),
    };
    try {
      if (field) await fieldsApi.update(field.id, field.version, input);
      else await fieldsApi.create(input);
      toast.success(field ? 'Field saved.' : 'Field added.');
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      const fieldErrors = serverFieldErrors(err);
      if (err.kind === 'validation' && Object.keys(fieldErrors).length) {
        form.setFields(
          Object.entries(fieldErrors).map(([name, m]) => ({
            name: name as keyof FieldInput,
            errors: [m ?? ''],
          })),
        );
      } else {
        setError(err.message);
      }
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={field ? 'Edit field' : 'Add field'}
      okText={field ? 'Save field' : 'Add field'}
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        noValidate
        initialValues={
          field
            ? {
                label: field.label,
                type: field.type,
                choices: field.choices,
                required: field.required,
              }
            : { type: 'TEXT', choices: [], required: false }
        }
      >
        <Form.Item
          label="Label"
          name="label"
          required
          rules={[{ required: true, whitespace: true, message: 'Name the field.' }]}
        >
          <Input maxLength={100} autoFocus />
        </Form.Item>
        <Form.Item
          label="Type"
          name="type"
          extra={field ? 'The type cannot change once the field is made.' : undefined}
        >
          <Select
            aria-label="Type"
            disabled={Boolean(field)}
            options={FIELD_TYPES.map((t) => ({ ...t, title: t.label }))}
          />
        </Form.Item>
        {type === 'CHOICE' && (
          <Form.Item
            label="Choices"
            name="choices"
            rules={[
              { required: true, type: 'array', min: 1, message: 'Give at least one choice.' },
            ]}
            extra="Type a choice and press Enter."
          >
            <Select mode="tags" aria-label="Choices" open={false} tokenSeparators={[',']} />
          </Form.Item>
        )}
        <Form.Item
          label="Required"
          name="required"
          valuePropName="checked"
          extra="Every contact must have a value."
        >
          <Switch aria-label="Required" />
        </Form.Item>
      </Form>
    </Modal>
  );
}
