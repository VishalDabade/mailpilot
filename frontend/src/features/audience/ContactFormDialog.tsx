import { Alert, Checkbox, Col, Form, Input, Modal, Radio, Row, Select, Spin } from 'antd';
import { useEffect, useState, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/client';
import { useAuth } from '@/shared/auth/useAuth';
import { serverFieldErrors } from '@/shared/ui/formErrors';
import { useToast } from '@/shared/ui/toast';
import {
  AUDIENCE_PERMS,
  contactsApi,
  fieldsApi,
  tagsApi,
  type Contact,
  type ContactFormField,
  type ContactInput,
  type CustomField,
  type CustomValue,
  type TagRef,
} from './api';

interface Values {
  email: string;
  firstName?: string;
  lastName?: string;
  phone?: string;
  company?: string;
  jobTitle?: string;
  country?: string;
  state?: string;
  city?: string;
  dateOfBirth?: string;
  custom: Record<string, string | undefined>;
  status: 'SUBSCRIBED' | 'UNSUBSCRIBED';
  consent: boolean;
  tags: string[];
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@.]{2,}$/;

type StandardKey =
  | 'firstName'
  | 'lastName'
  | 'phone'
  | 'company'
  | 'jobTitle'
  | 'country'
  | 'state'
  | 'city'
  | 'dateOfBirth';

const STANDARD: { key: StandardKey; label: string }[] = [
  { key: 'firstName', label: 'First name' },
  { key: 'lastName', label: 'Last name' },
  { key: 'phone', label: 'Phone' },
  { key: 'company', label: 'Company' },
  { key: 'jobTitle', label: 'Job title' },
  { key: 'country', label: 'Country' },
  { key: 'state', label: 'State' },
  { key: 'city', label: 'City' },
  { key: 'dateOfBirth', label: 'Date of birth' },
];

/** Used only if the form settings cannot be loaded: everything shown, the server still checks. */
function fallbackForm(fields: CustomField[]): ContactFormField[] {
  return [
    ...STANDARD.map((s, i) => ({
      kind: 'STANDARD' as const,
      key: s.key,
      id: null,
      label: s.label,
      type: s.key === 'dateOfBirth' ? ('DATE' as const) : ('TEXT' as const),
      choices: [],
      shown: true,
      required: false,
      locked: false,
      position: i + 1,
    })),
    ...fields.map((f) => ({
      kind: 'CUSTOM' as const,
      key: f.key,
      id: f.id,
      label: f.label,
      type: f.type,
      choices: f.choices,
      shown: f.shown !== false,
      required: f.required,
      locked: false,
      position: f.position,
    })),
  ];
}

/** Form values hold text; the API gets numbers and yes/no as such. */
function toCustom(fields: CustomField[], values: Record<string, string | undefined>) {
  const out: Record<string, CustomValue> = {};
  for (const f of fields) {
    const raw = values?.[f.key];
    if (raw === undefined || raw === null || String(raw).trim() === '') continue;
    out[f.key] =
      f.type === 'BOOLEAN'
        ? raw === 'true'
        : f.type === 'NUMBER'
          ? Number(raw)
          : String(raw).trim();
  }
  return out;
}

function fromCustom(custom: Record<string, CustomValue>) {
  const out: Record<string, string> = {};
  for (const [k, v] of Object.entries(custom)) out[k] = String(v);
  return out;
}

/** The input for one custom field; Form.Item passes id, value and onChange through. */
export function CustomInput({
  field,
  ...control
}: {
  field: CustomField;
  id?: string;
  value?: string;
  onChange?: (value: unknown) => void;
}) {
  switch (field.type) {
    case 'NUMBER':
      return <Input {...control} inputMode="decimal" />;
    case 'DATE':
      return <Input {...control} type="date" />;
    case 'BOOLEAN':
      return (
        <Select
          {...control}
          allowClear
          placeholder="—"
          aria-label={field.label}
          options={[
            { value: 'true', label: 'Yes', title: 'Yes' },
            { value: 'false', label: 'No', title: 'No' },
          ]}
        />
      );
    case 'CHOICE':
      return (
        <Select
          {...control}
          allowClear
          showSearch
          placeholder="Choose"
          aria-label={field.label}
          options={field.choices.map((c) => ({ value: c, label: c, title: c }))}
        />
      );
    default:
      return <Input {...control} maxLength={1000} />;
  }
}

/** Adds a contact, or changes one (attributes and custom values; status and tags are separate). */
export function ContactFormDialog({
  contact,
  fields,
  countries,
  tags,
  onClose,
  onDone,
}: {
  /** Absent when adding. */
  contact?: Contact;
  fields: CustomField[];
  countries: { value: string; label: string }[];
  tags: TagRef[];
  onClose: () => void;
  onDone: (contact: Contact) => void;
}) {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [form] = Form.useForm<Values>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const adding = !contact;
  const canCreateTags = hasPermission(AUDIENCE_PERMS.tagCreate);
  const status = Form.useWatch('status', form);
  const [layout, setLayout] = useState<ContactFormField[] | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    fieldsApi
      .form(controller.signal)
      .then((r) => setLayout(r.data))
      .catch(() => {
        if (!controller.signal.aborted) setLayout(fallbackForm(fields));
      });
    return () => controller.abort();
  }, [fields]);

  const entries = (layout ?? []).filter((f) => !f.locked);
  const shownKeys = new Set(entries.filter((f) => f.shown).map((f) => `${f.kind}:${f.key}`));
  const isShown = (kind: 'STANDARD' | 'CUSTOM', key: string) =>
    layout === null || shownKeys.has(`${kind}:${key}`);

  const initialValues: Partial<Values> = contact
    ? {
        email: contact.email,
        firstName: contact.firstName ?? undefined,
        lastName: contact.lastName ?? undefined,
        phone: contact.phone ?? undefined,
        company: contact.company ?? undefined,
        jobTitle: contact.jobTitle ?? undefined,
        country: contact.country ?? undefined,
        state: contact.state ?? undefined,
        city: contact.city ?? undefined,
        dateOfBirth: contact.dateOfBirth ?? undefined,
        custom: fromCustom(contact.custom),
      }
    : { status: 'SUBSCRIBED', consent: false, tags: [], custom: {} };

  /** Tags typed in that do not exist yet are created first. */
  const tagIds = async (chosen: string[]) => {
    const ids: string[] = [];
    for (const value of chosen) {
      const known = tags.find(
        (t) => t.id === value || t.name.toLowerCase() === value.toLowerCase(),
      );
      if (known) ids.push(known.id);
      else ids.push((await tagsApi.create(value.trim(), 'default')).data.id);
    }
    return ids;
  };

  const submit = async () => {
    if (busy) return;
    let v: Values;
    try {
      v = await form.validateFields();
    } catch {
      return;
    }
    // A field hidden from the form keeps the value the contact already has.
    const value = (key: StandardKey) =>
      isShown('STANDARD', key) ? v[key] || null : (contact?.[key] ?? null);
    const hiddenCustom: Record<string, CustomValue> = {};
    for (const [k, val] of Object.entries(contact?.custom ?? {})) {
      if (!isShown('CUSTOM', k)) hiddenCustom[k] = val;
    }
    const input: ContactInput = {
      email: v.email.trim(),
      firstName: value('firstName'),
      lastName: value('lastName'),
      phone: value('phone'),
      company: value('company'),
      jobTitle: value('jobTitle'),
      country: value('country'),
      state: value('state'),
      city: value('city'),
      dateOfBirth: value('dateOfBirth'),
      custom: {
        ...hiddenCustom,
        ...toCustom(
          fields.filter((f) => isShown('CUSTOM', f.key)),
          v.custom ?? {},
        ),
      },
    };
    setBusy(true);
    setError(null);
    try {
      const saved = adding
        ? await contactsApi.create({
            contact: input,
            status: v.status,
            consent: v.status === 'SUBSCRIBED' && v.consent,
            tagIds: await tagIds(v.tags ?? []),
          })
        : await contactsApi.update(contact.id, contact.version, input);
      toast.success(adding ? 'Contact added.' : 'Contact saved.');
      onDone(saved.data);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      const fieldErrors = err.kind === 'validation' ? serverFieldErrors(err) : {};
      const shown = Object.entries(fieldErrors).filter(([, m]) => m);
      if (shown.length) {
        form.setFields(
          shown.map(([name, message]) => ({
            name: name.startsWith('custom.') ? ['custom', name.slice(7)] : name,
            errors: [message as string],
          })) as Parameters<typeof form.setFields>[0],
        );
      }
      if (!shown.length || err.kind !== 'validation') setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      width={720}
      title={adding ? 'Add contact' : 'Edit contact'}
      okText={adding ? 'Add contact' : 'Save contact'}
      okButtonProps={{ loading: busy }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      closable={!busy}
      mask={{ closable: !busy }}
      destroyOnHidden
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      {layout === null && (
        <div style={{ textAlign: 'center', padding: 24 }}>
          <Spin aria-label="Loading the form" />
        </div>
      )}
      <Form
        style={layout === null ? { display: 'none' } : undefined}
        form={form}
        layout="vertical"
        noValidate
        initialValues={initialValues}
        onFinish={() => void submit()}
      >
        <Row gutter={16}>
          <Col xs={24}>
            <Form.Item
              label="Email"
              name="email"
              required
              rules={[
                { required: true, whitespace: true, message: 'Enter an email address.' },
                { pattern: EMAIL, message: 'Enter a valid email address.' },
              ]}
            >
              <Input maxLength={254} autoFocus type="email" autoComplete="off" />
            </Form.Item>
          </Col>
          {entries
            .filter((f) => f.shown)
            .map((f) => (
              <Col xs={24} sm={12} key={`${f.kind}:${f.key}`}>
                {f.kind === 'STANDARD' ? standardItem(f, countries) : customItem(f, fields)}
              </Col>
            ))}
        </Row>

        {adding && (
          <>
            <Form.Item label="Tags" name="tags">
              <Select
                mode={canCreateTags ? 'tags' : 'multiple'}
                aria-label="Tags"
                placeholder={canCreateTags ? 'Choose or type a new tag' : 'Choose tags'}
                optionFilterProp="label"
                options={tags.map((t) => ({ value: t.id, label: t.name, title: t.name }))}
              />
            </Form.Item>
            <Form.Item label="Status" name="status">
              <Radio.Group
                options={[
                  { value: 'SUBSCRIBED', label: 'Subscribed' },
                  { value: 'UNSUBSCRIBED', label: 'Unsubscribed' },
                ]}
              />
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
                        : Promise.reject(
                            new Error('Confirm consent, or add the contact as unsubscribed.'),
                          ),
                  },
                ]}
              >
                <Checkbox>This person agreed to receive email from us.</Checkbox>
              </Form.Item>
            )}
          </>
        )}
      </Form>
    </Modal>
  );
}

