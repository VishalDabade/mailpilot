import { Alert, Form, Input, Modal, Select, Tag } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { TAG_COLORS, tagsApi, type TagSummary } from './api';

interface Values {
  name: string;
  color: string;
}

/** Adds a tag, or renames one and changes its colour. */
export function TagDialog({
  tag,
  onClose,
  onDone,
}: {
  tag?: TagSummary;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (busy) return;
    let v: Values;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      if (tag) await tagsApi.update(tag.id, tag.version, v.name.trim(), v.color);
      else await tagsApi.create(v.name.trim(), v.color);
      toast.success(tag ? 'Tag saved.' : 'Tag added.');
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={tag ? 'Edit tag' : 'Add tag'}
      okText={tag ? 'Save tag' : 'Add tag'}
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
        initialValues={tag ? { name: tag.name, color: tag.color } : { color: 'blue' }}
      >
        <Form.Item
          label="Name"
          name="name"
          required
          rules={[{ required: true, whitespace: true, message: 'Name the tag.' }]}
        >
          <Input maxLength={50} autoFocus />
        </Form.Item>
        <Form.Item label="Colour" name="color">
          <Select
            aria-label="Colour"
            options={TAG_COLORS.map((c) => ({
              value: c,
              title: c,
              label: (
                <Tag color={c === 'default' ? undefined : c}>{c === 'default' ? 'Grey' : c}</Tag>
              ),
            }))}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
