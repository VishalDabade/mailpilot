import { Space, Typography } from 'antd';
import { useAuth } from '@/auth/AuthContext';
import { auditApi } from './api';
import { AuditLogView } from './AuditLogView';

/** Module 36.2: the company's own audit log, for people with audit.view (Owner and Admin by default). */
export function AuditLogPage() {
  const { hasPermission } = useAuth();
  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3} style={{ margin: 0 }}>
        Audit log
      </Typography.Title>
      {hasPermission('audit.view') ? (
        <>
          <Typography.Text type="secondary">
            Who changed what in your company: people, roles, security, settings and subscription.
          </Typography.Text>
          <AuditLogView cacheKey="own" load={(f, s) => auditApi.own(f, s)} />
        </>
      ) : (
        <Typography.Text type="secondary">You don't have access to the audit log.</Typography.Text>
      )}
    </Space>
  );
}