function requiredRule(f: ContactFormField) {
  return f.required
    ? [{ required: true, whitespace: true, message: `Enter ${f.label.toLowerCase()}.` }]
    : [];
}

function standardInput(key: string, countries: { value: string; label: string }[]): ReactNode {
  switch (key) {
    case 'phone':
      return <Input maxLength={40} inputMode="tel" />;
    case 'company':
      return <Input maxLength={200} />;
    case 'country':
      return (
        <Select
          allowClear
          showSearch
          optionFilterProp="label"
          placeholder="Choose"
          aria-label="Country"
          options={countries.map((c) => ({ ...c, title: c.label }))}
        />
      );
    case 'dateOfBirth':
      return <Input type="date" />;
    default:
      return <Input maxLength={100} />;
  }
}

function standardItem(f: ContactFormField, countries: { value: string; label: string }[]) {
  return (
    <Form.Item label={f.label} name={f.key} required={f.required} rules={requiredRule(f)}>
      {standardInput(f.key, countries)}
    </Form.Item>
  );
}

function customItem(f: ContactFormField, fields: CustomField[]) {
  const field: CustomField = fields.find((c) => c.key === f.key) ?? {
    id: f.id ?? f.key,
    key: f.key,
    label: f.label,
    type: f.type === 'EMAIL' ? 'TEXT' : f.type,
    choices: f.choices,
    required: f.required,
    shown: f.shown,
    position: f.position,
    version: 0,
    createdAt: '',
  };
  return (
    <Form.Item
      label={f.label}
      name={['custom', f.key]}
      required={f.required}
      rules={[
        ...requiredRule(f),
        ...(field.type === 'NUMBER'
          ? [{ pattern: /^-?\d+(\.\d+)?$/, message: 'Enter a number.' }]
          : []),
      ]}
    >
      <CustomInput field={field} />
    </Form.Item>
  );
}
