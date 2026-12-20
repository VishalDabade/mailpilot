import {
  CheckCircleFilled,
  CloseCircleFilled,
  MailOutlined,
  SaveOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Col,
  Flex,
  Form,
  Input,
  InputNumber,
  Row,
  Select,
  Skeleton,
  Switch,
  Typography,
} from 'antd';
import { useState } from 'react';
import { SectionTitle } from '@/shared/ui/SectionTitle';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { serverFieldErrors } from '@/shared/ui/formErrors';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { settingsApi, type CompanyEmail, type CompanySmtpSecurity } from './api';

const SECURITY: { value: CompanySmtpSecurity; label: string; port: number }[] = [
  { value: 'STARTTLS', label: 'STARTTLS (port 587)', port: 587 },
  { value: 'SSL', label: 'SSL/TLS (port 465)', port: 465 },
  { value: 'NONE', label: 'None (port 25)', port: 25 },
];

const FIELDS = [
  'fromEmail',
  'fromName',
  'replyTo',
  'host',
  'port',
  'security',
  'username',
  'password',
] as const;

interface Values {
  enabled: boolean;
  fromEmail?: string;
  fromName?: string;
  replyTo?: string;
  host?: string;
  port?: number | null;
  security?: CompanySmtpSecurity;
  username?: string;
  password?: string;
  clearPassword: boolean;
}

function toValues(e: CompanyEmail): Values {
  return {
    enabled: e.enabled,
    fromEmail: e.fromEmail ?? undefined,
    fromName: e.fromName ?? undefined,
    replyTo: e.replyTo ?? undefined,
    host: e.host ?? undefined,
    port: e.port ?? 587,
    security: e.security ?? 'STARTTLS',
    username: e.username ?? undefined,
    password: '',
    clearPassword: false,
  };
}

const text = (v: string | undefined) => v?.trim() || null;

/**
 * Company Settings, Email: the company's own From address and SMTP server. Switched on, invitations,
 * password resets and notifications to its people go through it instead of MailPilot's mail server.
 */
export function CompanyEmailCard({ editable }: { editable: boolean }) {
  const email = useApiQuery('company:email', (signal) => settingsApi.companyEmail(signal));

  if (email.error && !email.data) {
    return (
      <Card
        id="settings-email"
        title={
          <SectionTitle
            icon={<MailOutlined />}
            title="Email configuration"
            hint="The server MailPilot sends its own emails through"
            tone="orange"
          />
        }
      >
        <ErrorState error={email.error} onRetry={email.reload} />
      </Card>
    );
  }
  if (!email.data) {
    return (
      <Card
        id="settings-email"
        title={
          <SectionTitle
            icon={<MailOutlined />}
            title="Email configuration"
            hint="The server MailPilot sends its own emails through"
            tone="orange"
          />
        }
      >
        <Skeleton active paragraph={{ rows: 6 }} />
      </Card>
    );
  }
  return <EmailEditor loaded={email.data} editable={editable} reload={email.reload} />;
}

