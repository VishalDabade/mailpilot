import {
  Alert,
  Checkbox,
  Form,
  Input,
  InputNumber,
  Modal,
  Radio,
  Select,
  Space,
  Typography,
} from 'antd';
import { useState, type ReactNode } from 'react';
import { accessApi } from '@/features/access/api';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useToast } from '@/shared/ui/toast';
import {
  AUDIENCE_PERMS,
  groupsApi,
  listsApi,
  tagsApi,
  type CustomField,
  type CustomValue,
  type TagRef,
} from './api';
import {
  BULK_ACTIONS,
  BULK_AT_ONCE,
  bulkApi,
  bulkResultText,
  type BulkAction,
  type BulkActionType,
  type BulkTarget,
} from './bulkApi';
import { REASON_LABELS, SUPPRESSION_REASONS, type SuppressionReason } from './suppressionApi';
import { CustomInput } from './ContactFormDialog';

/** The built-in fields a bulk action can set (email is unique, so it cannot). */
const STANDARD_FIELDS = [
  { value: 'firstName', label: 'First name' },
  { value: 'lastName', label: 'Last name' },
  { value: 'phone', label: 'Phone' },
  { value: 'company', label: 'Company' },
  { value: 'jobTitle', label: 'Job title' },
  { value: 'country', label: 'Country' },
  { value: 'state', label: 'State' },
  { value: 'city', label: 'City' },
  { value: 'dateOfBirth', label: 'Date of birth' },
];

interface Values {
  status?: 'SUBSCRIBED' | 'UNSUBSCRIBED';
  reason?: string;
  consent?: boolean;
  tags?: string[];
  field?: string;
  value?: string;
  clear?: boolean;
  owner?: string;
  listId?: string;
  fromListId?: string;
  toListId?: string;
  groupId?: string;
  fromGroupId?: string;
  toGroupId?: string;
  confirm?: number;
  suppressReason?: SuppressionReason;
  note?: string;
}

const contacts = (n: number) => `${n.toLocaleString()} ${n === 1 ? 'contact' : 'contacts'}`;

/**
 * One bulk action for chosen contacts or every contact the list's filters find: asks what exactly
 * (the status, tags, field, person, list or group), then starts it. Up to 1,000 contacts the result
 * shows at once; larger actions run in the background.
 */
