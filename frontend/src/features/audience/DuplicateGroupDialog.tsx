import { Alert, Form, Input, Modal, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { contactCount, groupsApi, type ContactGroup } from './api';

/** Makes a new group with the same settings and contacts, under a new name. */
export function DuplicateGroupDialog({
  group,
  onClose,
  onDone,
}: {
  group: { id: string; name: string; contacts: number };
  onClose: () => void;
  onDone: (copy: ContactGroup) => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<{ name: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (busy) return;
    let v: { name: string };
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const copy = (await groupsApi.duplicate(group.id, v.name.trim())).data;
      toast.success(`${copy.name} created with ${contactCount(copy.contacts)}.`);
      onDone(copy);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Duplicate ${group.name}`}
      okText="Duplicate"
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      <Typography.Paragraph>
        The new group gets the same description, category, colour and status, and the{' '}
        {contactCount(group.contacts)} in this one that you can see.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        noValidate
        initialValues={{ name: `${group.name} (copy)` }}
      >
        <Form.Item
          label="Name of the new group"
          name="name"
          required
          rules={[{ required: true, whitespace: true, message: 'Name the new group.' }]}
        >
          <Input maxLength={100} autoFocus />
        </Form.Item>
      </Form>
    </Modal>
  );
}
