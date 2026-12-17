import { Alert, Form, Input, Modal, Select, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { formatDateTime } from '@/shared/ui/format';
import { serverFieldErrors } from '@/shared/ui/formErrors';
import { useToast } from '@/shared/ui/toast';
import { validateInvite, type InviteValues } from './accessForms';
import { accessApi, type Invited, type Role, type UserDetail } from './api';
import { InvitationLink } from './InvitationLink';

const EMPTY: InviteValues = { name: '', email: '', roleIds: [] };

/** A form rule from the shared validation (the same rules the backend applies). */
const rule = (field: keyof InviteValues) => ({
  validator: (_: unknown, value: unknown) => {
    const message = validateInvite({ ...EMPTY, [field]: value ?? EMPTY[field] })[field];
    return message ? Promise.reject(new Error(message)) : Promise.resolve();
  },
});

/** Invite only: a new user with roles gets a 72-hour link to set their password. */
export function InviteUserDialog({
  roles,
  onDone,
  onClose,
}: {
  roles: Role[];
  onDone: (user: UserDetail) => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<InviteValues>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [invited, setInvited] = useState<Invited | null>(null);

  const submit = async () => {
    if (busy) return;
    let values: InviteValues;
    try {
      values = { ...EMPTY, ...(await form.validateFields()) };
    } catch {
      return; // field errors are shown by the form, and clear as each field is fixed
    }

    setBusy(true);
    setError(null);
    try {
      const { data } = await accessApi.invite({
        name: values.name.trim(),
        email: values.email.trim(),
        roleIds: values.roleIds,
      });
      toast.success(`Invitation sent to ${data.user.email}.`);
      setInvited(data);
      setBusy(false);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      if (err.code === 'EMAIL_TAKEN') {
        form.setFields([
          { name: 'email', errors: ['This email address already has a MailPilot account.'] },
        ]);
      } else if (err.code === 'SUPER_ADMIN_ONLY') {
        form.setFields([{ name: 'roleIds', errors: [err.message] }]);
      } else if (err.kind === 'validation') {
        const fields = serverFieldErrors(err);
        const known = (['name', 'email', 'roleIds'] as const).filter((f) => fields[f]);
        form.setFields(known.map((name) => ({ name, errors: [fields[name] ?? ''] })));
        if (!known.length) setError(err.message);
      } else {
        setError(err.message);
      }
      setBusy(false);
    }
  };

  if (invited) {
    return (
      <Modal
        open
        title="Invitation sent"
        okText="Done"
        cancelButtonProps={{ style: { display: 'none' } }}
        onOk={() => onDone(invited.user)}
        onCancel={() => onDone(invited.user)}
        destroyOnHidden
      >
        <Typography.Paragraph>
          We emailed {invited.user.name} ({invited.user.email}) a link to set their password. You
          can also copy the link and share it yourself, for example in chat.
        </Typography.Paragraph>
        <InvitationLink link={invited.invitationLink} expiresAt={invited.linkExpiresAt} />
      </Modal>
    );
  }

  return (
    <Modal
      open
      title="Invite a user"
      okText="Send invitation"
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      <Typography.Paragraph type="secondary">
        They receive a link to set their password. The link works for 72 hours
        {` (until about ${formatDateTime(new Date(Date.now() + 72 * 3_600_000).toISOString())})`}.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} role="alert" />
      )}
      <Form
        form={form}
        layout="vertical"
        requiredMark
        noValidate
        initialValues={EMPTY}
        onFinish={() => void submit()}
      >
        <Form.Item label="Full name" name="name" required rules={[rule('name')]}>
          <Input maxLength={200} autoFocus autoComplete="off" />
        </Form.Item>
        <Form.Item
          label="Work email"
          name="email"
          required
          rules={[rule('email')]}
          extra="This is their sign-in name."
        >
          <Input type="email" maxLength={254} autoComplete="off" />
        </Form.Item>
        <Form.Item
          label="Roles"
          name="roleIds"
          required
          rules={[rule('roleIds')]}
          extra="Permissions are the combination of all roles."
        >
          <Select
            mode="multiple"
            aria-label="Roles"
            placeholder="Choose roles"
            optionFilterProp="label"
            options={roles.map((r) => ({
              value: r.id,
              label: r.name,
              title: r.name,
            }))}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