export function BulkActionDialog({
  action,
  target,
  count,
  what,
  fields,
  tags,
  countries,
  owners,
  listId,
  groupId,
  onClose,
  onDone,
}: {
  action: BulkActionType;
  target: BulkTarget;
  /** How many contacts the action works on, as far as the page knows. */
  count: number;
  /** "3 chosen contacts", "All contacts matching the filters". */
  what: string;
  fields: CustomField[];
  tags: TagRef[];
  countries: { value: string; label: string }[];
  /** People who own contacts already; used when the team list cannot be read. */
  owners: { id: string; name: string }[];
  /** The list or group the contact list is filtered by, offered first when moving. */
  listId?: string;
  groupId?: string;
  onClose: () => void;
  onDone: (b: BulkAction) => void;
}) {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [form] = Form.useForm<Values>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const status = Form.useWatch('status', form);
  const field = Form.useWatch('field', form);
  const clear = Form.useWatch('clear', form);
  const label = BULK_ACTIONS.find((a) => a.value === action)?.label ?? action;
  const isList = action.endsWith('_LIST');
  const isGroup = action.endsWith('_GROUP');
  const canCreateTags = hasPermission(AUDIENCE_PERMS.tagCreate);
  const canSeeTeam = hasPermission('access.user.view');

  const lists = useApiQuery(isList ? 'audience:lists:editable' : null, (signal) =>
    listsApi.all(true, signal),
  );
  const groups = useApiQuery(isGroup ? 'audience:groups:editable' : null, (signal) =>
    groupsApi.all(true, signal),
  );
  const team = useApiQuery(action === 'OWNER' && canSeeTeam ? 'bulk:team' : null, (signal) =>
    accessApi.listUsers(
      { page: 0, size: 100, q: '', sort: 'name', direction: 'asc', status: 'ACTIVE' },
      signal,
    ),
  );
  const people = canSeeTeam
    ? (team.data ?? []).map((u) => ({ id: u.id, name: u.name || u.email }))
    : owners;
  const customField = field?.startsWith('custom:')
    ? fields.find((f) => `custom:${f.key}` === field)
    : undefined;

  /** Tags typed in that do not exist yet are created first. */
  const tagIds = async (chosen: string[]) => {
    const ids: string[] = [];
    for (const value of chosen) {
      const known = tags.find(
        (t) => t.id === value || t.name.toLowerCase() === value.toLowerCase(),
      );
      ids.push(known ? known.id : (await tagsApi.create(value.trim(), 'default')).data.id);
    }
    return ids;
  };

  const params = async (v: Values): Promise<Record<string, unknown>> => {
    switch (action) {
      case 'STATUS':
        return { status: v.status, reason: v.reason?.trim(), consent: !!v.consent };
      case 'ADD_TAGS':
      case 'REMOVE_TAGS':
        return { tagIds: await tagIds(v.tags ?? []) };
      case 'SET_FIELD': {
        let value: CustomValue | null = v.clear ? null : (v.value ?? null);
        if (!v.clear && customField?.type === 'NUMBER' && value !== null) value = Number(value);
        if (!v.clear && customField?.type === 'BOOLEAN' && value !== null) value = value === 'true';
        return { field: v.field, value };
      }
      case 'OWNER':
        return { ownerId: v.owner, ownerName: people.find((p) => p.id === v.owner)?.name };
      case 'ADD_TO_LIST':
      case 'REMOVE_FROM_LIST':
        return { listId: v.listId };
      case 'MOVE_TO_LIST':
        return { fromListId: v.fromListId, toListId: v.toListId };
      case 'ADD_TO_GROUP':
      case 'REMOVE_FROM_GROUP':
        return { groupId: v.groupId };
      case 'MOVE_TO_GROUP':
        return { fromGroupId: v.fromGroupId, toGroupId: v.toGroupId };
      case 'SUPPRESS':
        return { reason: v.suppressReason ?? 'MANUAL', note: v.note?.trim() || undefined };
      default:
        return {};
    }
  };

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
    try {
      const b = (await bulkApi.start(target, action, await params(v))).data;
      if (b.status === 'DONE') {
        toast.success(`${b.description}: ${bulkResultText(b)}.`);
      } else if (b.status === 'FAILED') {
        toast.error(b.message ?? 'The bulk action failed.');
      } else {
        toast.success(
          `${b.description}: started for ${contacts(b.total)}. It runs in the background; you will get a notification.`,
        );
      }
      onDone(b);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  const pick = (
    name: keyof Values,
    itemLabel: string,
    options: { id: string; name: string }[] | undefined,
    loading: boolean,
  ) => (
    <Form.Item
      label={itemLabel}
      name={name}
      rules={[{ required: true, message: `Choose a ${itemLabel.toLowerCase()}.` }]}
    >
      <Select
        showSearch
        optionFilterProp="label"
        loading={loading}
        aria-label={itemLabel}
        placeholder="Choose"
        options={(options ?? []).map((o) => ({ value: o.id, label: o.name, title: o.name }))}
      />
    </Form.Item>
  );

  let body: ReactNode = null;
  switch (action) {
    case 'STATUS':
      body = (
        <>
          <Form.Item label="New status" name="status">
            <Radio.Group
              options={[
                { value: 'UNSUBSCRIBED', label: 'Unsubscribed' },
                { value: 'SUBSCRIBED', label: 'Subscribed' },
              ]}
            />
          </Form.Item>
          <Form.Item
            label="Reason"
            name="reason"
            rules={[{ required: true, whitespace: true, message: 'Give a reason for the change.' }]}
          >
            <Input.TextArea rows={2} maxLength={500} />
          </Form.Item>
          {status === 'SUBSCRIBED' && (
            <Form.Item
              name="consent"
              valuePropName="checked"
              rules={[
                {
                  validator: (_, checked: boolean) =>
                    checked
                      ? Promise.resolve()
                      : Promise.reject(new Error('Confirm consent to subscribe these contacts.')),
                },
              ]}
            >
              <Checkbox>These people agreed to receive email from us.</Checkbox>
            </Form.Item>
          )}
          <Typography.Paragraph type="secondary">
            Contacts that bounced, complained or are suppressed keep their status: MailPilot sets
            it.
          </Typography.Paragraph>
        </>
      );
      break;
    case 'ADD_TAGS':
    case 'REMOVE_TAGS':
      body = (
        <Form.Item
          label="Tags"
          name="tags"
          rules={[{ required: true, message: 'Choose at least one tag.' }]}
        >
          <Select
            mode={action === 'ADD_TAGS' && canCreateTags ? 'tags' : 'multiple'}
            aria-label="Tags"
            placeholder={
              action === 'ADD_TAGS' && canCreateTags ? 'Choose or type a new tag' : 'Choose tags'
            }
            optionFilterProp="label"
            options={tags.map((t) => ({ value: t.id, label: t.name, title: t.name }))}
          />
        </Form.Item>
      );
      break;
    case 'SET_FIELD':
      body = (
        <>
          <Form.Item
            label="Field"
            name="field"
            rules={[{ required: true, message: 'Choose a field.' }]}
          >
            <Select
              aria-label="Field"
              placeholder="Choose"
              showSearch
              optionFilterProp="label"
              onChange={() => form.setFieldValue('value', undefined)}
              options={[
                ...STANDARD_FIELDS.map((f) => ({ ...f, title: f.label })),
                ...fields.map((f) => ({
                  value: `custom:${f.key}`,
                  label: f.label,
                  title: f.label,
                })),
              ]}
            />
          </Form.Item>
          {field && (
            <>
              <Form.Item name="clear" valuePropName="checked">
                <Checkbox>Clear the field instead</Checkbox>
              </Form.Item>
              {!clear && (
                <Form.Item
                  label="New value"
                  name="value"
                  rules={[{ required: true, whitespace: true, message: 'Enter the new value.' }]}
                >
                  {customField ? (
                    <CustomInput field={customField} />
                  ) : field === 'country' ? (
                    <Select
                      showSearch
                      optionFilterProp="label"
                      aria-label="New value"
                      placeholder="Choose"
                      options={countries.map((c) => ({ ...c, title: c.label }))}
                    />
                  ) : field === 'dateOfBirth' ? (
                    <Input type="date" />
                  ) : (
                    <Input maxLength={200} />
                  )}
                </Form.Item>
              )}
            </>
          )}
        </>
      );
      break;
    case 'OWNER':
      body = (
        <>
          {pick('owner', 'New owner', people, team.isLoading)}
          <Typography.Paragraph type="secondary">
            The new owner sees and manages these contacts as their own.
          </Typography.Paragraph>
        </>
      );
      break;
    case 'DELETE':
      body = (
        <>
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            title={`${contacts(count)} will be deleted. You can restore them from Deleted contacts within 30 days.`}
          />
          {count > BULK_AT_ONCE && (
            <Form.Item
              label={`Type ${count} to confirm`}
              name="confirm"
              rules={[
                {
                  validator: (_, n: number) =>
                    n === count
                      ? Promise.resolve()
                      : Promise.reject(new Error(`Type ${count} to confirm.`)),
                },
              ]}
            >
              <InputNumber style={{ width: 200 }} aria-label="Number of contacts" />
            </Form.Item>
          )}
        </>
      );
      break;
    case 'SUPPRESS':
      body = (
        <>
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            title={`The addresses of ${contacts(count)} go on the suppression list and never get marketing email. Only someone who may lift suppressions can undo this.`}
          />
          <Form.Item label="Reason" name="suppressReason" initialValue="MANUAL">
            <Select
              aria-label="Suppression reason"
              options={SUPPRESSION_REASONS.map((r) => ({ value: r, label: REASON_LABELS[r] }))}
            />
          </Form.Item>
          <Form.Item label="Note" name="note" rules={[{ max: 500 }]}>
            <Input aria-label="Note" placeholder="Optional" />
          </Form.Item>
        </>
      );
      break;
    case 'ADD_TO_LIST':
    case 'REMOVE_FROM_LIST':
      body = pick('listId', 'List', lists.data, lists.isLoading);
      break;
    case 'MOVE_TO_LIST':
      body = (
        <>
          {pick('fromListId', 'From list', lists.data, lists.isLoading)}
          {pick('toListId', 'To list', lists.data, lists.isLoading)}
          <Typography.Paragraph type="secondary">
            Contacts that are not on the first list are skipped.
          </Typography.Paragraph>
        </>
      );
      break;
    case 'ADD_TO_GROUP':
    case 'REMOVE_FROM_GROUP':
      body = pick('groupId', 'Group', groups.data, groups.isLoading);
      break;
    case 'MOVE_TO_GROUP':
      body = (
        <>
          {pick('fromGroupId', 'From group', groups.data, groups.isLoading)}
          {pick('toGroupId', 'To group', groups.data, groups.isLoading)}
          <Typography.Paragraph type="secondary">
            Contacts that are not in the first group are skipped.
          </Typography.Paragraph>
        </>
      );
      break;
  }

  return (
    <Modal
      open
      title={`${label}: ${contacts(count)}`}
      okText={action === 'DELETE' ? `Delete ${contacts(count)}` : label}
      okButtonProps={{ loading: busy, danger: action === 'DELETE' || action === 'SUPPRESS' }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      <Space orientation="vertical" size={4} style={{ marginBottom: 12 }}>
        <Typography.Text type="secondary">{what}</Typography.Text>
        {count > BULK_AT_ONCE && (
          <Typography.Text type="secondary">
            More than {BULK_AT_ONCE.toLocaleString()} contacts: this runs in the background and you
            get a notification when it is done.
          </Typography.Text>
        )}
      </Space>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        noValidate
        initialValues={{
          status: 'UNSUBSCRIBED',
          fromListId: listId,
          fromGroupId: groupId,
          tags: [],
        }}
        onFinish={() => void submit()}
      >
        {body}
      </Form>
    </Modal>
  );
}
