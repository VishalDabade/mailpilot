/**
 * Add sending account: one form that sets up an address end to end. (1) Who sends, (2) the email host and how
 * to send (servers filled from the host, every field editable), (3) the mailbox read for replies and bounces
 * (by default the same sign-in; Microsoft 365 by app sign-in). Test connection checks everything without
 * saving; Save account creates the email provider, the sender and the mailbox together, or nothing.
 */
import { CheckCircleFilled, CloseCircleFilled, ExclamationCircleFilled } from '@ant-design/icons';
import {
  Alert,
  Avatar,
  Button,
  Card,
  Checkbox,
  Col,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Radio,
  Row,
  Segmented,
  Select,
  Space,
  Switch,
  Typography,
  theme,
} from 'antd';
import { useState, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import {
  accountsApi,
  PRESETS,
  type AccountCheck,
  type AccountInput,
  suggestImap,
  type HostPreset,
} from './accountApi';
import { MicrosoftSetup } from './BounceMailboxDialog';
import { SECURITY_OPTIONS, SES_REGIONS, type SmtpSecurity } from './providerApi';

interface Values {
  email: string;
  name?: string;
  replyTo?: string;
  smtpHost?: string;
  smtpPort?: number;
  smtpSecurity: SmtpSecurity;
  region?: string;
  smtpUsername?: string;
  smtpPassword?: string;
  readInbox: boolean;
  sameSignIn: boolean;
  imapHost?: string;
  imapPort?: number;
  folder?: string;
  imapUsername?: string;
  imapPassword?: string;
  /** How a Microsoft 365 mailbox is read. */
  microsoftRead: 'GRAPH' | 'MICROSOFT';
  tenantId?: string;
  clientId?: string;
  clientSecret?: string;
  makeDefault: boolean;
}

const PART_LABELS: Record<AccountCheck['part'], string> = {
  SENDING: 'Sending',
  DOMAIN: 'Domain',
  MAILBOX: 'Replies and bounces',
};

function Step({ n, title, extra }: { n: number; title: string; extra?: ReactNode }) {
  const { token } = theme.useToken();
  return (
    <Flex justify="space-between" align="center" gap={8} wrap style={{ marginBottom: 12 }}>
      <Flex align="center" gap={8}>
        <Avatar size={22} style={{ background: token.colorPrimary, fontSize: 12 }}>
          {n}
        </Avatar>
        <Typography.Title level={5} style={{ margin: 0 }}>
          {title}
        </Typography.Title>
      </Flex>
      {extra}
    </Flex>
  );
}

function toInput(v: Values, host: HostPreset): AccountInput {
  const ses = host === 'ses';
  const microsoft = host === 'm365';
  const same = v.sameSignIn && !ses && !microsoft;
  return {
    email: v.email.trim(),
    name: v.name?.trim() || undefined,
    replyTo: v.replyTo?.trim() || undefined,
    kind: ses ? 'AMAZON_SES' : 'SMTP',
    smtpHost: ses ? undefined : v.smtpHost?.trim(),
    smtpPort: ses ? undefined : v.smtpPort,
    smtpSecurity: ses ? undefined : v.smtpSecurity,
    region: ses ? v.region : undefined,
    smtpUsername: v.smtpUsername?.trim() || v.email.trim(),
    smtpPassword: v.smtpPassword,
    readInbox: v.readInbox,
    imapHost: v.imapHost?.trim(),
    imapPort: v.imapPort,
    imapSecurity: 'SSL',
    imapUsername: same
      ? v.smtpUsername?.trim() || v.email.trim()
      : v.imapUsername?.trim() || v.email.trim(),
    imapPassword: microsoft ? v.clientSecret : same ? v.smtpPassword : v.imapPassword,
    folder: v.folder?.trim() || 'INBOX',
    imapAuth: microsoft ? v.microsoftRead : 'PASSWORD',
    tenantId: microsoft ? v.tenantId?.trim() : undefined,
    clientId: microsoft ? v.clientId?.trim() : undefined,
    makeDefault: v.makeDefault,
  };
}

export function SendingAccountDialog({
  open,
  onClose,
  onSaved,
}: {
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const [host, setHost] = useState<HostPreset>('m365');
  const [imapTouched, setImapTouched] = useState(false);
  const [checks, setChecks] = useState<AccountCheck[] | null>(null);
  const [testing, setTesting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const email = Form.useWatch('email', form) ?? '';
  const name = Form.useWatch('name', form) ?? '';
  const readInbox = Form.useWatch('readInbox', form) ?? true;
  const sameSignIn = Form.useWatch('sameSignIn', form) ?? true;
  const microsoftRead = Form.useWatch('microsoftRead', form) ?? 'GRAPH';
  const smtpHost = Form.useWatch('smtpHost', form) ?? '';
  const smtpPort = Form.useWatch('smtpPort', form);
  const region = Form.useWatch('region', form);
  const preset = PRESETS[host];
  const ses = host === 'ses';
  const microsoft = host === 'm365';
  const graph = microsoft && microsoftRead === 'GRAPH';

  const pickHost = (next: HostPreset) => {
    const p = PRESETS[next];
    setHost(next);
    setChecks(null);
    setImapTouched(false);
    form.setFieldsValue({
      smtpHost: p.smtpHost,
      smtpPort: p.smtpPort,
      smtpSecurity: p.smtpSecurity,
      imapHost: p.imapHost,
      imapPort: 993,
    });
  };

  const run = async (what: 'test' | 'save') => {
    setError(null);
    let values: Values;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    const input = toInput(values, host);
    if (what === 'test') {
      setTesting(true);
      try {
        const res = await accountsApi.test(input);
        setChecks(res.data);
      } catch (err) {
        setError(err instanceof ApiError ? err.message : 'The connection could not be tested.');
      } finally {
        setTesting(false);
      }
      return;
    }
    setSaving(true);
    try {
      const res = await accountsApi.create(input);
      toast.success(`${res.data.sender.email} is set up.`);
      form.resetFields();
      setChecks(null);
      onSaved();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The account could not be saved.');
    } finally {
      setSaving(false);
    }
  };

  const who = name.trim() || email.trim() || 'your address';
  const creates = [
    {
      kind: 'Email provider',
      name: email.trim() || 'The email address',
      detail: ses
        ? `Amazon SES${region ? `, ${region}` : ''}`
        : smtpHost
          ? `${smtpHost}${smtpPort ? ` : ${smtpPort}` : ''}`
          : 'Sending server',
    },
    {
      kind: 'Sender',
      name: name.trim() && email.trim() ? `${name.trim()} <${email.trim()}>` : who,
      detail: 'Sends through the provider above',
    },
    ...(readInbox
      ? [
          {
            kind: 'Mailbox for replies and bounces',
            name: name.trim() ? `${name.trim()} inbox` : who,
            detail: microsoft
              ? `Microsoft 365 app sign-in${graph ? ' (Microsoft Graph)' : ' (IMAP)'}, read every 5 minutes`
              : `${sameSignIn && !ses ? 'Same sign-in' : 'Own sign-in'}, read every 5 minutes`,
          },
        ]
      : []),
  ];

  return (
    <Modal
      title="Add sending account"
      open={open}
      onCancel={onClose}
      width={1040}
      destroyOnHidden
      footer={
        <Flex justify="space-between" gap={8} wrap>
          <Button onClick={() => void run('test')} loading={testing} disabled={saving}>
            Test connection
          </Button>
          <Space>
            <Button onClick={onClose} disabled={saving}>
              Cancel
            </Button>
            <Button type="primary" onClick={() => void run('save')} loading={saving}>
              Save account
            </Button>
          </Space>
        </Flex>
      }
    >
      <Typography.Paragraph type="secondary" style={{ marginTop: -4 }}>
        One form sets up sending, the sender, and the mailbox MailPilot reads for replies and
        bounces.
      </Typography.Paragraph>
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={{
          smtpHost: PRESETS.m365.smtpHost,
          smtpPort: PRESETS.m365.smtpPort,
          smtpSecurity: PRESETS.m365.smtpSecurity,
          imapHost: PRESETS.m365.imapHost,
          imapPort: 993,
          folder: 'INBOX',
          readInbox: true,
          sameSignIn: true,
          microsoftRead: 'GRAPH',
          makeDefault: false,
        }}
        onValuesChange={(changed: Partial<Values>) => {
          setChecks(null);
          if ('imapHost' in changed) setImapTouched(true);
          if ('smtpHost' in changed && host === 'other' && !imapTouched)
            form.setFieldValue('imapHost', suggestImap(changed.smtpHost ?? ''));
        }}
      >
        <Row gutter={24}>
          <Col xs={24} lg={16}>
            <Step n={1} title="Who sends" />
            <Row gutter={12}>
              <Col xs={24} md={9}>
                <Form.Item
                  name="email"
                  label="Email address"
                  rules={[
                    { required: true, message: 'Enter the address emails come from' },
                    { type: 'email', message: 'Enter a valid email address' },
                  ]}
                >
                  <Input placeholder="news@yourcompany.com" autoFocus />
                </Form.Item>
              </Col>
              <Col xs={24} md={7}>
                <Form.Item name="name" label="Display name">
                  <Input placeholder="Acme News" maxLength={100} />
                </Form.Item>
              </Col>
              <Col xs={24} md={8}>
                <Form.Item
                  name="replyTo"
                  label="Reply-to"
                  rules={[{ type: 'email', message: 'Enter a valid email address' }]}
                >
                  <Input placeholder="Same as the email address" />
                </Form.Item>
              </Col>
            </Row>

            <Step n={2} title="Email host and sending" />
            <Form.Item label="Email host" required>
              <Radio.Group
                optionType="button"
                buttonStyle="solid"
                value={host}
                onChange={(e) => pickHost(e.target.value as HostPreset)}
                options={(Object.keys(PRESETS) as HostPreset[]).map((k) => ({
                  value: k,
                  label: PRESETS[k].label,
                }))}
                aria-label="Email host"
              />
            </Form.Item>
            {ses ? (
              <Row gutter={12}>
                <Col xs={24} md={8}>
                  <Form.Item
                    name="region"
                    label="Region"
                    rules={[{ required: true, message: 'Choose the region' }]}
                  >
                    <Select showSearch={{ optionFilterProp: 'label' }} options={SES_REGIONS} />
                  </Form.Item>
                </Col>
                <Col xs={24} md={8}>
                  <Form.Item
                    name="smtpUsername"
                    label="SMTP user name"
                    rules={[{ required: true, message: 'Enter the SMTP user name' }]}
                  >
                    <Input placeholder="AKIA…" autoComplete="off" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={8}>
                  <Form.Item
                    name="smtpPassword"
                    label="SMTP password"
                    rules={[{ required: true, message: 'Enter the SMTP password' }]}
                  >
                    <Input.Password autoComplete="new-password" />
                  </Form.Item>
                </Col>
              </Row>
            ) : (
              <>
                <Row gutter={12}>
                  <Col xs={24} md={12}>
                    <Form.Item
                      name="smtpHost"
                      label="SMTP server"
                      rules={[{ required: true, message: 'Enter the sending server' }]}
                    >
                      <Input placeholder="smtp.yourhost.com" />
                    </Form.Item>
                  </Col>
                  <Col xs={12} md={5}>
                    <Form.Item
                      name="smtpPort"
                      label="Port"
                      rules={[{ required: true, message: 'Enter the port' }]}
                    >
                      <InputNumber min={1} max={65535} style={{ width: '100%' }} />
                    </Form.Item>
                  </Col>
                  <Col xs={12} md={7}>
                    <Form.Item name="smtpSecurity" label="Security">
                      <Select
                        options={SECURITY_OPTIONS.map((o) => ({ value: o.value, label: o.label }))}
                      />
                    </Form.Item>
                  </Col>
                </Row>
                <Row gutter={12}>
                  <Col xs={24} md={12}>
                    <Form.Item
                      name="smtpUsername"
                      label="Sign-in name"
                      tooltip="Usually the email address; leave empty to use it."
                    >
                      <Input placeholder={email || 'The email address'} autoComplete="off" />
                    </Form.Item>
                  </Col>
                  <Col xs={24} md={12}>
                    <Form.Item
                      name="smtpPassword"
                      label={preset.passwordLabel}
                      rules={[
                        {
                          required: true,
                          message: `Enter the ${preset.passwordLabel.toLowerCase()}`,
                        },
                      ]}
                    >
                      <Input.Password autoComplete="new-password" />
                    </Form.Item>
                  </Col>
                </Row>
              </>
            )}
            <Typography.Paragraph type="secondary" style={{ fontSize: 12, marginTop: -8 }}>
              {preset.hint}
            </Typography.Paragraph>

            <Step
              n={3}
              title="Replies and bounces"
              extra={
                <Flex align="center" gap={8}>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    Read this inbox
                  </Typography.Text>
                  <Form.Item name="readInbox" valuePropName="checked" noStyle>
                    <Switch size="small" aria-label="Read this inbox for replies and bounces" />
                  </Form.Item>
                </Flex>
              }
            />
            {readInbox ? (
              <>
                <Typography.Paragraph type="secondary" style={{ fontSize: 12, marginTop: -6 }}>
                  MailPilot only reads it: nothing in the mailbox is marked, moved or deleted.
                </Typography.Paragraph>
                {!ses && !microsoft && (
                  <Form.Item name="sameSignIn" valuePropName="checked">
                    <Checkbox>Use the same sign-in as for sending (recommended)</Checkbox>
                  </Form.Item>
                )}
                {microsoft && (
                  <Form.Item name="microsoftRead" label="Read the mailbox through">
                    <Segmented
                      options={[
                        { value: 'GRAPH', label: 'Microsoft Graph (recommended)' },
                        { value: 'MICROSOFT', label: 'IMAP' },
                      ]}
                    />
                  </Form.Item>
                )}
                <Row gutter={12}>
                  {!graph && (
                    <>
                      <Col xs={24} md={12}>
                        <Form.Item
                          name="imapHost"
                          label="IMAP server"
                          rules={[{ required: true, message: 'Enter the inbox (IMAP) server' }]}
                        >
                          <Input placeholder="imap.yourhost.com" />
                        </Form.Item>
                      </Col>
                      <Col xs={12} md={5}>
                        <Form.Item name="imapPort" label="Port">
                          <InputNumber min={1} max={65535} style={{ width: '100%' }} />
                        </Form.Item>
                      </Col>
                    </>
                  )}
                  <Col xs={12} md={7}>
                    <Form.Item name="folder" label="Folder">
                      <Input />
                    </Form.Item>
                  </Col>
                </Row>
                {microsoft && (
                  <>
                    <Alert
                      type="info"
                      showIcon
                      style={{ marginBottom: 12 }}
                      title={
                        graph
                          ? 'The app needs the Mail.Read application permission.'
                          : 'Microsoft 365 does not allow mailbox passwords over IMAP.'
                      }
                      description={
                        graph
                          ? 'MailPilot signs in to the mailbox as an app and can only read it. An administrator sets this up once.'
                          : 'MailPilot signs in to the mailbox as an app instead. An administrator sets this up once.'
                      }
                    />
                    <Row gutter={12}>
                      <Col xs={24} md={8}>
                        <Form.Item
                          name="tenantId"
                          label="Directory (tenant) ID"
                          rules={[{ required: true, message: 'Enter the tenant ID' }]}
                        >
                          <Input placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx" />
                        </Form.Item>
                      </Col>
                      <Col xs={24} md={8}>
                        <Form.Item
                          name="clientId"
                          label="Application (client) ID"
                          rules={[{ required: true, message: 'Enter the client ID' }]}
                        >
                          <Input placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx" />
                        </Form.Item>
                      </Col>
                      <Col xs={24} md={8}>
                        <Form.Item
                          name="clientSecret"
                          label="Client secret"
                          rules={[{ required: true, message: 'Enter the client secret' }]}
                        >
                          <Input.Password
                            autoComplete="new-password"
                            placeholder="Stored encrypted"
                          />
                        </Form.Item>
                      </Col>
                    </Row>
                    <MicrosoftSetup graph={graph} />
                  </>
                )}
                {(ses || (!microsoft && !sameSignIn)) && (
                  <Row gutter={12}>
                    <Col xs={24} md={12}>
                      <Form.Item name="imapUsername" label="Mailbox sign-in name">
                        <Input placeholder={email || 'The email address'} autoComplete="off" />
                      </Form.Item>
                    </Col>
                    <Col xs={24} md={12}>
                      <Form.Item
                        name="imapPassword"
                        label="Mailbox password"
                        rules={[{ required: true, message: 'Enter the mailbox password' }]}
                      >
                        <Input.Password autoComplete="new-password" />
                      </Form.Item>
                    </Col>
                  </Row>
                )}
              </>
            ) : (
              <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
                Replies and bounces to this address won’t be seen in MailPilot. You can add its
                mailbox later under Deliverability → Bounces.
              </Typography.Paragraph>
            )}

            {checks && (
              <Card
                size="small"
                title="Connection test"
                style={{ marginTop: 8 }}
                aria-live="polite"
              >
                <Flex vertical gap={8}>
                  {checks.map((c) => (
                    <Flex key={c.part} gap={10} align="flex-start">
                      {c.status === 'OK' ? (
                        <CheckCircleFilled style={{ color: token.colorSuccess, marginTop: 3 }} />
                      ) : c.status === 'WARN' ? (
                        <ExclamationCircleFilled
                          style={{ color: token.colorWarning, marginTop: 3 }}
                        />
                      ) : (
                        <CloseCircleFilled style={{ color: token.colorError, marginTop: 3 }} />
                      )}
                      <Typography.Text strong style={{ width: 150, flex: 'none' }}>
                        {PART_LABELS[c.part]}
                      </Typography.Text>
                      <Typography.Text type={c.status === 'FAIL' ? 'danger' : 'secondary'}>
                        {c.detail}
                      </Typography.Text>
                    </Flex>
                  ))}
                </Flex>
              </Card>
            )}
            {error && (
              <Alert
                type="error"
                showIcon
                title={error}
                closable
                onClose={() => setError(null)}
                style={{ marginTop: 12 }}
              />
            )}
          </Col>

          <Col xs={24} lg={8}>
            <Card
              size="small"
              title="Saving creates"
              style={{ background: token.colorFillQuaternary, marginTop: 4 }}
            >
              <Flex vertical gap={8}>
                {creates.map((c) => (
                  <Card key={c.kind} size="small">
                    <Typography.Text
                      type="secondary"
                      style={{ fontSize: 11, fontWeight: 600, textTransform: 'uppercase' }}
                    >
                      {c.kind}
                    </Typography.Text>
                    <Typography.Text strong ellipsis style={{ display: 'block' }}>
                      {c.name}
                    </Typography.Text>
                    <Typography.Text
                      type="secondary"
                      ellipsis
                      style={{ display: 'block', fontSize: 12 }}
                    >
                      {c.detail}
                    </Typography.Text>
                  </Card>
                ))}
                <Form.Item name="makeDefault" valuePropName="checked" style={{ marginBottom: 0 }}>
                  <Checkbox>Use for new campaigns by default</Checkbox>
                </Form.Item>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  All of these are saved together, or none is. Each can be changed later on its own
                  page (Email providers, Senders, Bounces).
                </Typography.Text>
              </Flex>
            </Card>
          </Col>
        </Row>
      </Form>
    </Modal>
  );
}
