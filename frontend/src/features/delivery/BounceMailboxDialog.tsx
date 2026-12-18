/** Add or change a bounce mailbox (T-01). */
import { Alert, Col, Form, Input, InputNumber, Modal, Row, Select, Switch, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { IMAP_SECURITY, type BounceMailbox, type MailboxInput } from './bounceApi';
import type { SmtpSecurity } from './providerApi';

interface Values {
  name: string;
  host: string;
  port: number | null;
  security: SmtpSecurity;
  username: string;
  password: string;
  folder: string;
  enabled: boolean;
}

const FIELDS: (keyof Values)[] = [
  'name',
  'host',
  'port',
  'security',
  'username',
  'password',
  'folder',
];

export function BounceMailboxDialog({
  mailbox,
  onSave,
  onClose,
}: {
  /** Null adds a new one. */
  mailbox: BounceMailbox | null;
  /** Throws to keep the dialog open with the error. */
  onSave: (input: MailboxInput) => Promise<void>;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Values>();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const editing = mailbox !== null;

  const submit = async (v: Values) => {
    setBusy(true);
    setError(null);
    try {
      await onSave({
        name: v.name,
        host: v.host,
        port: v.port,
        security: v.security,
        username: v.username.trim(),
        password: v.password ?? '',
        folder: v.folder?.trim() || 'INBOX',
        enabled: v.enabled,
      });
    } catch (err) {
      if (err instanceof ApiError) {
        form.setFields(
          err.details
            .filter((d) => FIELDS.includes(d.field as keyof Values))
            .map((d) => ({ name: d.field as keyof Values, errors: [d.message] })),
        );
      }
      setError(err instanceof ApiError ? err.message : 'The mailbox could not be saved.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={editing ? `Edit ${mailbox.name}` : 'Add a bounce mailbox'}
      okText={editing ? 'Save and read' : 'Add and read'}
      okButtonProps={{ loading: busy }}
      onOk={() => form.submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={600}
    >
      <Typography.Paragraph type="secondary">
        Bounces come back to the From address of each email, for example news@yourdomain.com. Enter
        the IMAP sign-in of the mailbox that receives them. MailPilot only reads it: nothing is
        marked as read, moved or deleted.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark={false}
        onFinish={(v) => void submit(v)}
        initialValues={{
          name: mailbox?.name ?? '',
          host: mailbox?.host ?? '',
          port: mailbox?.port ?? 993,
          security: mailbox?.security ?? 'SSL',
          username: mailbox?.username ?? '',
          password: '',
          folder: mailbox?.folder ?? 'INBOX',
          enabled: mailbox?.enabled ?? true,
        }}
      >
        <Form.Item
          name="name"
          label="Name"
          rules={[{ required: true, whitespace: true, message: 'Give the mailbox a name' }]}
        >
          <Input maxLength={100} placeholder="nexvitait.com bounces" />
        </Form.Item>
        <Row gutter={12}>
          <Col xs={24} sm={12}>
            <Form.Item
              name="host"
              label="IMAP server"
              rules={[{ required: true, whitespace: true, message: 'Enter the IMAP server' }]}
            >
              <Input maxLength={255} placeholder="imap.hostinger.com" />
            </Form.Item>
          </Col>
          <Col xs={12} sm={6}>
            <Form.Item name="security" label="Security">
              <Select
                options={IMAP_SECURITY.map((o) => ({ value: o.value, label: o.label }))}
                onChange={(v: SmtpSecurity) =>
                  form.setFieldValue('port', IMAP_SECURITY.find((o) => o.value === v)?.port ?? 993)
                }
              />
            </Form.Item>
          </Col>
          <Col xs={12} sm={6}>
            <Form.Item
              name="port"
              label="Port"
              rules={[{ required: true, message: 'Enter the port' }]}
            >
              <InputNumber min={1} max={65535} precision={0} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
        </Row>
        <Form.Item
          name="username"
          label="Sign-in name"
          extra="Usually the mailbox's address."
          rules={[{ required: true, whitespace: true, message: 'Enter the sign-in name' }]}
        >
          <Input maxLength={320} autoComplete="off" placeholder="news@yourdomain.com" />
        </Form.Item>
        <Form.Item
          name="password"
          label="Password"
          extra={
            editing
              ? 'Leave empty to keep the saved password.'
              : 'Kept encrypted; never shown again. Microsoft 365 and Gmail may need an app password, or may not allow IMAP sign-in with a password.'
          }
          rules={editing ? [] : [{ required: true, message: 'Enter the password' }]}
        >
          <Input.Password maxLength={500} autoComplete="new-password" />
        </Form.Item>
        <Row gutter={12}>
          <Col xs={24} sm={16}>
            <Form.Item
              name="folder"
              label="Folder"
              extra="Where the bounces arrive; usually INBOX."
            >
              <Input maxLength={200} />
            </Form.Item>
          </Col>
          <Col xs={24} sm={8}>
            <Form.Item name="enabled" label="Read it" valuePropName="checked">
              <Switch checkedChildren="On" unCheckedChildren="Off" />
            </Form.Item>
          </Col>
        </Row>
      </Form>
    </Modal>
  );
}
