import { Alert, Form, Input, Modal } from 'antd';
import { useState } from 'react';
import { settingsApi } from '@/features/settings/api';
import { ApiError } from '@/shared/api/client';
import { renewSession } from '@/shared/auth/renew';
import { serverFieldErrors } from '@/shared/ui/formErrors';
import { useToast } from '@/shared/ui/toast';

/** Changes your own name. The email address is your sign-in and only an administrator changes it. */
export function RenameDialog({
  name,
  onClose,
  onDone,
}: {
  name: string;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<{ name: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (busy) return;
    let value: string;
    try {
      value = (await form.validateFields()).name.trim();
    } catch {
      return;
    }
    if (value === name) {
      onClose();
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await settingsApi.rename(value);
      toast.success('Your name is changed.');
      // The header shows the name from the sign-in token: fetch a fresh one now, not in 15 minutes.
      void renewSession().catch(() => undefined);
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      const field = err.kind === 'validation' ? serverFieldErrors(err).name : undefined;
      if (field) form.setFields([{ name: 'name', errors: [field] }]);
      else setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Change your name"
      okText="Save name"
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        noValidate
        initialValues={{ name }}
        onFinish={() => void submit()}
      >
        <Form.Item
          label="Full name"
          name="name"
          required
          rules={[{ required: true, whitespace: true, message: 'Enter your name.' }]}
          extra="Shown to your team and in the history of what you change."
        >
          <Input maxLength={200} autoFocus autoComplete="name" />
        </Form.Item>
      </Form>
    </Modal>
  );
}
