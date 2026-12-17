import { Card, Skeleton, Switch, Table, Tooltip, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { CATEGORY_LABELS, notificationsApi, type NotificationPreference } from './api';

const LOCKED_HINT = 'Security notices are always on.';

/** Which notifications you get in the app and by email; each switch saves at once. */
export function NotificationPreferencesCard() {
  const toast = useToast();
  const loaded = useApiQuery('me:notification-preferences', (signal) =>
    notificationsApi.preferences(signal),
  );
  const [rows, setRows] = useState<NotificationPreference[] | null>(null);
  const [saving, setSaving] = useState<string | null>(null);
  const shown = rows ?? loaded.data;

  const change = async (pref: NotificationPreference, next: { inApp: boolean; email: boolean }) => {
    setSaving(pref.kind);
    try {
      const r = await notificationsApi.choose([{ kind: pref.kind, ...next }]);
      setRows(r.data);
      toast.success('Saved.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not save your choice.');
    } finally {
      setSaving(null);
    }
  };

  const toggle = (p: NotificationPreference, channel: 'inApp' | 'email', label: string) => {
    const control = (
      <Switch
        size="small"
        checked={p[channel]}
        disabled={p.locked || saving !== null}
        loading={saving === p.kind}
        aria-label={`${label}: ${p.label}`}
        onChange={(on) => void change(p, { inApp: p.inApp, email: p.email, [channel]: on })}
      />
    );
    return p.locked ? <Tooltip title={LOCKED_HINT}>{control}</Tooltip> : control;
  };

  return (
    <Card title="Notifications">
      {loaded.error && !shown ? (
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      ) : !shown ? (
        <Skeleton active paragraph={{ rows: 4 }} />
      ) : (
        <>
          <Typography.Paragraph type="secondary">
            Choose where you hear about things. {LOCKED_HINT}
          </Typography.Paragraph>
          <Table<NotificationPreference>
            rowKey="kind"
            size="small"
            pagination={false}
            dataSource={shown}
            columns={[
              {
                title: 'Notification',
                key: 'what',
                render: (_: unknown, p) => (
                  <div>
                    <Typography.Text>{p.label}</Typography.Text>
                    <br />
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {CATEGORY_LABELS[p.category]} · {p.description}
                    </Typography.Text>
                  </div>
                ),
              },
              {
                title: 'In the app',
                key: 'inApp',
                align: 'center',
                width: 100,
                render: (_: unknown, p) => toggle(p, 'inApp', 'In the app'),
              },
              {
                title: 'Email',
                key: 'email',
                align: 'center',
                width: 80,
                render: (_: unknown, p) =>
                  p.emailAvailable ? (
                    toggle(p, 'email', 'Email')
                  ) : (
                    <Tooltip title="The email about this is always sent.">
                      <Typography.Text type="secondary">Always</Typography.Text>
                    </Tooltip>
                  ),
              },
            ]}
          />
        </>
      )}
    </Card>
  );
}
