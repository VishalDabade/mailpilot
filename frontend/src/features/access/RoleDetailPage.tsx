import { CopyOutlined, DeleteOutlined, SaveOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Form, Input, Popconfirm, Skeleton, Tag, Typography } from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useUnsavedChangesWarning } from '@/shared/hooks/useUnsavedChangesWarning';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { ACCESS_PERMS, accessApi, type Permission, type Role } from './api';
import type { Grants } from './accessRules';
import { PermissionMatrix } from './PermissionMatrix';

const CRUMBS = [{ label: 'Team & roles' }, { label: 'Roles', to: '/team/roles' }];

interface Draft {
  name: string;
  description: string;
  permissions: Grants;
}

const sameGrants = (a: Grants, b: Grants) =>
  Object.keys(a).length === Object.keys(b).length &&
  Object.entries(a).every(([k, v]) => b[k] === v);

/**
 * One role. New roles (also copies) and custom roles are edited here; default roles are read-only
 * and can be copied. Route `/team/roles/new?copy=<id>` starts a copy.
 */
export function RoleDetailPage() {
  const { id = 'new' } = useParams();
  const isNew = id === 'new';
  const [params] = useSearchParams();
  const copyOf = isNew ? params.get('copy') : null;

  const catalog = useApiQuery('permissions', (signal) => accessApi.listPermissions(signal));
  const source = isNew ? copyOf : id;
  const query = useApiQuery(source ? `role:${source}` : null, (signal) =>
    accessApi.getRole(source ?? '', signal),
  );
  // The query keeps the previous role while the next loads: never show one role under another's address.
  const role = { ...query, data: query.data?.id === source ? query.data : undefined };

  const error = catalog.error ?? role.error;
  if (error && !(catalog.data && (role.data || !source))) {
    return (
      <>
        <PageHeader title="Role" breadcrumb={CRUMBS} />
        <Card>
          <ErrorState
            error={error}
            onRetry={() => (catalog.error ? catalog.reload() : role.reload())}
          />
        </Card>
      </>
    );
  }
  if (!catalog.data || (source && !role.data)) {
    return (
      <>
        <PageHeader title={<Skeleton.Input active size="small" />} breadcrumb={CRUMBS} />
        <Card>
          <Skeleton active paragraph={{ rows: 8 }} />
        </Card>
      </>
    );
  }
  return (
    <RoleEditor
      key={`${id}:${copyOf ?? ''}`}
      catalog={catalog.data}
      role={isNew ? null : (role.data ?? null)}
      copyFrom={isNew ? (role.data ?? null) : null}
    />
  );
}

