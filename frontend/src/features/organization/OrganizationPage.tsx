import { useEffect, useState } from 'react';
import { Alert, App, Button, Card, Descriptions, Form, Input, Space, Spin, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { useAuth } from '@/auth/AuthContext';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { organizationApi, type OrganizationChange } from './api';
import { SecurityPolicyCard } from './SecurityPolicyCard';
import { CompanySettingsCard } from './CompanySettingsCard';
import { config } from '@/shared/config';

/** Module 2.1: the company's profile. Editing needs org.manage. */
export function OrganizationPage() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const { data, error, isLoading, reload } = useApiQuery('organization', (s) => organizationApi.get(s));
  const [form] = Form.useForm<OrganizationChange>();
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const canEdit = hasPermission('org.manage');

  useEffect(() => {
    if (data) form.setFieldsValue(data);
  }, [data, form]);

  const save = async (values: OrganizationChange) => {
    setSaving(true);
    setSaveError('');
    try {
      await organizationApi.update(values);
      message.success('Organisation saved');
      reload();
    } catch (e) {
      setSaveError(applyFieldErrors(form, e));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Space orientation="vertical" size="large" style={{ width: '100%', maxWidth: 720 }}>
      <Typography.Title level={3}>Organisation settings</Typography.Title>
      {isLoading && <Spin aria-label="Loading organisation" />}
      {!isLoading && error && (
        <Alert
          type="error"
          showIcon
          title="The organisation could not be loaded"
          description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
          action={<Button onClick={reload}>Try again</Button>}
        />
      )}
      {!isLoading && data && (
        <>
          <Card>
            <Descriptions column={1} size="small">
              <Descriptions.Item label="Account code">{data.code}</Descriptions.Item>
              <Descriptions.Item label="Status">
                <Tag color={data.status === 'ACTIVE' ? 'green' : 'blue'}>{data.status}</Tag>
                {data.trialEndsAt && data.status === 'TRIAL' && (
                  <span>Trial ends {dayjs(data.trialEndsAt).format('D MMM YYYY')}</span>
                )}
              </Descriptions.Item>
            </Descriptions>
          </Card>
          <Card title="Profile">
            <Form form={form} layout="vertical" onFinish={save} disabled={!canEdit} requiredMark="optional">
              <Form.Item
                name="displayName"
                label="Organisation name"
                rules={[{ required: true, whitespace: true, message: 'Enter the organisation name.' }, { max: 160 }]}
              >
                <Input />
              </Form.Item>
              <Form.Item name="legalName" label="Legal name" rules={[{ max: 200 }]}>
                <Input />
              </Form.Item>
              <Form.Item name="industry" label="Industry" rules={[{ max: 80 }]}>
                <Input />
              </Form.Item>
              <Form.Item
                name="website"
                label="Website"
                rules={[{ type: 'url', message: 'Enter a web address starting with http:// or https://.' }]}
              >
                <Input placeholder="https://" />
              </Form.Item>
              <Form.Item name="taxId" label="Tax ID (GSTIN)" rules={[{ max: 64 }]}>
                <Input />
              </Form.Item>
              {saveError && <Alert type="error" showIcon title={saveError} style={{ marginBottom: 16 }} />}
              {canEdit ? (
                <Button type="primary" htmlType="submit" loading={saving}>
                  Save
                </Button>
              ) : (
                <Typography.Text type="secondary">You can view these details but not change them.</Typography.Text>
              )}
            </Form>
          </Card>
        </>
      )}
      {hasPermission('settings.view') && <CompanySettingsCard />}
      {config.features.mfa && hasPermission('security.view') && <SecurityPolicyCard />}
    </Space>
  );
}
