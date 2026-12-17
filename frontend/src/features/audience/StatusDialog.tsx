import { Alert, Checkbox, Form, Input, Modal } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { contactsApi, contactName, type Contact } from './api';

interface Values {
  reason: string;
  consent: boolean;
}

/** Subscribe or unsubscribe a contact by hand, with a reason; subscribing needs consent. */
export function StatusDialog({
  contact,
  onClose,
  onDone,
}: {
  contact: Contact;
  onClose: () => void;
  onDone: (contact: Contact) => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const subscribing = contact.status === 'UNSUBSCRIBED';
  const to = subscribing ? 'SUBSCRIBED' : 'UNSUBSCRIBED';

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
      const r = await contactsApi.changeStatus(contact.id, {
        status: to,
        reason: v.reason.trim(),
        consent: subscribing && v.consent,
      });
      toast.success(subscribing ? 'Contact subscribed.' : 'Contact unsubscribed.');
      onDone(r.data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`${subscribing ? 'Subscribe' : 'Unsubscribe'} ${contactName(contact)}`}
      okText={subscribing ? 'Subscribe' : 'Unsubscribe'}
      okButtonProps={{ loading: busy, danger: !subscribing }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form form={form} layout="vertical" noValidate initialValues={{ consent: false }}>
        <Form.Item
          label="Reason"
          name="reason"
          required
          rules={[{ required: true, whitespace: true, message: 'Say why, for the history.' }]}
          extra="Kept in the contact's status history."
        >
          <Input.TextArea maxLength={500} rows={2} autoFocus />
        </Form.Item>
        {subscribing && (
          <Form.Item
            name="consent"
            valuePropName="checked"
            rules={[
              {
                validator: (_, checked: boolean) =>
                  checked
                    ? Promise.resolve()
                    : Promise.reject(new Error('Only subscribe people who agreed to it.')),
              },
            ]}
          >
            <Checkbox>This person agreed to receive email from us again.</Checkbox>
          </Form.Item>
        )}
      </Form>
    </Modal>
  );
}
