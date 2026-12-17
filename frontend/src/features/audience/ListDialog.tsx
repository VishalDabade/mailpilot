import { Alert, Form, Input, Modal } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { listsApi, type ContactList } from './api';

interface Values {
  name: string;
  description?: string;
}

/** Creates a list, or renames one and changes its description. */
export function ListDialog({
  list,
  onClose,
  onDone,
}: {
  list?: ContactList;
  onClose: () => void;
  onDone: (list: ContactList) => void;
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
    const description = v.description?.trim() || null;
    try {
      const saved = list
        ? await listsApi.update(list.id, list.version, v.name.trim(), description)
        : await listsApi.create(v.name.trim(), description);
      toast.success(list ? 'List saved.' : 'List created.');
      onDone(saved.data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={list ? 'Edit list' : 'New list'}
      okText={list ? 'Save list' : 'Create list'}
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
        initialValues={list ? { name: list.name, description: list.description ?? '' } : {}}
      >
        <Form.Item
          label="Name"
          name="name"
          required
          rules={[{ required: true, whitespace: true, message: 'Name the list.' }]}
        >
          <Input maxLength={100} autoFocus />
        </Form.Item>
        <Form.Item label="Description" name="description">
          <Input.TextArea maxLength={500} showCount autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
      </Form>
    </Modal>
  );
}
