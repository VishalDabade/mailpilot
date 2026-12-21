import { ArrowDownOutlined, ArrowUpOutlined, LockOutlined, UndoOutlined } from '@ant-design/icons';
import { Button, Flex, Popconfirm, Space, Switch, Table, Tag, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS, FIELD_TYPES, fieldsApi, type ContactFormField } from './api';

const same = (a: ContactFormField[], b: ContactFormField[]) =>
  a.length === b.length &&
  a.every(
    (f, i) =>
      f.key === b[i]?.key &&
      f.kind === b[i]?.kind &&
      f.shown === b[i]?.shown &&
      f.required === b[i]?.required,
  );

function typeText(f: ContactFormField) {
  if (f.type === 'EMAIL') return 'Email address';
  return FIELD_TYPES.find((t) => t.value === f.type)?.label ?? f.type;
}

/**
 * Which fields the Add / Edit contact form shows, which are required, and their order. Built-in and
 * custom fields together; email always comes first and is always required.
 */
export function ContactFormSettings() {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const canEdit = hasPermission(AUDIENCE_PERMS.fieldUpdate);
  const { data, error, isLoading, reload } = useApiQuery('audience:contact-form', (signal) =>
    fieldsApi.form(signal),
  );
  const [draft, setDraft] = useState<ContactFormField[]>([]);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (data) setDraft(data);
  }, [data]);

  const dirty = !!data && !same(data, draft);

  const change = (index: number, patch: Partial<ContactFormField>) =>
    setDraft((d) =>
      d.map((f, i) => {
        if (i !== index) return f;
        const next = { ...f, ...patch };
        if (!next.shown) next.required = false;
        return next;
      }),
    );

  const move = (index: number, by: number) =>
    setDraft((d) => {
      const next = [...d];
      const [moved] = next.splice(index, 1);
      next.splice(index + by, 0, moved as ContactFormField);
      return next;
    });

  const run = async (work: () => Promise<{ data: ContactFormField[] }>, done: string) => {
    setBusy(true);
    try {
      const r = await work();
      setDraft(r.data);
      toast.success(done);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work.');
    } finally {
      setBusy(false);
    }
  };

  const save = () =>
    run(
      () =>
        fieldsApi.saveForm(
          draft
            .filter((f) => !f.locked)
            .map(({ kind, key, shown, required }) => ({ kind, key, shown, required })),
        ),
      'Contact form saved.',
    );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  const last = draft.length - 1;
  return (
    <>
      <Flex justify="space-between" align="center" gap={12} wrap style={{ marginBottom: 16 }}>
        <Typography.Text type="secondary" style={{ maxWidth: 640 }}>
          Choose what the Add and Edit contact form asks for. Required fields must be filled when
          adding or editing a contact, and need a column when importing. Hidden fields only leave
          the form: imports, exports, filters and the contact page still use them.
        </Typography.Text>
        {canEdit && (
          <Space>
            <Popconfirm
              title="Put the contact form back to its defaults?"
              description="Every built-in field shown, only first name required, custom fields after them."
              okText="Reset"
              onConfirm={() => void run(() => fieldsApi.resetForm(), 'Contact form reset.')}
            >
              <Button icon={<UndoOutlined />} disabled={busy}>
                Reset to defaults
              </Button>
            </Popconfirm>
            <Button disabled={!dirty || busy} onClick={() => data && setDraft(data)}>
              Undo changes
            </Button>
            <Button type="primary" disabled={!dirty} loading={busy} onClick={() => void save()}>
              Save form
            </Button>
          </Space>
        )}
      </Flex>
      <Table<ContactFormField>
        rowKey={(f) => `${f.kind}:${f.key}`}
        loading={isLoading || busy}
        dataSource={draft}
        pagination={false}
        scroll={{ x: 'max-content' }}
        columns={[
          {
            title: 'Field',
            key: 'label',
            render: (_: unknown, f) => (
              <Space size={8}>
                <Typography.Text strong>{f.label}</Typography.Text>
                {f.kind === 'CUSTOM' ? <Tag>Custom</Tag> : <Tag color="green">Built-in</Tag>}
                {f.locked && <LockOutlined aria-label="Always shown and required" />}
              </Space>
            ),
          },
          { title: 'Type', key: 'type', render: (_: unknown, f) => typeText(f) },
          {
            title: 'Shown on form',
            key: 'shown',
            render: (_: unknown, f, index) => (
              <Switch
                size="small"
                checked={f.shown}
                disabled={!canEdit || f.locked || busy}
                aria-label={`Show ${f.label}`}
                onChange={(shown) => change(index, { shown })}
              />
            ),
          },
          {
            title: 'Required',
            key: 'required',
            render: (_: unknown, f, index) => (
              <Switch
                size="small"
                checked={f.required}
                disabled={!canEdit || f.locked || !f.shown || busy}
                aria-label={`${f.label} required`}
                onChange={(required) => change(index, { required })}
              />
            ),
          },
          ...(canEdit
            ? [
                {
                  title: <span className="sr-only">Order</span>,
                  key: 'order',
                  align: 'right' as const,
                  render: (_: unknown, f: ContactFormField, index: number) =>
                    f.locked ? null : (
                      <Space size={4}>
                        <Button
                          size="small"
                          icon={<ArrowUpOutlined />}
                          aria-label={`Move ${f.label} up`}
                          disabled={index <= 1 || busy}
                          onClick={() => move(index, -1)}
                        />
                        <Button
                          size="small"
                          icon={<ArrowDownOutlined />}
                          aria-label={`Move ${f.label} down`}
                          disabled={index === last || busy}
                          onClick={() => move(index, 1)}
                        />
                      </Space>
                    ),
                },
              ]
            : []),
        ]}
      />
    </>
  );
}
