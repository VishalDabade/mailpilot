import { DeleteOutlined, EditOutlined, PlusOutlined } from '@ant-design/icons';
import { Button, Card, Popconfirm, Space, Table, Tabs, Tag, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  AUDIENCE_PERMS,
  FIELD_TYPES,
  fieldsApi,
  tagsApi,
  type CustomField,
  type TagSummary,
} from './api';
import { ContactFormSettings } from './ContactFormSettings';
import { FieldDialog } from './FieldDialog';
import { TagDialog } from './TagDialog';

function FieldsTab() {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery(
    'audience:fields',
    (signal) => fieldsApi.list(signal),
  );
  const [editing, setEditing] = useState<CustomField | 'new' | null>(null);
  const [busy, setBusy] = useState(false);
  const canCreate = hasPermission(AUDIENCE_PERMS.fieldCreate);
  const canUpdate = hasPermission(AUDIENCE_PERMS.fieldUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.fieldDelete);

  const act = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true);
    try {
      await work();
      toast.success(done);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work.');
    } finally {
      setBusy(false);
    }
  };

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <>
      <Space style={{ marginBottom: 16, width: '100%', justifyContent: 'space-between' }} wrap>
        <Typography.Text type="secondary">
          Extra attributes for every contact. They appear in the contact list and its filters, and
          on the contact form as set on the Contact form tab.
        </Typography.Text>
        {canCreate && (
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing('new')}>
            Add field
          </Button>
        )}
      </Space>
      <Table<CustomField>
        rowKey="id"
        loading={isLoading || isRefreshing || busy}
        dataSource={data ?? []}
        pagination={false}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: isLoading ? (
            <div style={{ height: 120 }} />
          ) : (
            <EmptyState title="No custom fields yet." />
          ),
        }}
        columns={[
          {
            title: 'Label',
            key: 'label',
            render: (_: unknown, f) => (
              <Space orientation="vertical" size={0}>
                <Typography.Text strong>{f.label}</Typography.Text>
                <Typography.Text type="secondary" style={{ fontSize: 12 }} code>
                  {f.key}
                </Typography.Text>
              </Space>
            ),
          },
          {
            title: 'Type',
            dataIndex: 'type',
            key: 'type',
            render: (t: string) => FIELD_TYPES.find((x) => x.value === t)?.label ?? t,
          },
          {
            title: 'Choices',
            key: 'choices',
            render: (_: unknown, f) => (f.type === 'CHOICE' ? f.choices.join(', ') : '—'),
          },
          {
            title: 'Required',
            dataIndex: 'required',
            key: 'required',
            render: (r: boolean) => (r ? 'Yes' : 'No'),
          },
          {
            title: 'On the form',
            dataIndex: 'shown',
            key: 'shown',
            render: (shown: boolean) => (shown === false ? 'Hidden' : 'Shown'),
          },
          {
            title: <span className="sr-only">Actions</span>,
            key: 'actions',
            align: 'right',
            render: (_: unknown, f) => (
              <Space size={4}>
                {canUpdate && (
                  <Button
                    size="small"
                    icon={<EditOutlined />}
                    aria-label={`Edit ${f.label}`}
                    onClick={() => setEditing(f)}
                  />
                )}
                {canDelete && (
                  <Popconfirm
                    title={`Delete ${f.label}?`}
                    description="Its value is removed from every contact. This cannot be undone."
                    okText="Delete"
                    okButtonProps={{ danger: true }}
                    onConfirm={() => void act(() => fieldsApi.remove(f.id), 'Field deleted.')}
                  >
                    <Button
                      size="small"
                      danger
                      icon={<DeleteOutlined />}
                      aria-label={`Delete ${f.label}`}
                    />
                  </Popconfirm>
                )}
              </Space>
            ),
          },
        ]}
      />
      {editing && (
        <FieldDialog
          field={editing === 'new' ? undefined : editing}
          onClose={() => setEditing(null)}
          onDone={() => {
            setEditing(null);
            reload();
          }}
        />
      )}
    </>
  );
}

function TagsTab() {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const { data, error, isLoading, isRefreshing, reload } = useApiQuery('audience:tags', (signal) =>
    tagsApi.list(signal),
  );
  const [editing, setEditing] = useState<TagSummary | 'new' | null>(null);

  const remove = async (t: TagSummary) => {
    try {
      await tagsApi.remove(t.id);
      toast.success('Tag deleted.');
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the tag.');
    }
  };

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  return (
    <>
      <Space style={{ marginBottom: 16, width: '100%', justifyContent: 'space-between' }} wrap>
        <Typography.Text type="secondary">
          Free labels on contacts, for filters, segments and automation.
        </Typography.Text>
        {hasPermission(AUDIENCE_PERMS.tagCreate) && (
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing('new')}>
            Add tag
          </Button>
        )}
      </Space>
      <Table<TagSummary>
        rowKey="id"
        loading={isLoading || isRefreshing}
        dataSource={data ?? []}
        pagination={false}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: isLoading ? (
            <div style={{ height: 120 }} />
          ) : (
            <EmptyState title="No tags yet." />
          ),
        }}
        columns={[
          {
            title: 'Tag',
            key: 'name',
            render: (_: unknown, t) => (
              <Tag color={t.color === 'default' ? undefined : t.color}>{t.name}</Tag>
            ),
          },
          {
            title: 'Contacts',
            dataIndex: 'contacts',
            key: 'contacts',
            render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
          },
          {
            title: <span className="sr-only">Actions</span>,
            key: 'actions',
            align: 'right',
            render: (_: unknown, t) => (
              <Space size={4}>
                {hasPermission(AUDIENCE_PERMS.tagUpdate) && (
                  <Button
                    size="small"
                    icon={<EditOutlined />}
                    aria-label={`Edit ${t.name}`}
                    onClick={() => setEditing(t)}
                  />
                )}
                {hasPermission(AUDIENCE_PERMS.tagDelete) && (
                  <Popconfirm
                    title={`Delete ${t.name}?`}
                    description={`It comes off ${t.contacts.toLocaleString()} ${t.contacts === 1 ? 'contact' : 'contacts'}.`}
                    okText="Delete"
                    okButtonProps={{ danger: true }}
                    onConfirm={() => void remove(t)}
                  >
                    <Button
                      size="small"
                      danger
                      icon={<DeleteOutlined />}
                      aria-label={`Delete ${t.name}`}
                    />
                  </Popconfirm>
                )}
              </Space>
            ),
          },
        ]}
      />
      {editing && (
        <TagDialog
          tag={editing === 'new' ? undefined : editing}
          onClose={() => setEditing(null)}
          onDone={() => {
            setEditing(null);
            reload();
          }}
        />
      )}
    </>
  );
}

/** Custom fields and tags of contacts. */
export function FieldsAndTagsPage() {
  const { hasPermission } = useAuth();
  const items = [
    ...(hasPermission(AUDIENCE_PERMS.fieldView)
      ? [
          { key: 'form', label: 'Contact form', children: <ContactFormSettings /> },
          { key: 'fields', label: 'Custom fields', children: <FieldsTab /> },
        ]
      : []),
    ...(hasPermission(AUDIENCE_PERMS.tagView)
      ? [{ key: 'tags', label: 'Tags', children: <TagsTab /> }]
      : []),
  ];
  return (
    <>
      <PageHeader
        title="Fields & tags"
        subtitle="What the contact form asks for, the custom fields every contact has, and the tags you put on contacts."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Fields & tags' }]}
      />
      <Card>
        <Tabs items={items} destroyOnHidden />
      </Card>
    </>
  );
}
