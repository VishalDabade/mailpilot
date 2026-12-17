import { SendOutlined } from '@ant-design/icons';
import { Alert, Form, Input, Modal, Select, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useAuth } from '@/shared/auth/useAuth';
import { useToast } from '@/shared/ui/toast';
import {
  MAX_TEST_RECIPIENTS,
  PROVIDER_PERMS,
  providersApi,
  testEmailsApi,
  type EmailProvider,
} from './providerApi';
import { sendersApi, type Sender } from './domainApi';

const FROM_KEY = 'mailpilot.testEmail.from';
const DEFAULT = '';
/** In the From select: an address typed for this test instead of a sender. */
const OTHER = 'other';

interface Remembered {
  fromEmail: string;
  fromName: string;
}

function remembered(): Remembered | null {
  try {
    const v = JSON.parse(localStorage.getItem(FROM_KEY) ?? 'null') as Remembered | null;
    return v && typeof v.fromEmail === 'string' ? v : null;
  } catch {
    return null;
  }
}

interface Values {
  providerId: string;
  senderId: string;
  fromName: string;
  fromEmail: string;
  to: string[];
  subject: string;
}

/**
 * "Send test": the email goes out now, through a provider, to at most five addresses, with "[Test]"
 * before the subject. It comes from a sender (the default one first), or from an address typed for the
 * test, which is remembered for next time.
 */
export function SendTestDialog({
  subject,
  html,
  providerId,
  senderId: preferredSender,
  onClose,
}: {
  subject: string;
  /** The email to send; called when Send is pressed (so it is the latest). */
  html: () => string | Promise<string>;
  /** Preselect this provider (from the providers page). */
  providerId?: string;
  /** Start from this sender (a campaign's) instead of the default one. */
  senderId?: string | null;
  onClose: () => void;
}) {
  const { user, hasPermission } = useAuth();
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const [providers, setProviders] = useState<EmailProvider[] | null>(null);
  const [senders, setSenders] = useState<Sender[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const canSeeProviders = hasPermission(PROVIDER_PERMS.view);
  const last = remembered();

  useEffect(() => {
    if (!canSeeProviders) return undefined;
    const ctrl = new AbortController();
    providersApi
      .list(ctrl.signal)
      .then((r) => setProviders(r.data))
      .catch(() => setProviders(null));
    return () => ctrl.abort();
  }, [canSeeProviders]);

  useEffect(() => {
    const ctrl = new AbortController();
    sendersApi
      .list(ctrl.signal)
      .then((r) => {
        setSenders(r.data);
        // start from the default sender, unless someone already chose
        const first =
          r.data.find((x) => x.id === preferredSender && x.canSend) ??
          r.data.find((x) => x.isDefault && x.canSend) ??
          r.data.find((x) => x.canSend);
        if (first && !form.isFieldTouched('senderId')) form.setFieldValue('senderId', first.id);
      })
      .catch(() => setSenders([]));
    return () => ctrl.abort();
  }, [form, preferredSender]);

  const senderId = Form.useWatch('senderId', form) ?? OTHER;
  const typed = senderId === OTHER;
  const usable = (providers ?? []).filter((p) => p.enabled);
  const noProvider = providers !== null && usable.length === 0;

  const send = async (v: Values) => {
    setBusy(true);
    setError(null);
    try {
      const r = await testEmailsApi.send({
        providerId: v.providerId || null,
        senderId: typed ? null : v.senderId,
        fromEmail: typed ? v.fromEmail.trim() : undefined,
        fromName: typed ? v.fromName.trim() || undefined : undefined,
        to: v.to.map((t) => t.trim()).filter(Boolean),
        subject: v.subject,
        html: await html(),
      });
      if (typed) {
        localStorage.setItem(
          FROM_KEY,
          JSON.stringify({ fromEmail: v.fromEmail.trim(), fromName: v.fromName.trim() }),
        );
      }
      toast.success(`Test email sent to ${r.data.to.join(', ')} through ${r.data.providerName}.`);
      onClose();
    } catch (err) {
      if (err instanceof ApiError && err.details.length) {
        form.setFields(
          err.details
            .filter((d) => ['fromEmail', 'fromName', 'to', 'subject'].includes(d.field))
            .map((d) => ({ name: d.field as keyof Values, errors: [d.message] })),
        );
      }
      setError(err instanceof ApiError ? err.message : 'The test email could not be sent.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Send a test email"
      okText="Send"
      okButtonProps={{ icon: <SendOutlined />, loading: busy, disabled: noProvider }}
      onOk={() => form.submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={520}
    >
      {noProvider && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title="No email provider is turned on."
          description="Add one under Deliverability, Email providers, then send the test."
        />
      )}
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark={false}
        onFinish={(v) => void send(v)}
        initialValues={{
          providerId: providerId ?? DEFAULT,
          senderId: OTHER,
          fromName: last?.fromName ?? user?.name ?? '',
          fromEmail: last?.fromEmail ?? user?.email ?? '',
          to: user?.email ? [user.email] : [],
          subject,
        }}
      >
        {canSeeProviders && usable.length > 1 && (
          <Form.Item name="providerId" label="Send through">
            <Select
              options={[
                {
                  value: DEFAULT,
                  label: `Default (${usable.find((p) => p.isDefault)?.name ?? 'none'})`,
                },
                ...usable.map((p) => ({ value: p.id, label: p.name })),
              ]}
            />
          </Form.Item>
        )}
        <Form.Item
          name="to"
          label={`To (at most ${MAX_TEST_RECIPIENTS})`}
          rules={[
            { required: true, message: 'Enter at least one address.' },
            {
              validator: (_, v: string[]) =>
                (v ?? []).length > MAX_TEST_RECIPIENTS
                  ? Promise.reject(new Error(`At most ${MAX_TEST_RECIPIENTS} addresses.`))
                  : Promise.resolve(),
            },
          ]}
        >
          <Select
            mode="tags"
            open={false}
            suffix={null}
            tokenSeparators={[',', ' ', ';']}
            placeholder="name@example.com"
            aria-label="To"
          />
        </Form.Item>
        <Form.Item name="senderId" label="From">
          <Select
            aria-label="From"
            options={[
              ...senders.map((x) => ({
                value: x.id,
                disabled: !x.canSend,
                label: `${x.name} <${x.email}>${x.isDefault ? ' · default' : ''}${x.canSend ? '' : " · can't send"}`,
              })),
              { value: OTHER, label: 'Another address, for this test' },
            ]}
          />
        </Form.Item>
        {typed && (
          <>
            <Form.Item
              name="fromEmail"
              label="From address"
              rules={[
                { required: true, message: 'Enter the address the email comes from.' },
                { type: 'email', message: 'Not a valid address.' },
              ]}
              extra="Many providers send only from addresses they know. Senders on verified domains reach inboxes more often."
            >
              <Input maxLength={320} />
            </Form.Item>
            <Form.Item name="fromName" label="From name">
              <Input maxLength={100} />
            </Form.Item>
          </>
        )}
        <Form.Item
          name="subject"
          label="Subject"
          rules={[{ required: true, whitespace: true, message: 'Enter a subject.' }]}
        >
          <Input prefix="[Test]" maxLength={200} />
        </Form.Item>
      </Form>
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        Variables are filled in as for you (your name and email); others show their fallback text.
      </Typography.Text>
    </Modal>
  );
}
