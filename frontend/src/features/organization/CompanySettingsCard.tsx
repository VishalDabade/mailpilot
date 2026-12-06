import { useEffect, useMemo, useState } from 'react';
import { Alert, App, Button, Card, Col, Form, Input, Row, Select, Spin, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { companySettingsApi, DATE_FORMATS, type CompanySettingsChange } from './api';

const LANGUAGES = [
  { value: 'en', label: 'English' },
  { value: 'en-IN', label: 'English (India)' },
  { value: 'en-GB', label: 'English (United Kingdom)' },
  { value: 'en-US', label: 'English (United States)' },
  { value: 'hi-IN', label: 'Hindi (India)' },
];

function timeZones(current?: string): string[] {
  const all = typeof Intl.supportedValuesOf === 'function' ? Intl.supportedValuesOf('timeZone') : [];
  return current && !all.includes(current) ? [current, ...all] : all;
}

/** Module 2.3: regional defaults, default sender, email footer and brand colour. Editing needs settings.manage. */
export function CompanySettingsCard() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const { data, error, isLoading, reload } = useApiQuery('company-settings', (s) => companySettingsApi.get(s));
  const [form] = Form.useForm<CompanySettingsChange>();
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const canEdit = hasPermission('settings.manage');
  const zones = useMemo(() => timeZones(data?.timeZone).map((z) => ({ value: z, label: z })), [data?.timeZone]);
  const languages = useMemo(
    () =>
      data && !LANGUAGES.some((l) => l.value === data.locale)
        ? [{ value: data.locale, label: data.locale }, ...LANGUAGES]
        : LANGUAGES,
    [data],
  );

  useEffect(() => {
    if (data) form.setFieldsValue(data);
  }, [data, form]);

  const save = async (values: CompanySettingsChange) => {
    if (!data) return;
    setSaving(true);
    setSaveError('');
    try {
      const saved = await companySettingsApi.update({ ...values, version: data.version });
      form.setFieldsValue(saved.data);
      message.success('Settings saved');
      reload();
    } catch (e) {
      if (e instanceof ApiError && e.kind === 'conflict') {
        setSaveError('Someone else changed these settings. Reload to see their changes, then try again.');
      } else {
        setSaveError(applyFieldErrors(form, e));
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <Card title="Defaults and email footer">
      {isLoading && <Spin aria-label="Loading company settings" />}
      {!isLoading && error && (
        <Alert
          type="error"
          showIcon
          title="The settings could not be loaded"
          description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
          action={<Button onClick={reload}>Try again</Button>}
        />
      )}
      {!isLoading && data && (
        <Form form={form} layout="vertical" onFinish={save} disabled={!canEdit} requiredMark="optional">
          <Typography.Title level={5}>Region</Typography.Title>
          <Row gutter={16}>
            <Col xs={24} sm={12}>
              <Form.Item name="timeZone" label="Time zone" rules={[{ required: true, message: 'Choose a time zone.' }]}>
                <Select showSearch options={zones} />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item name="locale" label="Language" rules={[{ required: true, message: 'Choose a language.' }]}>
                <Select options={languages} />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item
                name="currency"
                label="Currency"
                rules={[
                  { required: true, message: 'Enter a currency code.' },
                  { pattern: /^[A-Za-z]{3}$/, message: 'Use a 3-letter code, such as INR.' },
                ]}
              >
                <Input maxLength={3} style={{ textTransform: 'uppercase' }} />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item name="dateFormat" label="Date format" rules={[{ required: true }]}>
                <Select options={DATE_FORMATS.map((f) => ({ value: f, label: f }))} />
              </Form.Item>
            </Col>
          </Row>

          <Typography.Title level={5}>Default sender</Typography.Title>
          <Typography.Paragraph type="secondary">
            Used for new campaigns. Emails are sent from this address only after its domain is verified (sender
            domains come in a later release).
          </Typography.Paragraph>
          <Row gutter={16}>
            <Col xs={24} sm={12}>
              <Form.Item
                name="defaultSenderName"
                label="Sender name"
                rules={[
                  { max: 100 },
                  { pattern: /^[^"\r\n]*$/, message: 'Use a name without line breaks or quotes.' },
                ]}
              >
                <Input />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item
                name="defaultSenderEmail"
                label="Sender email"
                rules={[{ type: 'email', message: 'Enter a valid email address.' }, { max: 254 }]}
              >
                <Input />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12}>
              <Form.Item
                name="defaultReplyTo"
                label="Reply-to email"
                rules={[{ type: 'email', message: 'Enter a valid email address.' }, { max: 254 }]}
              >
                <Input />
              </Form.Item>
            </Col>
          </Row>

          <Typography.Title level={5}>Email footer</Typography.Title>
          <Typography.Paragraph type="secondary">
            Marketing emails must show a postal address and a way to contact you about privacy.
          </Typography.Paragraph>
          <Form.Item name="footerText" label="Footer text" rules={[{ max: 2000 }]}>
            <Input.TextArea rows={3} showCount maxLength={2000} />
          </Form.Item>
          <Form.Item name="postalAddress" label="Postal address" rules={[{ max: 500 }]}>
            <Input.TextArea rows={2} />
          </Form.Item>
          <Form.Item
            name="complianceEmail"
            label="Privacy contact email"
            rules={[{ type: 'email', message: 'Enter a valid email address.' }, { max: 254 }]}
          >
            <Input />
          </Form.Item>

          <Typography.Title level={5}>Brand</Typography.Title>
          <Form.Item
            name="brandColor"
            label="Brand colour"
            extra="Your logo can be added once the media library is available."
            rules={[{ pattern: /^#[0-9A-Fa-f]{6}$/, message: 'Use a colour like #1F6FEB.' }]}
          >
            <Input placeholder="#1F6FEB" maxLength={7} style={{ maxWidth: 160 }} />
          </Form.Item>

          {saveError && <Alert type="error" showIcon title={saveError} style={{ marginBottom: 16 }} />}
          {canEdit ? (
            <Button type="primary" htmlType="submit" loading={saving}>
              Save
            </Button>
          ) : (
            <Typography.Text type="secondary">You can view these settings but not change them.</Typography.Text>
          )}
        </Form>
      )}
    </Card>
  );
}
