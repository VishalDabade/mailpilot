import {
  Alert,
  Checkbox,
  Col,
  Form,
  Input,
  InputNumber,
  Modal,
  Radio,
  Row,
  Select,
  Typography,
} from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import {
  KIND_LABELS,
  SECURITY_OPTIONS,
  SES_REGIONS,
  type EmailProvider,
  type ProviderInput,
  type ProviderKind,
  type SmtpSecurity,
} from './providerApi';

interface Values {
  kind: ProviderKind;
  name: string;
  host: string;
  port: number | null;
  security: SmtpSecurity;
  region: string | undefined;
  username: string;
  password: string;
  clearPassword: boolean;
  perSecond: number | null;
  perHour: number | null;
  perDay: number | null;
}

const FIELDS: (keyof Values)[] = [
  'name',
  'host',
  'port',
  'security',
  'region',
  'username',
  'password',
  'perSecond',
  'perHour',
  'perDay',
];

/** Adds or changes a provider: an SMTP server, or Amazon SES through its SMTP interface. */
export function ProviderDialog({
  provider,
  onSave,
  onClose,
}: {
  /** Null adds a new one. */
  provider: EmailProvider | null;
  /** Throws to keep the dialog open with the error. */
  onSave: (input: ProviderInput) => Promise<void>;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Values>();
  const kind = Form.useWatch('kind', form) ?? provider?.kind ?? 'SMTP';
  const username = Form.useWatch('username', form);
  const clearPassword = Form.useWatch('clearPassword', form);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const editing = provider !== null;

  const submit = async (v: Values) => {
    setBusy(true);
    setError(null);
    const ses = v.kind === 'AMAZON_SES';
    try {
      await onSave({
        name: v.name,
        kind: v.kind,
        host: ses ? undefined : v.host,
        port: ses ? undefined : v.port,
        security: ses ? undefined : v.security,
        region: ses ? v.region : null,
        username: v.username?.trim() || null,
        password: v.password || undefined,
        clearPassword: Boolean(v.clearPassword),
        perSecond: v.perSecond ?? null,
        perHour: v.perHour ?? null,
        perDay: v.perDay ?? null,
      });
    } catch (err) {
      if (err instanceof ApiError) {
        form.setFields(
          err.details
            .filter((d) => FIELDS.includes(d.field as keyof Values))
            .map((d) => ({ name: d.field as keyof Values, errors: [d.message] })),
        );
      }
      setError(err instanceof ApiError ? err.message : 'The provider could not be saved.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={editing ? `Edit ${provider.name}` : 'Add an email provider'}
      okText={editing ? 'Save and test' : 'Add and test'}
      okButtonProps={{ loading: busy }}
      onOk={() => form.submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={600}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark={false}
        onFinish={(v) => void submit(v)}
        initialValues={{
          kind: provider?.kind ?? 'SMTP',
          name: provider?.name ?? '',
          host: provider?.kind === 'SMTP' ? provider.host : '',
          port: provider?.kind === 'SMTP' ? provider.port : 587,
          security: provider?.security ?? 'STARTTLS',
          region: provider?.region ?? undefined,
          username: provider?.username ?? '',
          password: '',
          clearPassword: false,
          perSecond: provider?.perSecond ?? null,
          perHour: provider?.perHour ?? null,
          perDay: provider?.perDay ?? null,
        }}
      >
        <Form.Item name="kind" label="Kind">
          <Radio.Group
            disabled={editing}
            optionType="button"
            options={(['SMTP', 'AMAZON_SES'] as ProviderKind[]).map((k) => ({
              value: k,
              label: KIND_LABELS[k],
            }))}
          />
        </Form.Item>
        <Form.Item
          name="name"
          label="Name"
          rules={[{ required: true, whitespace: true, message: 'Give the provider a name.' }]}
        >
          <Input maxLength={100} placeholder={kind === 'SMTP' ? 'Office SMTP' : 'Amazon SES'} />
        </Form.Item>

        {kind === 'SMTP' ? (
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item
                name="host"
                label="Server"
                rules={[{ required: true, whitespace: true, message: 'Enter the server.' }]}
              >
                <Input maxLength={255} placeholder="smtp.example.com" />
              </Form.Item>
            </Col>
            <Col span={6}>
              <Form.Item name="security" label="Security">
                <Select
                  options={SECURITY_OPTIONS}
                  onChange={(s: SmtpSecurity) => {
                    // move the port along when it is one of the usual ones
                    const port = form.getFieldValue('port') as number | null;
                    if (port === null || SECURITY_OPTIONS.some((o) => o.port === port)) {
                      form.setFieldValue(
                        'port',
                        SECURITY_OPTIONS.find((o) => o.value === s)?.port ?? port,
                      );
                    }
                  }}
                />
              </Form.Item>
            </Col>
            <Col span={6}>
              <Form.Item
                name="port"
                label="Port"
                rules={[{ required: true, message: 'Enter the port.' }]}
              >
                <InputNumber min={1} max={65535} precision={0} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
          </Row>
        ) : (
          <>
            <Form.Item
              name="region"
              label="Region"
              rules={[{ required: true, message: 'Choose the region of your SES account.' }]}
              extra="MailPilot sends through email-smtp.<region>.amazonaws.com on port 587 with STARTTLS."
            >
              <Select showSearch={{ optionFilterProp: 'label' }} options={SES_REGIONS} />
            </Form.Item>
            <Alert
              type="info"
              showIcon
              style={{ marginBottom: 16 }}
              title="Use SES SMTP credentials, not your AWS access keys."
              description="Create them in the Amazon SES console under SMTP settings."
            />
          </>
        )}

        <Row gutter={12}>
          <Col span={12}>
            <Form.Item
              name="username"
              label="User name"
              rules={
                kind === 'AMAZON_SES'
                  ? [{ required: true, whitespace: true, message: 'Enter the SMTP user name.' }]
                  : []
              }
            >
              <Input
                maxLength={320}
                autoComplete="off"
                placeholder={kind === 'SMTP' ? 'Leave empty if the server needs none' : ''}
              />
            </Form.Item>
          </Col>
          <Col span={12}>
            <Form.Item
              name="password"
              label="Password"
              rules={
                kind === 'AMAZON_SES' && !provider?.hasPassword
                  ? [{ required: true, message: 'Enter the SMTP password.' }]
                  : []
              }
              extra={provider?.hasPassword ? 'Saved. Leave empty to keep it.' : 'Stored encrypted.'}
            >
              <Input.Password
                maxLength={500}
                autoComplete="new-password"
                disabled={!username?.trim() || clearPassword}
              />
            </Form.Item>
          </Col>
        </Row>
        {provider?.hasPassword && kind === 'SMTP' && (
          <Form.Item name="clearPassword" valuePropName="checked" style={{ marginTop: -8 }}>
            <Checkbox>Remove the saved password</Checkbox>
          </Form.Item>
        )}

        <Typography.Text strong>Sending limits</Typography.Text>
        <Typography.Paragraph type="secondary" style={{ fontSize: 13, margin: '2px 0 8px' }}>
          What your provider allows; campaigns will keep to them. Leave empty for no limit.
        </Typography.Paragraph>
        <Row gutter={12}>
          {(
            [
              ['perSecond', 'Per second'],
              ['perHour', 'Per hour'],
              ['perDay', 'Per day'],
            ] as const
          ).map(([name, label]) => (
            <Col span={8} key={name}>
              <Form.Item name={name} label={label}>
                <InputNumber min={1} precision={0} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
          ))}
        </Row>
      </Form>
    </Modal>
  );
}
