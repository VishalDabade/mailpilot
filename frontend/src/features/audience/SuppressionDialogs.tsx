import { InboxOutlined } from '@ant-design/icons';
import { Alert, Drawer, Form, Input, Modal, Select, Timeline, Typography, Upload } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  REASON_LABELS,
  reasonLabel,
  SOURCE_LABELS,
  splitAddresses,
  SUPPRESS_AT_ONCE,
  SUPPRESSION_FILE_MAX_BYTES,
  SUPPRESSION_REASONS,
  suppressionsApi,
  type SuppressionImport,
  type SuppressionReason,
} from './suppressionApi';

const REASON_OPTIONS = SUPPRESSION_REASONS.map((r) => ({ value: r, label: REASON_LABELS[r] }));

/** Paste addresses to suppress, with a reason and a note. */
export function AddSuppressionDialog({
  onClose,
  onDone,
}: {
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<{ emails: string; reason: SuppressionReason; note?: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    let v;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    const emails = splitAddresses(v.emails);
    if (emails.length > SUPPRESS_AT_ONCE) {
      setError(
        `At most ${SUPPRESS_AT_ONCE.toLocaleString()} addresses at a time; import a file for more.`,
      );
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const r = (await suppressionsApi.add(emails, v.reason, v.note ?? '')).data;
      const parts = [`${r.added.toLocaleString()} added`];
      if (r.already) parts.push(`${r.already.toLocaleString()} already on the list`);
      if (r.contactsChanged) parts.push(`${r.contactsChanged.toLocaleString()} contacts changed`);
      toast.success(`${parts.join(', ')}.`);
      if (r.invalid.length) {
        toast.error(
          `${r.invalid.length} not added, not email addresses: ${r.invalid.slice(0, 3).join(', ')}${r.invalid.length > 3 ? '…' : ''}`,
        );
      }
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
      title="Suppress addresses"
      okText="Suppress"
      confirmLoading={busy}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form form={form} layout="vertical" initialValues={{ reason: 'MANUAL' }}>
        <Form.Item
          label="Email addresses"
          name="emails"
          extra="One per line, or separated by commas or spaces. Their contacts stop getting email."
          rules={[{ required: true, whitespace: true, message: 'Enter at least one address.' }]}
        >
          <Input.TextArea rows={6} aria-label="Email addresses" />
        </Form.Item>
        <Form.Item label="Reason" name="reason">
          <Select aria-label="Reason" options={REASON_OPTIONS} />
        </Form.Item>
        <Form.Item label="Note" name="note" rules={[{ max: 500 }]}>
          <Input aria-label="Note" placeholder="Optional" />
        </Form.Item>
      </Form>
    </Modal>
  );
}

/** Take addresses off the list; a reason is required and contacts become unsubscribed. */
export function LiftDialog({
  emails,
  onClose,
  onDone,
}: {
  emails: string[];
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<{ reason: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const what = emails.length === 1 ? emails[0] : `${emails.length.toLocaleString()} addresses`;

  const submit = async () => {
    let v;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const r = (await suppressionsApi.lift(emails, v.reason.trim())).data;
      toast.success(
        `${r.lifted.toLocaleString()} taken off the list${r.contactsChanged ? `; ${r.contactsChanged.toLocaleString()} contacts are now unsubscribed` : ''}.`,
      );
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
      title={`Lift suppression: ${what}`}
      okText="Lift"
      okButtonProps={{ danger: true }}
      confirmLoading={busy}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Typography.Paragraph>
        Their contacts become <strong>unsubscribed</strong>, not subscribed. To email them again,
        subscribe them on the contact page with the person&apos;s consent.
      </Typography.Paragraph>
      <Form form={form} layout="vertical">
        <Form.Item
          label="Why may they get email again?"
          name="reason"
          rules={[
            { required: true, whitespace: true, message: 'Give a reason.' },
            { max: 500, message: 'At most 500 characters.' },
          ]}
        >
          <Input aria-label="Reason for lifting" />
        </Form.Item>
      </Form>
    </Modal>
  );
}

/** Upload a .csv or .xlsx file of addresses. */
export function ImportSuppressionDialog({
  onClose,
  onDone,
}: {
  onClose: () => void;
  onDone: (i: SuppressionImport) => void;
}) {
  const toast = useToast();
  const [file, setFile] = useState<File | null>(null);
  const [reason, setReason] = useState<SuppressionReason>('MANUAL');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (!file) {
      setError('Choose a file.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const i = (await suppressionsApi.upload(file, reason, note)).data;
      if (i.status === 'DONE') {
        toast.success(
          `${i.added.toLocaleString()} added, ${i.already.toLocaleString()} already on the list, ${i.invalid.toLocaleString()} not valid.`,
        );
      } else if (i.status === 'FAILED') {
        toast.error(i.message ?? 'The file could not be read.');
      } else {
        toast.success('The file is being read in the background; you will get a notification.');
      }
      onDone(i);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Import addresses to suppress"
      okText="Import"
      okButtonProps={{ disabled: !file }}
      confirmLoading={busy}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Upload.Dragger
        accept=".csv,.xlsx"
        multiple={false}
        showUploadList={false}
        beforeUpload={(f) => {
          const name = f.name.toLowerCase();
          if (!name.endsWith('.csv') && !name.endsWith('.xlsx')) {
            setError('Choose a .csv or .xlsx file.');
          } else if (f.size > SUPPRESSION_FILE_MAX_BYTES) {
            setError('The file is larger than 20 MB. Split it into smaller files.');
          } else {
            setError(null);
            setFile(f);
          }
          return false;
        }}
      >
        <p className="ant-upload-drag-icon">
          <InboxOutlined />
        </p>
        <p className="ant-upload-text">{file ? file.name : 'Click or drop a .csv or .xlsx file'}</p>
        <p className="ant-upload-hint">
          A column titled Email (or the addresses in the first column). An optional Reason column
          (hard bounce, complaint, invalid, manual) overrides the reason below. Up to 20 MB.
        </p>
      </Upload.Dragger>
      <Form layout="vertical" style={{ marginTop: 16 }}>
        <Form.Item label="Reason">
          <Select
            aria-label="Reason"
            value={reason}
            onChange={setReason}
            options={REASON_OPTIONS}
          />
        </Form.Item>
        <Form.Item label="Note">
          <Input
            aria-label="Note"
            placeholder="Optional, e.g. where the list came from"
            maxLength={500}
            value={note}
            onChange={(e) => setNote(e.target.value)}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}

/** Everything that happened to one address. */
export function SuppressionHistoryDrawer({
  email,
  onClose,
}: {
  email: string;
  onClose: () => void;
}) {
  const { data, error, isLoading, reload } = useApiQuery(`suppression:history:${email}`, (signal) =>
    suppressionsApi.history(email, signal),
  );
  return (
    <Drawer open title={email} onClose={onClose} size="default">
      {error && !data ? (
        <ErrorState error={error} onRetry={reload} />
      ) : (
        <Timeline
          items={[
            ...(data ?? []).map((e) => ({
              color: e.action === 'ADDED' ? 'red' : 'green',
              content: (
                <div>
                  <Typography.Text strong>
                    {e.action === 'ADDED'
                      ? `Suppressed: ${reasonLabel(e.reason)}`
                      : 'Taken off the list'}
                  </Typography.Text>
                  <br />
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {formatDateTime(e.occurredAt)} · {e.actorName}
                    {e.source ? ` · ${SOURCE_LABELS[e.source] ?? e.source}` : ''}
                  </Typography.Text>
                  {e.note && <div>{e.note}</div>}
                </div>
              ),
            })),
            ...(isLoading ? [{ key: 'loading', loading: true, content: 'Loading…' }] : []),
          ]}
        />
      )}
    </Drawer>
  );
}

/** Suppress one contact's address (the contact page). */
export function SuppressContactDialog({
  contactId,
  email,
  onClose,
  onDone,
}: {
  contactId: string;
  email: string;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<{ reason: SuppressionReason; note?: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    const v = await form.validateFields().catch(() => null);
    if (!v) return;
    setBusy(true);
    setError(null);
    try {
      await suppressionsApi.suppressContact(contactId, v.reason, v.note ?? '');
      toast.success(`${email} is on the suppression list and will not get marketing email.`);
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
      title={`Suppress ${email}`}
      okText="Suppress"
      okButtonProps={{ danger: true }}
      confirmLoading={busy}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Typography.Paragraph>
        The address goes on the suppression list: it never gets marketing email, even if the contact
        is deleted and added again. Only someone who may lift suppressions can undo this.
      </Typography.Paragraph>
      <Form form={form} layout="vertical" initialValues={{ reason: 'MANUAL' }}>
        <Form.Item label="Reason" name="reason">
          <Select aria-label="Reason" options={REASON_OPTIONS} />
        </Form.Item>
        <Form.Item label="Note" name="note" rules={[{ max: 500 }]}>
          <Input aria-label="Note" placeholder="Optional" />
        </Form.Item>
      </Form>
    </Modal>
  );
}
