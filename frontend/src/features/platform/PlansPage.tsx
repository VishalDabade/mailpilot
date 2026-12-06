import { useState } from 'react';
import {
  App,
  Button,
  Checkbox,
  Col,
  Drawer,
  Flex,
  Form,
  Input,
  InputNumber,
  Popconfirm,
  Row,
  Select,
  Space,
  Switch,
  Table,
  Tag,
  Typography,
} from 'antd';
import { MinusCircleOutlined, PlusOutlined } from '@ant-design/icons';
import { useAuth } from '@/auth/AuthContext';
import { LoadError } from '@/features/team/LoadError';
import { ApiError } from '@/shared/api/client';
import { applyFieldErrors } from '@/shared/api/formErrors';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { plansApi, statusColor, type Plan, type PlanCatalogue, type PlanInput, type PlanLimit } from './api';

interface PlanForm {
  code: string;
  name: string;
  description?: string;
  tier: string;
  billingInterval?: string;
  price: number;
  currency: string;
  trialDays?: number | null;
  publicPlan: boolean;
  limits: PlanLimit[];
  features: string[];
}

const label = (code: string) => code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, ' ');

function toForm(p?: Plan): Partial<PlanForm> {
  if (!p) {
    return { tier: 'STARTER', billingInterval: 'MONTHLY', price: 0, currency: 'INR', publicPlan: true, limits: [], features: [] };
  }
  return {
    code: p.code,
    name: p.name,
    description: p.description ?? undefined,
    tier: p.tier,
    billingInterval: p.billingInterval ?? undefined,
    price: p.price,
    currency: p.currency,
    trialDays: p.trialDays,
    publicPlan: p.publicPlan,
    limits: p.limits,
    features: Object.entries(p.features)
      .filter(([, on]) => on)
      .map(([code]) => code),
  };
}

function toInput(v: PlanForm, catalogue: PlanCatalogue): PlanInput {
  return {
    code: v.code,
    name: v.name,
    description: v.description ?? null,
    tier: v.tier,
    billingInterval: v.tier === 'TRIAL' ? null : (v.billingInterval ?? null),
    price: v.price ?? 0,
    currency: v.currency,
    trialDays: v.trialDays ?? null,
    publicPlan: v.publicPlan,
    limits: v.limits ?? [],
    features: Object.fromEntries(Object.keys(catalogue.features).map((f) => [f, (v.features ?? []).includes(f)])),
  };
}

