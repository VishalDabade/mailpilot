import { Alert, AutoComplete, Form, Input, Modal, Segmented, Select, Tag } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useToast } from '@/shared/ui/toast';
import { groupsApi, TAG_COLORS, type ContactGroup, type GroupStatus } from './api';

interface Values {
  name: string;
  description?: string;
  category?: string;
  color: string;
  status: GroupStatus;
}

/** Creates a group, or changes its name, description, category, colour and status. */
export function GroupDialog({
  group,
  onClose,
  onDone,
}: {
  group?: ContactGroup;
  onClose: () => void;
  onDone: (group: ContactGroup) => void;
}) {
  const toast = useToast();
  const [form] = Form.useForm<Values>();
  const categories = useApiQuery('audience:group-categories', (signal) =>
    groupsApi.categories(signal),
  );
  const [typed, setTyped] = useState(group?.category ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (busy) return;
    let v: Values;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setError(null);
    const input = {
      name: v.name.trim(),
      description: v.description?.trim() || null,
      category: v.category?.trim() || null,
      color: v.color,
      status: v.status,
    };
    try {
      const saved = group
        ? await groupsApi.update(group.id, group.version, input)
        : await groupsApi.create(input);
      toast.success(group ? 'Group saved.' : 'Group created.');
      onDone(saved.data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  const suggestions = (categories.data ?? [])
    .filter((c) => c.toLowerCase().includes(typed.trim().toLowerCase()))
    .map((c) => ({ value: c }));

  return (
    <Modal
      open
      title={group ? 'Edit group' : 'New group'}
      okText={group ? 'Save group' : 'Create group'}
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        noValidate
        initialValues={
          group
            ? {
                name: group.name,
                description: group.description ?? '',
                category: group.category ?? '',
                color: group.color,
                status: group.status,
              }
            : { color: 'blue', status: 'ACTIVE' }
        }
      >
        <Form.Item
          label="Name"
          name="name"
          required
          rules={[{ required: true, whitespace: true, message: 'Name the group.' }]}
        >
          <Input maxLength={100} autoFocus />
        </Form.Item>
        <Form.Item label="Description" name="description">
          <Input.TextArea maxLength={500} showCount autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
        <Form.Item
          label="Category"
          name="category"
          extra="Type a new one or pick one already in use."
        >
          <AutoComplete
            aria-label="Category"
            options={suggestions}
            onSearch={setTyped}
            maxLength={60}
            allowClear
          />
        </Form.Item>
        <Form.Item label="Colour" name="color">
          <Select
            aria-label="Colour"
            options={TAG_COLORS.map((c) => ({
              value: c,
              title: c,
              label: (
                <Tag color={c === 'default' ? undefined : c}>{c === 'default' ? 'Grey' : c}</Tag>
              ),
            }))}
          />
        </Form.Item>
        <Form.Item
          label="Status"
          name="status"
          extra="Inactive groups keep their contacts but are not offered when choosing who receives a campaign."
        >
          <Segmented
            aria-label="Status"
            options={[
              { value: 'ACTIVE', label: 'Active' },
              { value: 'INACTIVE', label: 'Inactive' },
            ]}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
