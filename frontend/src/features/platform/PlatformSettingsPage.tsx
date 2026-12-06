import { useEffect, useState } from 'react';
import { App, Button, Card, Form, Input, Select, Space, Spin, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { LoadError } from '@/features/team/LoadError';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime, settingsApi, type PlatformSettings } from './api';

type SettingsForm = Pick<
  PlatformSettings,
  'platformName' | 'supportEmail' | 'defaultCurrency' | 'defaultTimeZone' | 'defaultLocale'
>;

const TIME_ZONES = (() => {
  try {
    return Intl.supportedValuesOf('timeZone');
  } catch {
    return ['Asia/Kolkata', 'UTC'];
  }
})();

/** Module 1.5: platform-wide defaults. Maintenance mode and feature flags come with Operations. */
export function PlatformSettingsPage() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const canEdit = hasPermission('platform.config.manage');
  const { data, error, isLoading, reload } = useApiQuery('platform-settings', (s) => settingsApi.get(s));
  const [current, setCurrent] = useState<PlatformSettings>();
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<SettingsForm>();
  const settings = current ?? data;

  useEffect(() => {
    if (settings) form.setFieldsValue(settings);
  }, [settings, form]);

  if (error) return <LoadError what="Settings" error={error} retry={reload} />;
  if (isLoading || !settings) return <Spin aria-label="Loading" />;

  const save = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      const saved = await settingsApi.update({ ...values, supportEmail: values.supportEmail || null, version: settings.version });
      setCurrent(saved.data);
      message.success('Settings saved');
    } catch (e) {
      const rest = applyFieldErrors(form, e);
      if (rest) message.error(rest);
    } finally {
      setSaving(false);
    }
  };

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%', maxWidth: 720 }}>
      <Typography.Title level={3} style={{ margin: 0 }}>
        Global settings
      </Typography.Title>
      <Card>
        <Form form={form} layout="vertical" disabled={!canEdit}>
          <Form.Item name="platformName" label="Platform name" rules={[{ required: true, whitespace: true, max: 100 }]}>
            <Input />
          </Form.Item>
          <Form.Item
            name="supportEmail"
            label="Support email"
            extra="Shown to companies in emails and the app."
            rules={[{ type: 'email', message: 'Enter a valid email.' }]}
          >
            <Input />
          </Form.Item>
          <Form.Item
            name="defaultCurrency"
            label="Default currency"
            rules={[{ required: true, len: 3, message: 'Use a 3-letter code such as INR.' }]}
            normalize={(v: string) => v?.toUpperCase()}
          >
            <Input maxLength={3} style={{ width: 120 }} />
          </Form.Item>
          <Form.Item name="defaultTimeZone" label="Default time zone" rules={[{ required: true }]}>
            <Select showSearch options={TIME_ZONES.map((z) => ({ value: z, label: z }))} />
          </Form.Item>
          <Form.Item
            name="defaultLocale"
            label="Default language"
            rules={[{ required: true }, { pattern: /^[a-z]{2}(-[A-Z]{2})?$/, message: 'Use a code such as en or en-IN.' }]}
          >
            <Input style={{ width: 120 }} />
          </Form.Item>
          {canEdit && (
            <Button type="primary" loading={saving} onClick={() => void save()}>
              Save
            </Button>
          )}
        </Form>
        <Typography.Paragraph type="secondary" style={{ marginTop: 16, marginBottom: 0, fontSize: 12 }}>
          Last changed {formatDateTime(settings.updatedAt)}
        </Typography.Paragraph>
      </Card>
    </Space>
  );
}