function EmailEditor({
  loaded,
  editable,
  reload,
}: {
  loaded: CompanyEmail;
  editable: boolean;
  reload: () => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const [saved, setSaved] = useState(loaded);
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState<'save' | 'test' | null>(null);
  const [problem, setProblem] = useState<{ message: string; conflict: boolean } | null>(null);
  const enabled = Form.useWatch('enabled', form) ?? saved.enabled;
  const username = Form.useWatch('username', form);

  const save = async () => {
    if (busy || !editable) return;
    let v: Values;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy('save');
    setProblem(null);
    try {
      const { data } = await settingsApi.updateCompanyEmail({
        version: saved.version,
        enabled: v.enabled,
        fromEmail: text(v.fromEmail),
        fromName: text(v.fromName),
        replyTo: text(v.replyTo),
        host: text(v.host),
        port: v.port ?? null,
        security: v.security ?? null,
        username: text(v.username),
        password: v.password ?? '',
        clearPassword: v.clearPassword,
      });
      setSaved(data);
      form.setFieldsValue(toValues(data));
      setDirty(false);
      toast.success(
        data.enabled
          ? 'Email settings saved. Invitations now come from your company address.'
          : 'Email settings saved. MailPilot’s own mail server is used.',
      );
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      if (err.kind === 'conflict') {
        setProblem({ message: err.message, conflict: true });
      } else {
        const fields = serverFieldErrors(err);
        const known = FIELDS.filter((f) => fields[f]);
        form.setFields(known.map((name) => ({ name, errors: [fields[name] ?? ''] })));
        if (!known.length) setProblem({ message: err.message, conflict: false });
      }
    } finally {
      setBusy(null);
    }
  };

  const test = async () => {
    if (busy) return;
    setBusy('test');
    setProblem(null);
    try {
      const { data } = await settingsApi.testCompanyEmail();
      setSaved(data);
      if (data.lastTestOk) toast.success(data.lastTestMessage ?? 'Test email sent.');
      else toast.error('The test email could not be sent.');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setProblem({ message: err.message, conflict: false });
    } finally {
      setBusy(null);
    }
  };

  const canTest = editable && !dirty && !!saved.host && !!saved.fromEmail;

  return (
    <Card
      id="settings-email"
      title={
        <SectionTitle
          icon={<MailOutlined />}
          title="Email configuration"
          hint="The server MailPilot sends its own emails through"
          tone="orange"
        />
      }
      style={{ marginTop: 16 }}
      extra={
        editable && (
          <Flex gap={8}>
            <Button
              icon={<MailOutlined />}
              loading={busy === 'test'}
              disabled={!canTest || busy === 'save'}
              title={dirty ? 'Save your changes first' : undefined}
              onClick={() => void test()}
            >
              Send test email
            </Button>
            <Button
              type="primary"
              icon={<SaveOutlined />}
              loading={busy === 'save'}
              disabled={!dirty || busy === 'test'}
              onClick={() => void save()}
            >
              Save email settings
            </Button>
          </Flex>
        )
      }
    >
      <Typography.Paragraph type="secondary">
        Send invitations, password resets and notifications to your people from your own company
        address and mail server. Switched off, MailPilot’s own mail server is used.
      </Typography.Paragraph>
      {problem && (
        <Alert
          type="error"
          showIcon
          role="alert"
          style={{ marginBottom: 16 }}
          title={
            problem.conflict
              ? 'Someone else changed the email settings meanwhile. Reload to see the latest version.'
              : problem.message
          }
          action={
            problem.conflict && (
              <Button size="small" onClick={reload}>
                Reload
              </Button>
            )
          }
        />
      )}
      {saved.lastTestAt && (
        <Alert
          type={saved.lastTestOk ? 'success' : 'warning'}
          showIcon
          icon={saved.lastTestOk ? <CheckCircleFilled /> : <CloseCircleFilled />}
          style={{ marginBottom: 16 }}
          title={`Last test ${formatDateTime(saved.lastTestAt)}: ${
            saved.lastTestOk ? 'sent' : 'failed'
          }`}
          description={saved.lastTestMessage}
        />
      )}
      <Form
        form={form}
        layout="vertical"
        requiredMark
        noValidate
        disabled={!editable || busy !== null}
        initialValues={toValues(saved)}
        onValuesChange={() => setDirty(true)}
        onFinish={() => void save()}
      >
        <Form.Item
          name="enabled"
          valuePropName="checked"
          label="Use these settings for company emails"
          extra="Turn on after a successful test email."
        >
          <Switch aria-label="Use these settings for company emails" />
        </Form.Item>
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              name="fromEmail"
              label="From address"
              required={enabled}
              rules={[
                ({ getFieldValue }) => ({
                  required: getFieldValue('enabled') === true,
                  whitespace: true,
                  message: 'Enter the From address.',
                }),
                { type: 'email', message: 'Enter a valid email address.' },
              ]}
            >
              <Input type="email" maxLength={320} placeholder="hr@yourcompany.com" />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item name="fromName" label="From name">
              <Input maxLength={100} placeholder="Your company" />
            </Form.Item>
          </Col>
        </Row>
        <Form.Item
          name="replyTo"
          label="Reply-to address"
          rules={[{ type: 'email', message: 'Enter a valid email address.' }]}
          extra="Optional. Replies go here instead of the From address."
        >
          <Input type="email" maxLength={320} />
        </Form.Item>
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              name="host"
              label="SMTP server"
              required={enabled}
              rules={[
                ({ getFieldValue }) => ({
                  required: getFieldValue('enabled') === true,
                  whitespace: true,
                  message: 'Enter the SMTP server.',
                }),
              ]}
            >
              <Input maxLength={255} placeholder="smtp.yourcompany.com" />
            </Form.Item>
          </Col>
          <Col xs={12} md={6}>
            <Form.Item name="security" label="Security">
              <Select
                aria-label="Security"
                options={SECURITY}
                onChange={(s: CompanySmtpSecurity) => {
                  const port = form.getFieldValue('port') as number | null;
                  if (port === null || SECURITY.some((o) => o.port === port)) {
                    form.setFieldValue('port', SECURITY.find((o) => o.value === s)?.port ?? port);
                  }
                }}
              />
            </Form.Item>
          </Col>
          <Col xs={12} md={6}>
            <Form.Item
              name="port"
              label="Port"
              required={enabled}
              rules={[
                ({ getFieldValue }) => ({
                  required: getFieldValue('enabled') === true,
                  message: 'Enter the port.',
                }),
              ]}
            >
              <InputNumber
                aria-label="Port"
                min={1}
                max={65535}
                precision={0}
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
        </Row>
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item name="username" label="User name">
              <Input maxLength={320} autoComplete="off" />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              name="password"
              label="Password"
              extra={saved.hasPassword ? 'Saved. Leave empty to keep it.' : undefined}
            >
              <Input.Password
                maxLength={500}
                autoComplete="new-password"
                disabled={!username?.trim()}
              />
            </Form.Item>
            {saved.hasPassword && (
              <Form.Item name="clearPassword" valuePropName="checked" style={{ marginTop: -8 }}>
                <Checkbox>Remove the saved password</Checkbox>
              </Form.Item>
            )}
          </Col>
        </Row>
      </Form>
    </Card>
  );
}
