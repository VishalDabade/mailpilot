import { useState } from 'react';
import { Segmented, Space, Typography } from 'antd';
import { auditApi } from '@/features/audit/api';
import { AuditLogView } from '@/features/audit/AuditLogView';

/** Module 36.2 in the console: every company's audit records, or platform-wide actions only. */
export function PlatformAuditPage() {
  const [scope, setScope] = useState<'all' | 'platform'>('all');
  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Typography.Title level={3} style={{ margin: 0 }}>
        Audit log
      </Typography.Title>
      <Segmented
        value={scope}
        onChange={(v) => setScope(v as 'all' | 'platform')}
        options={[
          { value: 'all', label: 'All activity' },
          { value: 'platform', label: 'Platform only (plans, staff, settings)' },
        ]}
      />
      <AuditLogView
        key={scope}
        cacheKey={`console:${scope}`}
        showTenant
        load={(f, s) => auditApi.all({ platformOnly: scope === 'platform' }, f, s)}
      />
    </Space>
  );
}