function RoleEditor({
  catalog,
  role: loaded,
  copyFrom,
}: {
  catalog: Permission[];
  role: Role | null;
  copyFrom: Role | null;
}) {
  const { user, hasPermission } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [role, setRole] = useState(loaded);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<{ title: string; details: string[] } | null>(null);

  const initial: Draft = useMemo(
    () =>
      role
        ? { name: role.name, description: role.description ?? '', permissions: role.permissions }
        : {
            name: copyFrom ? `Copy of ${copyFrom.name}` : '',
            description: copyFrom?.description ?? '',
            permissions: copyFrom?.permissions ?? {},
          },
    [role, copyFrom],
  );
  const [draft, setDraft] = useState<Draft>(initial);
  useEffect(() => setDraft(initial), [initial]);

  const editable = role
    ? !role.systemRole && hasPermission(ACCESS_PERMS.roleUpdate)
    : hasPermission(ACCESS_PERMS.roleCreate);
  const dirty =
    editable &&
    (draft.name !== initial.name ||
      draft.description !== initial.description ||
      !sameGrants(draft.permissions, initial.permissions));
  useUnsavedChangesWarning(dirty && !busy);

  const names = useMemo(() => new Map(catalog.map((p) => [p.code, p.name])), [catalog]);
  const nameError = draft.name.trim() ? undefined : 'Enter a name for the role.';

  const save = async () => {
    if (busy || nameError) return;
    setBusy(true);
    setProblem(null);
    const body = {
      name: draft.name.trim(),
      description: draft.description.trim() || null,
      permissions: draft.permissions,
    };
    try {
      if (role) {
        const { data } = await accessApi.updateRole(role.id, { ...body, version: role.version });
        setRole(data);
        toast.success('Role saved. Its users get the change within 15 minutes.');
      } else {
        const { data } = await accessApi.createRole(body);
        toast.success(`Role ${data.name} created.`);
        navigate(`/team/roles/${data.id}`, { replace: true });
      }
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setProblem({
        title:
          err.kind === 'conflict' && err.code !== 'ROLE_NAME_TAKEN'
            ? 'Someone else changed this role meanwhile. Reload the page to see the latest version.'
            : err.message,
        details: err.details.map((d) => `${names.get(d.field) ?? d.field}: ${d.message}`),
      });
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (!role || busy) return;
    setBusy(true);
    try {
      await accessApi.deleteRole(role.id);
      toast.success(`Role ${role.name} deleted.`);
      navigate('/team/roles');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setProblem({ title: err.message, details: [] });
      setBusy(false);
    }
  };

  const title = role ? role.name : 'New role';
  return (
    <>
      <PageHeader
        title={title}
        subtitle={role ? `${role.userCount} ${role.userCount === 1 ? 'user' : 'users'}` : undefined}
        breadcrumb={[...CRUMBS, { label: title }]}
        tags={role && (role.systemRole ? <Tag>Default</Tag> : <Tag color="purple">Custom</Tag>)}
        extra={
          <>
            {role && hasPermission(ACCESS_PERMS.roleCreate) && (
              <Button
                icon={<CopyOutlined />}
                onClick={() => navigate(`/team/roles/new?copy=${role.id}`)}
              >
                Copy
              </Button>
            )}
            {role && !role.systemRole && hasPermission(ACCESS_PERMS.roleDelete) && (
              <Popconfirm
                title={`Delete ${role.name}?`}
                description="Only possible when nobody holds the role. The change history keeps its name."
                okText="Delete role"
                okButtonProps={{ danger: true }}
                onConfirm={() => void remove()}
              >
                <Button danger icon={<DeleteOutlined />} disabled={busy}>
                  Delete
                </Button>
              </Popconfirm>
            )}
            {editable && (
              <Button
                type="primary"
                icon={<SaveOutlined />}
                loading={busy}
                disabled={role ? !dirty : false}
                onClick={() => void save()}
              >
                {role ? 'Save' : 'Create role'}
              </Button>
            )}
          </>
        }
      />

      {role?.systemRole && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="Default roles follow MailPilot and get the permissions of new features automatically. To change one, copy it and give users the copy."
        />
      )}
      {problem && (
        <Alert
          type="error"
          showIcon
          role="alert"
          style={{ marginBottom: 16 }}
          title={problem.title}
          description={
            problem.details.length > 0 && (
              <ul style={{ margin: 0, paddingInlineStart: 20 }}>
                {problem.details.map((d) => (
                  <li key={d}>{d}</li>
                ))}
              </ul>
            )
          }
        />
      )}

      {editable && (
        <Card style={{ marginBottom: 16 }}>
          <Form layout="vertical" requiredMark onFinish={() => void save()}>
            <Form.Item
              label="Name"
              required
              validateStatus={nameError && dirty ? 'error' : undefined}
              help={nameError && dirty ? nameError : undefined}
            >
              <Input
                value={draft.name}
                maxLength={120}
                autoFocus={!role}
                onChange={(e) => setDraft({ ...draft, name: e.target.value })}
              />
            </Form.Item>
            <Form.Item label="Description" style={{ marginBottom: 0 }}>
              <Input.TextArea
                value={draft.description}
                maxLength={500}
                autoSize={{ minRows: 2, maxRows: 4 }}
                onChange={(e) => setDraft({ ...draft, description: e.target.value })}
              />
            </Form.Item>
          </Form>
        </Card>
      )}
      {!editable && role?.description && (
        <Typography.Paragraph type="secondary">{role.description}</Typography.Paragraph>
      )}

      <PermissionMatrix
        permissions={catalog}
        value={draft.permissions}
        initial={role?.permissions ?? {}}
        user={user}
        onChange={editable ? (permissions) => setDraft({ ...draft, permissions }) : undefined}
      />
    </>
  );
}