/** Module 1.3: plans, their limits and features. */
export function PlansPage() {
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const canManage = hasPermission('platform.plan.manage');
  const [attempt, setAttempt] = useState(0);
  const plans = useApiQuery(`admin-plans:${attempt}`, (s) => plansApi.list(s));
  const catalogue = useApiQuery('plan-catalogue', (s) => plansApi.catalogue(s));
  const [editing, setEditing] = useState<Plan | 'new' | null>(null);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<PlanForm>();
  const tier = Form.useWatch('tier', form);

  const open = (p: Plan | 'new') => {
    setEditing(p);
    form.resetFields();
    form.setFieldsValue(toForm(p === 'new' ? undefined : p) as PlanForm);
  };

  const save = async () => {
    if (!catalogue.data || !editing) return;
    const values = await form.validateFields();
    setSaving(true);
    try {
      const input = toInput(values, catalogue.data);
      if (editing === 'new') await plansApi.create(input);
      else await plansApi.update(editing.id, input);
      message.success(editing === 'new' ? 'Plan created' : 'Plan saved');
      setEditing(null);
      setAttempt((n) => n + 1);
    } catch (e) {
      const rest = applyFieldErrors(form, e);
      if (rest) message.error(rest);
    } finally {
      setSaving(false);
    }
  };

  const toggle = async (p: Plan) => {
    try {
      if (p.status === 'ACTIVE') await plansApi.archive(p.id);
      else await plansApi.restore(p.id);
      message.success(p.status === 'ACTIVE' ? 'Plan archived' : 'Plan restored');
      setAttempt((n) => n + 1);
    } catch (e) {
      message.error(e instanceof ApiError ? e.message : 'That did not work. Try again.');
    }
  };

  const error = plans.error ?? catalogue.error;
  return (
    <Space orientation="vertical" size="large" style={{ width: '100%' }}>
      <Flex justify="space-between" align="center">
        <Typography.Title level={3} style={{ margin: 0 }}>
          Plans
        </Typography.Title>
        {canManage && (
          <Button type="primary" icon={<PlusOutlined />} onClick={() => open('new')} disabled={!catalogue.data}>
            New plan
          </Button>
        )}
      </Flex>
      {error ? (
        <LoadError what="Plans" error={error} retry={() => setAttempt((n) => n + 1)} />
      ) : (
        <Table<Plan>
          rowKey="id"
          loading={plans.isLoading}
          dataSource={plans.data ?? []}
          pagination={false}
          columns={[
            {
              title: 'Plan',
              dataIndex: 'name',
              render: (name: string, p) => (
                <Space orientation="vertical" size={0}>
                  <Typography.Text strong>{name}</Typography.Text>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {p.code} · {label(p.tier)}
                    {p.publicPlan ? '' : ' · hidden'}
                  </Typography.Text>
                </Space>
              ),
            },
            {
              title: 'Price',
              render: (_, p) =>
                p.price > 0 ? `${p.currency} ${p.price} / ${p.billingInterval === 'YEARLY' ? 'year' : 'month'}` : 'Free',
            },
            {
              title: 'Limits',
              dataIndex: 'limits',
              render: (limits: PlanLimit[]) =>
                limits.map((l) => (
                  <Tag key={l.metric} bordered={false}>
                    {label(l.metric)}: {l.value.toLocaleString()}
                  </Tag>
                )),
            },
            { title: 'Companies', dataIndex: 'subscriptions' },
            { title: 'Status', dataIndex: 'status', render: (s: string) => <Tag color={statusColor[s]}>{s}</Tag> },
            ...(canManage
              ? [
                  {
                    title: '',
                    key: 'actions',
                    render: (_: unknown, p: Plan) => (
                      <Space>
                        <Button size="small" onClick={() => open(p)} disabled={!catalogue.data}>
                          Edit
                        </Button>
                        {p.code !== 'TRIAL' && (
                          <Popconfirm
                            title={p.status === 'ACTIVE' ? 'Archive this plan?' : 'Restore this plan?'}
                            description={
                              p.status === 'ACTIVE' ? 'New companies cannot choose it; current ones keep it.' : undefined
                            }
                            onConfirm={() => void toggle(p)}
                          >
                            <Button size="small">{p.status === 'ACTIVE' ? 'Archive' : 'Restore'}</Button>
                          </Popconfirm>
                        )}
                      </Space>
                    ),
                  },
                ]
              : []),
          ]}
        />
      )}
      <Drawer
        open={editing !== null}
        width={640}
        title={editing === 'new' ? 'New plan' : `Edit ${editing?.name ?? ''}`}
        onClose={() => setEditing(null)}
        extra={
          <Button type="primary" loading={saving} onClick={() => void save()}>
            Save
          </Button>
        }
        destroyOnHidden
      >
        {catalogue.data && (
          <Form form={form} layout="vertical" requiredMark="optional">
            <Row gutter={12}>
              <Col span={10}>
                <Form.Item
                  name="code"
                  label="Code"
                  rules={[
                    { required: true, message: 'Enter a code.' },
                    { pattern: /^[A-Za-z][A-Za-z0-9_]{1,31}$/, message: 'Letters, digits and underscores.' },
                  ]}
                  normalize={(v: string) => v?.toUpperCase()}
                >
                  <Input disabled={editing !== 'new'} placeholder="GROWTH_MONTHLY" />
                </Form.Item>
              </Col>
              <Col span={14}>
                <Form.Item name="name" label="Name" rules={[{ required: true, whitespace: true, max: 100 }]}>
                  <Input />
                </Form.Item>
              </Col>
            </Row>
            <Form.Item name="description" label="Description" rules={[{ max: 500 }]}>
              <Input.TextArea rows={2} />
            </Form.Item>
            <Row gutter={12}>
              <Col span={8}>
                <Form.Item name="tier" label="Tier" rules={[{ required: true }]}>
                  <Select options={catalogue.data.tiers.map((t) => ({ value: t, label: label(t) }))} />
                </Form.Item>
              </Col>
              <Col span={8}>
                <Form.Item name="billingInterval" label="Billing" rules={[{ required: tier !== 'TRIAL' }]}>
                  <Select
                    disabled={tier === 'TRIAL'}
                    options={catalogue.data.intervals.map((t) => ({ value: t, label: label(t) }))}
                  />
                </Form.Item>
              </Col>
              <Col span={8}>
                <Form.Item name="trialDays" label="Trial days" rules={[{ required: tier === 'TRIAL' }]}>
                  <InputNumber min={0} max={90} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
            </Row>
            <Row gutter={12}>
              <Col span={8}>
                <Form.Item name="currency" label="Currency" rules={[{ required: true, len: 3 }]} normalize={(v: string) => v?.toUpperCase()}>
                  <Input maxLength={3} />
                </Form.Item>
              </Col>
              <Col span={8}>
                <Form.Item name="price" label="Price" rules={[{ required: true }]}>
                  <InputNumber min={0} precision={2} disabled={tier === 'TRIAL'} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
              <Col span={8}>
                <Form.Item name="publicPlan" label="Shown to companies" valuePropName="checked">
                  <Switch />
                </Form.Item>
              </Col>
            </Row>
            <Typography.Title level={5}>Limits</Typography.Title>
            <Form.List name="limits">
              {(fields, { add, remove }) => (
                <>
                  {fields.map((f) => (
                    <Flex key={f.key} gap={8} align="baseline">
                      <Form.Item name={[f.name, 'metric']} rules={[{ required: true, message: 'Choose' }]} style={{ flex: 2 }}>
                        <Select
                          aria-label="Limit"
                          options={catalogue.data!.metrics.map((m) => ({ value: m, label: label(m) }))}
                        />
                      </Form.Item>
                      <Form.Item name={[f.name, 'value']} rules={[{ required: true, message: 'Enter' }]} style={{ flex: 1 }}>
                        <InputNumber aria-label="Value" min={0} style={{ width: '100%' }} />
                      </Form.Item>
                      <Form.Item name={[f.name, 'enforcement']} initialValue="HARD" style={{ flex: 1 }}>
                        <Select
                          aria-label="Enforcement"
                          options={[
                            { value: 'HARD', label: 'Block' },
                            { value: 'SOFT', label: 'Warn' },
                          ]}
                        />
                      </Form.Item>
                      <MinusCircleOutlined aria-label="Remove limit" onClick={() => remove(f.name)} />
                    </Flex>
                  ))}
                  <Button type="dashed" icon={<PlusOutlined />} onClick={() => add({ enforcement: 'HARD' })} block>
                    Add limit
                  </Button>
                </>
              )}
            </Form.List>
            <Typography.Title level={5} style={{ marginTop: 24 }}>
              Features
            </Typography.Title>
            <Form.Item name="features">
              <Checkbox.Group style={{ width: '100%' }}>
                <Row gutter={[8, 8]}>
                  {Object.entries(catalogue.data.features).map(([code, name]) => (
                    <Col span={12} key={code}>
                      <Checkbox value={code}>{name}</Checkbox>
                    </Col>
                  ))}
                </Row>
              </Checkbox.Group>
            </Form.Item>
          </Form>
        )}
      </Drawer>
    </Space>
  );
}
