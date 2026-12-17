import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import { Alert, Button, Flex, Form, Modal, Radio, Select, Typography } from 'antd';
import { useMemo, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { moduleLabel } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  accessApi,
  type Effect,
  type Permission,
  type Scope,
  type UserAccess,
  type UserDetail,
} from './api';
import { mayGive } from './accessRules';

const STALE =
  'Someone else changed this user meanwhile. Close this dialog to see the latest details.';

function problemOf(err: ApiError, names: Map<string, string>): string {
  if (err.kind === 'conflict') return STALE;
  const details = err.details.map((d) => `${names.get(d.field) ?? d.field}: ${d.message}`);
  return details.length ? `${err.message}. ${details.join(' ')}` : err.message;
}

/** Replace the user's roles; at least one stays. */
export function AssignRolesDialog({
  user,
  onDone,
  onClose,
}: {
  user: UserDetail;
  onDone: () => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const { user: me } = useAuth();
  const roles = useApiQuery('roles', (signal) => accessApi.listRoles(signal));
  const [roleIds, setRoleIds] = useState(user.roles.map((r) => r.id));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const isSuperAdmin = me?.roles.includes('SUPER_ADMIN') ?? false;
  const unchanged =
    roleIds.length === user.roles.length && user.roles.every((r) => roleIds.includes(r.id));

  const submit = async () => {
    if (busy || roleIds.length === 0) return;
    setBusy(true);
    setError(null);
    try {
      await accessApi.assignRoles(user.id, { version: user.version, roleIds });
      toast.success(`Roles of ${user.name} saved. They get the change within 15 minutes.`);
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(problemOf(err, new Map()));
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Roles of ${user.name}`}
      okText="Save roles"
      okButtonProps={{ loading: busy, disabled: unchanged || roleIds.length === 0 }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} role="alert" />
      )}
      {roles.error && !roles.data ? (
        <ErrorState error={roles.error} onRetry={roles.reload} />
      ) : (
        <Form layout="vertical" requiredMark>
          <Form.Item
            label="Roles"
            required
            validateStatus={roleIds.length === 0 ? 'error' : undefined}
            help={roleIds.length === 0 ? 'Every user needs at least one role.' : undefined}
          >
            <Select
              mode="multiple"
              aria-label="Roles"
              loading={roles.isLoading}
              value={roleIds}
              onChange={setRoleIds}
              optionFilterProp="title"
              options={(roles.data ?? []).map((r) => {
                const reachesFurther =
                  !isSuperAdmin &&
                  Object.entries(r.permissions).some(([code, scope]) => !mayGive(me, code, scope));
                const superOnly = r.code === 'SUPER_ADMIN' && !isSuperAdmin;
                return {
                  value: r.id,
                  title: r.name,
                  disabled:
                    !user.roles.some((held) => held.id === r.id) && (reachesFurther || superOnly),
                  label: (
                    <span>
                      {r.name}
                      {!r.systemRole && (
                        <Typography.Text type="secondary"> · custom</Typography.Text>
                      )}
                    </span>
                  ),
                };
              })}
            />
          </Form.Item>
        </Form>
      )}
      <Typography.Text type="secondary">
        You can only give roles whose permissions you have yourself.
      </Typography.Text>
    </Modal>
  );
}

interface Row {
  key: number;
  permission?: string;
  effect: Effect;
  scope: Scope;
}

/** Single-user exceptions: GRANT adds a permission beyond the roles, DENY takes one away. */
export function ExceptionsDialog({
  user,
  access,
  catalog,
  onDone,
  onClose,
}: {
  user: UserDetail;
  access: UserAccess;
  catalog: Permission[];
  onDone: () => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const { user: me } = useAuth();
  const [rows, setRows] = useState<Row[]>(() =>
    access.overrides.map((o, i) => ({
      key: i,
      permission: o.permission,
      effect: o.effect,
      scope: o.scope,
    })),
  );
  const [nextKey, setNextKey] = useState(access.overrides.length);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showMissing, setShowMissing] = useState(false);

  const byCode = useMemo(() => new Map(catalog.map((p) => [p.code, p])), [catalog]);
  const names = useMemo(() => new Map(catalog.map((p) => [p.code, p.name])), [catalog]);
  const before = useMemo(
    () => new Map(access.overrides.map((o) => [o.permission, o])),
    [access.overrides],
  );
  const chosen = new Set(rows.map((r) => r.permission).filter(Boolean));

  const change = (key: number, patch: Partial<Row>) =>
    setRows((rs) => rs.map((r) => (r.key === key ? { ...r, ...patch } : r)));

  /** A new or changed GRANT must be one the giver holds; a DENY is always allowed. */
  const blocked = (r: Row) => {
    if (!r.permission || r.effect === 'DENY') return false;
    const was = before.get(r.permission);
    if (was && was.effect === 'GRANT' && was.scope === r.scope) return false;
    return !mayGive(me, r.permission, r.scope);
  };

  const submit = async () => {
    if (busy) return;
    if (rows.some((r) => !r.permission)) {
      setShowMissing(true);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await accessApi.setOverrides(user.id, {
        version: access.version,
        overrides: rows.map((r) => ({
          permission: r.permission as string,
          effect: r.effect,
          scope: r.effect === 'GRANT' ? r.scope : undefined,
        })),
      });
      toast.success(`Exceptions of ${user.name} saved. They get the change within 15 minutes.`);
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(problemOf(err, names));
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      width={760}
      title={`Exceptions for ${user.name}`}
      okText="Save exceptions"
      okButtonProps={{ loading: busy, disabled: rows.some(blocked) }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      <Typography.Paragraph type="secondary">
        Exceptions apply to this person only. <strong>Allow</strong> gives a permission their roles
        do not; <strong>Refuse</strong> takes one away, whatever their roles say.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} role="alert" />
      )}
      <Flex vertical gap={12}>
        {rows.length === 0 && (
          <Typography.Text type="secondary">No exceptions: only the roles count.</Typography.Text>
        )}
        {rows.map((r, i) => {
          const p = r.permission ? byCode.get(r.permission) : undefined;
          const missing = showMissing && !r.permission;
          return (
            <Flex key={r.key} gap={8} wrap align="start">
              <Form.Item
                style={{ margin: 0, flex: '1 1 260px' }}
                validateStatus={missing || blocked(r) ? 'error' : undefined}
                help={
                  missing
                    ? 'Choose a permission.'
                    : blocked(r)
                      ? 'You can only allow permissions you have yourself.'
                      : undefined
                }
              >
                <Select
                  showSearch
                  aria-label={`Permission ${i + 1}`}
                  placeholder="Choose a permission"
                  value={r.permission}
                  optionFilterProp="title"
                  onChange={(code: string) => change(r.key, { permission: code, scope: 'ALL' })}
                  options={catalog
                    .filter((c) => c.code === r.permission || !chosen.has(c.code))
                    .map((c) => ({
                      value: c.code,
                      title: `${moduleLabel(c.module.toUpperCase())}: ${c.name} ${c.code}`,
                      label: `${moduleLabel(c.module.toUpperCase())}: ${c.name}`,
                    }))}
                />
              </Form.Item>
              <Radio.Group
                aria-label={`Effect ${i + 1}`}
                optionType="button"
                value={r.effect}
                onChange={(e) => change(r.key, { effect: e.target.value as Effect })}
                options={[
                  { value: 'GRANT', label: 'Allow' },
                  { value: 'DENY', label: 'Refuse' },
                ]}
              />
              {r.effect === 'GRANT' && p?.ownScope && (
                <Select<Scope>
                  aria-label={`Records ${i + 1}`}
                  value={r.scope}
                  style={{ width: 140 }}
                  onChange={(scope) => change(r.key, { scope })}
                  options={[
                    { value: 'ALL', label: 'All records' },
                    { value: 'OWN', label: 'Own records' },
                  ]}
                />
              )}
              <Button
                aria-label={`Remove exception ${i + 1}`}
                icon={<DeleteOutlined />}
                onClick={() => setRows((rs) => rs.filter((x) => x.key !== r.key))}
              />
            </Flex>
          );
        })}
        <div>
          <Button
            icon={<PlusOutlined />}
            onClick={() => {
              setRows((rs) => [...rs, { key: nextKey, effect: 'DENY', scope: 'ALL' }]);
              setNextKey((k) => k + 1);
            }}
          >
            Add exception
          </Button>
        </div>
      </Flex>
    </Modal>
  );
}
