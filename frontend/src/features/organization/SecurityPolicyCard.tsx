import { useState } from 'react';
import { Alert, App, Card, Flex, Popconfirm, Spin, Switch, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { securityPolicyApi } from './api';

/** Company security rules (modules 3.3, 36.1): require two-step sign-in for everyone. */
export function SecurityPolicyCard() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const policy = useApiQuery('security-policy', (s) => securityPolicyApi.get(s));
  const [saving, setSaving] = useState(false);
  const canManage = hasPermission('security.manage');

  const change = async (mfaRequired: boolean) => {
    setSaving(true);
    try {
      await securityPolicyApi.update({ mfaRequired });
      message.success(mfaRequired ? 'Two-step sign-in is now required' : 'Two-step sign-in is now optional');
      policy.reload();
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'The setting could not be saved.');
    } finally {
      setSaving(false);
    }
  };

  const required = policy.data?.mfaRequired ?? false;
  return (
    <Card title="Security">
      {policy.isLoading && <Spin aria-label="Loading security settings" />}
      {policy.error && <Alert type="error" showIcon title="Security settings could not be loaded" description={policy.error.message} />}
      {policy.data && (
        <Flex justify="space-between" align="center" gap="large">
          <div>
            <Typography.Text strong>Require two-step sign-in for everyone</Typography.Text>
            <br />
            <Typography.Text type="secondary">
              People without it set up an authenticator app the next time they sign in.
            </Typography.Text>
          </div>
          {required || !canManage ? (
            <Switch
              aria-label="Require two-step sign-in"
              checked={required}
              disabled={!canManage}
              loading={saving}
              onChange={change}
            />
          ) : (
            <Popconfirm
              title="Require two-step sign-in?"
              description="Everyone in the company must set it up at their next sign-in."
              okText="Require"
              onConfirm={() => change(true)}
            >
              <Switch aria-label="Require two-step sign-in" checked={false} loading={saving} />
            </Popconfirm>
          )}
        </Flex>
      )}
    </Card>
  );
}
