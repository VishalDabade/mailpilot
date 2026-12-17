import { Alert, Form, Input, Modal, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { accessApi, type UserDetail } from './api';

interface Props {
  user: UserDetail;
  onDone: (updated: UserDetail) => void;
  onClose: () => void;
}

const STALE =
  'Someone else changed this user meanwhile. Close this dialog to see the latest details.';

/** Change the display name; the version guards against overwriting someone else's change. */
export function EditUserDialog({ user, onDone, onClose }: Props) {
  const toast = useToast();
  const [form] = Form.useForm<{ name: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [unchanged, setUnchanged] = useState(true);

  const submit = async () => {
    if (busy) return;
    let name: string;
    try {
      name = (await form.validateFields()).name.trim();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const { data } = await accessApi.renameUser(user.id, { version: user.version, name });
      toast.success('Name saved.');
      onDone(data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.kind === 'conflict' ? STALE : err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Edit user"
      okText="Save"
      okButtonProps={{ loading: busy, disabled: unchanged }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} role="alert" />
      )}
      <Form
        form={form}
        noValidate
        layout="vertical"
        requiredMark
        initialValues={{ name: user.name }}
        onValuesChange={(_, all) => setUnchanged(all.name === user.name)}
        onFinish={() => void submit()}
      >
        <Form.Item
          label="Full name"
          name="name"
          required
          rules={[
            {
              validator: (_, v?: string) =>
                (v ?? '').trim()
                  ? Promise.resolve()
                  : Promise.reject(new Error('Enter the person’s name.')),
            },
          ]}
        >
          <Input maxLength={200} autoFocus />
        </Form.Item>
      </Form>
      <Typography.Text type="secondary">
        The sign-in email <Typography.Text code>{user.email}</Typography.Text> cannot be changed.
      </Typography.Text>
    </Modal>
  );
}

/** Confirm before blocking sign-in. */
export function DeactivateUserDialog({ user, onDone, onClose }: Props) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      const { data } = await accessApi.deactivate(user.id);
      toast.success(`${data.name} can no longer sign in.`);
      onDone(data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Deactivate ${user.name}?`}
      okText="Deactivate user"
      okButtonProps={{ danger: true, loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} role="alert" />
      )}
      <Alert
        type="warning"
        showIcon
        title="They cannot sign in or get new access, and their sessions end now. An app already open signs out within 15 minutes. Their account and history are kept, and you can reactivate them later."
      />
    </Modal>
  );
}
