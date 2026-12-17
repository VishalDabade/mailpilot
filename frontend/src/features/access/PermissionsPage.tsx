import { Alert, Card, Flex, Input, Modal, Switch, Table, Tag, Tooltip, Typography } from 'antd';
import { useMemo, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { moduleLabel } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { ACCESS_PERMS, accessApi, type Permission } from './api';
import { groupCatalog } from './accessRules';

/** Every permission MailPilot checks; administrators can switch one off for everyone. */
export function PermissionsPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const { data, error, isLoading, reload } = useApiQuery('permissions', (signal) =>
    accessApi.listPermissions(signal),
  );
  const [changed, setChanged] = useState<Record<string, Permission>>({});
  const [busy, setBusy] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [confirmOff, setConfirmOff] = useState<Permission | null>(null);
  const canSwitch = hasPermission(ACCESS_PERMS.permissionUpdate);

  const permissions = useMemo(() => {
    const text = search.trim().toLowerCase();
    return (data ?? [])
      .map((p) => changed[p.code] ?? p)
      .filter(
        (p) =>
          !text ||
          p.code.includes(text) ||
          p.name.toLowerCase().includes(text) ||
          p.description.toLowerCase().includes(text),
      );
  }, [data, changed, search]);

  const toggle = async (p: Permission, on: boolean) => {
    if (busy) return;
    setBusy(p.code);
    try {
      const { data: saved } = await accessApi.setPermissionStatus(
        p.code,
        on ? 'ACTIVE' : 'INACTIVE',
      );
      setChanged((c) => ({ ...c, [saved.code]: saved }));
      toast.success(
        on
          ? `${saved.name} is switched on again.`
          : `${saved.name} is switched off for everyone, within 15 minutes.`,
      );
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The change failed.');
    } finally {
      setBusy(null);
    }
  };

  const off = permissions.filter((p) => p.status === 'INACTIVE').length;
  return (
    <>
      <PageHeader
        title="Permission catalog"
        subtitle="Every permission MailPilot checks. A permission switched off is held by nobody, Super Admin included."
        breadcrumb={[{ label: 'Team & roles' }, { label: 'Permission catalog' }]}
        tags={off > 0 && <Tag color="warning">{off} switched off</Tag>}
      />
      {error && !data ? (
        <Card>
          <ErrorState error={error} onRetry={reload} />
        </Card>
      ) : (
        <Flex vertical gap={16}>
          <Input.Search
            allowClear
            placeholder="Search permissions"
            aria-label="Search permissions"
            style={{ maxWidth: 360 }}
            onChange={(e) => setSearch(e.target.value)}
          />
          {!isLoading && permissions.length === 0 && (
            <Card>
              <EmptyState title="No permissions match this search." />
            </Card>
          )}
          {(isLoading ? [] : groupCatalog(permissions)).map((g) => (
            <Card key={g.module} size="small" title={moduleLabel(g.module.toUpperCase())}>
              <Table<Permission>
                rowKey="code"
                size="small"
                pagination={false}
                scroll={{ x: 'max-content' }}
                dataSource={g.permissions}
                columns={[
                  {
                    title: 'Permission',
                    key: 'name',
                    render: (_, p) => (
                      <div>
                        <Typography.Text strong>{p.name}</Typography.Text>
                        <br />
                        <Typography.Text type="secondary">{p.description}</Typography.Text>
                      </div>
                    ),
                  },
                  {
                    title: 'Code',
                    dataIndex: 'code',
                    key: 'code',
                    render: (code: string) => <Typography.Text code>{code}</Typography.Text>,
                  },
                  {
                    title: 'Own records',
                    dataIndex: 'ownScope',
                    key: 'own',
                    render: (own: boolean) => (own ? 'Can be limited' : '—'),
                  },
                  {
                    title: 'Status',
                    key: 'status',
                    render: (_, p) => (
                      <Tooltip
                        title={
                          p.locked
                            ? 'Team & roles permissions stay on, or nobody could switch them on again.'
                            : undefined
                        }
                      >
                        <Switch
                          aria-label={`${p.name} switched on`}
                          checked={p.status === 'ACTIVE'}
                          checkedChildren="On"
                          unCheckedChildren="Off"
                          loading={busy === p.code}
                          disabled={!canSwitch || p.locked || (busy !== null && busy !== p.code)}
                          onChange={(on) => (on ? void toggle(p, true) : setConfirmOff(p))}
                        />
                      </Tooltip>
                    ),
                  },
                ]}
              />
            </Card>
          ))}
          {isLoading && <Card loading />}
        </Flex>
      )}
      {confirmOff && (
        <Modal
          open
          title={`Switch off ${confirmOff.name}?`}
          okText="Switch off"
          okButtonProps={{ danger: true }}
          onOk={() => {
            const p = confirmOff;
            setConfirmOff(null);
            void toggle(p, false);
          }}
          onCancel={() => setConfirmOff(null)}
          destroyOnHidden
        >
          <Alert
            type="warning"
            showIcon
            title="Nobody holds it while it is off, Super Admin included, whatever their roles say. Open apps lose it within 15 minutes. You can switch it on again at any time."
          />
        </Modal>
      )}
    </>
  );
}
