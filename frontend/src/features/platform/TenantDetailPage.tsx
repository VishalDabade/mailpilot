import { useState } from "react";
import {
  Alert,
  App,
  Breadcrumb,
  Button,
  Card,
  Descriptions,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Select,
  Space,
  Spin,
  Table,
  Tabs,
  Tag,
  Typography,
} from "antd";
import { Link, useParams } from "react-router-dom";
import { useAuth } from "@/auth/AuthContext";
import { auditApi } from "@/features/audit/api";
import { AuditLogView } from "@/features/audit/AuditLogView";
import { UsageTable } from "@/features/billing/UsageTable";
import { LoadError } from "@/features/team/LoadError";
import { ApiError } from "@/shared/api/client";
import { useApiQuery } from "@/shared/api/useApiQuery";
import {
  formatDate,
  formatDateTime,
  plansApi,
  statusColor,
  tenantsApi,
  type SignIn,
  type StaffMember,
  type TenantDetail,
} from "./api";

type Dialog = "suspend" | "close" | "plan" | "trial" | null;

/** Module 1.2: one company — profile, subscription, people, sign-ins — and operator actions. */
export function TenantDetailPage() {
  const { id = "" } = useParams();
  const { hasPermission } = useAuth();
  const { message } = App.useApp();
  const canManage = hasPermission("platform.tenant.manage");
  const {
    data: loaded,
    error,
    isLoading,
    reload,
  } = useApiQuery(`tenant:${id}`, (s) => tenantsApi.get(id, s));
  const [updated, setUpdated] = useState<TenantDetail>();
  const tenant = updated?.id === id ? updated : loaded;
  const [dialog, setDialog] = useState<Dialog>(null);
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm();

  if (error)
    return <LoadError what="The company" error={error} retry={reload} />;
  if (isLoading || !tenant) return <Spin aria-label="Loading" />;

  const run = async (
    action: () => Promise<{ data: TenantDetail }>,
    done: string,
  ) => {
    setBusy(true);
    try {
      setUpdated((await action()).data);
      setDialog(null);
      form.resetFields();
      message.success(done);
    } catch (e) {
      message.error(
        e instanceof ApiError ? e.message : "That did not work. Try again.",
      );
    } finally {
      setBusy(false);
    }
  };

  const submit = async () => {
    const values = (await form.validateFields()) as {
      reason?: string;
      planId?: string;
      days?: number;
    };
    if (dialog === "suspend")
      await run(
        () => tenantsApi.suspend(id, values.reason!),
        "Company suspended",
      );
    if (dialog === "close")
      await run(() => tenantsApi.close(id, values.reason!), "Company closed");
    if (dialog === "plan")
      await run(
        () => tenantsApi.changePlan(id, values.planId!),
        "Plan changed",
      );
    if (dialog === "trial")
      await run(
        () => tenantsApi.extendTrial(id, values.days!),
        "Trial extended",
      );
  };

  const closed = tenant.status === "CLOSED";
  const onTrial = tenant.subscription?.status === "TRIALING";

  return (
    <Space orientation="vertical" size="large" style={{ width: "100%" }}>
      <Breadcrumb
        items={[
          { title: <Link to="/platform/tenants">Companies</Link> },
          { title: tenant.name },
        ]}
      />
      <Flex justify="space-between" align="center" wrap gap={12}>
        <Space>
          <Typography.Title level={3} style={{ margin: 0 }}>
            {tenant.name}
          </Typography.Title>
          <Tag color={statusColor[tenant.status]}>{tenant.status}</Tag>
        </Space>
        {canManage && !closed && (
          <Space wrap>
            {tenant.status === "SUSPENDED" ? (
              <Button
                onClick={() =>
                  void run(
                    () => tenantsApi.reactivate(id),
                    "Company reactivated",
                  )
                }
                loading={busy}
              >
                Reactivate
              </Button>
            ) : (
              <Button onClick={() => setDialog("suspend")}>Suspend</Button>
            )}
            <Button danger onClick={() => setDialog("close")}>
              Close company
            </Button>
          </Space>
        )}
      </Flex>
      {tenant.statusReason && (
        <Alert
          type={closed ? "info" : "warning"}
          showIcon
          title={`${closed ? "Closed" : "Suspended"} ${formatDateTime(tenant.statusChangedAt)}`}
          description={tenant.statusReason}
        />
      )}
      <Card title="Profile">
        <Descriptions column={{ xs: 1, md: 2 }} size="small">
          <Descriptions.Item label="Code">{tenant.code}</Descriptions.Item>
          <Descriptions.Item label="Created">
            {formatDate(tenant.createdAt)}
          </Descriptions.Item>
          <Descriptions.Item label="Legal name">
            {tenant.legalName ?? "—"}
          </Descriptions.Item>
          <Descriptions.Item label="Website">
            {tenant.website ?? "—"}
          </Descriptions.Item>
          <Descriptions.Item label="Tax id">
            {tenant.taxId ?? "—"}
          </Descriptions.Item>
          <Descriptions.Item label="Workspaces">
            {tenant.workspaces}
          </Descriptions.Item>
          <Descriptions.Item label="Sending">
            {tenant.probation ? "On probation" : "Normal"}
          </Descriptions.Item>
          <Descriptions.Item label="Risk">{tenant.riskLevel}</Descriptions.Item>
        </Descriptions>
      </Card>
      <Card
        title="Subscription"
        extra={
          canManage &&
          !closed && (
            <Space>
              {onTrial && (
                <Button onClick={() => setDialog("trial")}>Extend trial</Button>
              )}
              <Button type="primary" onClick={() => setDialog("plan")}>
                Change plan
              </Button>
            </Space>
          )
        }
      >
        {tenant.subscription ? (
          <Descriptions column={{ xs: 1, md: 2 }} size="small">
            <Descriptions.Item label="Plan">
              {tenant.subscription.planName}
            </Descriptions.Item>
            <Descriptions.Item label="Status">
              <Tag color={statusColor[tenant.subscription.status]}>
                {tenant.subscription.status}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label="Period">
              {formatDate(tenant.subscription.currentPeriodStart)} –{" "}
              {formatDate(tenant.subscription.currentPeriodEnd)}
            </Descriptions.Item>
          </Descriptions>
        ) : (
          <Typography.Text type="secondary">
            No open subscription.
          </Typography.Text>
        )}
      </Card>
      <Card>
        <Tabs
          items={[
            {
              key: "usage",
              label: "Usage",
              children: <UsageList tenantId={id} />,
            },
            {
              key: "people",
              label: "People",
              children: <PeopleList tenantId={id} />,
            },
            {
              key: "signins",
              label: "Sign-ins",
              children: <SignInList tenantId={id} />,
            },
            ...(hasPermission("platform.audit.view")
              ? [
                  {
                    key: "audit",
                    label: "Audit log",
                    children: (
                      <AuditLogView
                        cacheKey={`tenant:${id}`}
                        load={(f, s) => auditApi.all({ tenantId: id }, f, s)}
                      />
                    ),
                  },
                ]
              : []),
            {
              key: "history",
              label: "Subscription history",
              children: (
                <Table
                  size="small"
                  rowKey={(r) => r.occurredAt + r.event}
                  pagination={false}
                  dataSource={tenant.history}
                  locale={{ emptyText: "No changes yet" }}
                  columns={[
                    {
                      title: "When",
                      dataIndex: "occurredAt",
                      render: formatDateTime,
                    },
                    { title: "Change", dataIndex: "event" },
                    {
                      title: "From",
                      dataIndex: "fromPlan",
                      render: (v: string | null) => v ?? "—",
                    },
                    {
                      title: "To",
                      dataIndex: "toPlan",
                      render: (v: string | null) => v ?? "—",
                    },
                  ]}
                />
              ),
            },
          ]}
        />
      </Card>
      <Modal
        open={dialog !== null}
        title={
          {
            suspend: "Suspend company",
            close: "Close company",
            plan: "Change plan",
            trial: "Extend trial",
            none: "",
          }[dialog ?? "none"]
        }
        okText={
          {
            suspend: "Suspend",
            close: "Close company",
            plan: "Change plan",
            trial: "Extend",
            none: "OK",
          }[dialog ?? "none"]
        }
        okButtonProps={{
          danger: dialog === "close" || dialog === "suspend",
          loading: busy,
        }}
        onOk={() => void submit()}
        onCancel={() => {
          setDialog(null);
          form.resetFields();
        }}
        destroyOnHidden
      >
        <Form form={form} layout="vertical" preserve={false}>
          {(dialog === "suspend" || dialog === "close") && (
            <>
              <Typography.Paragraph type="secondary">
                {dialog === "suspend"
                  ? "People of this company can no longer sign in until you reactivate it."
                  : "The company is closed for good; its people can no longer sign in."}
              </Typography.Paragraph>
              <Form.Item
                name="reason"
                label="Reason"
                rules={[
                  {
                    required: true,
                    whitespace: true,
                    message: "Give a reason.",
                  },
                  { max: 500, message: "Use at most 500 characters." },
                ]}
              >
                <Input.TextArea rows={3} />
              </Form.Item>
            </>
          )}
          {dialog === "plan" && (
            <PlanPicker currentPlanId={tenant.subscription?.planId} />
          )}
          {dialog === "trial" && (
            <Form.Item
              name="days"
              label="Extend by (days)"
              initialValue={7}
              rules={[
                {
                  required: true,
                  type: "number",
                  min: 1,
                  max: 90,
                  message: "Enter 1 to 90 days.",
                },
              ]}
            >
              <InputNumber min={1} max={90} />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </Space>
  );
}

function PlanPicker({ currentPlanId }: { currentPlanId?: string }) {
  const { data, isLoading } = useApiQuery("plans", (s) => plansApi.list(s));
  const options = (data ?? [])
    .filter((p) => p.status === "ACTIVE" && p.id !== currentPlanId)
    .map((p) => ({
      value: p.id,
      label: `${p.name} — ${p.price > 0 ? `${p.currency} ${p.price}/${p.billingInterval === "YEARLY" ? "year" : "month"}` : "free"}`,
    }));
  return (
    <>
      <Typography.Paragraph type="secondary">
        A new billing period starts today. Payments are not collected yet
        (Billing track).
      </Typography.Paragraph>
      <Form.Item
        name="planId"
        label="New plan"
        rules={[{ required: true, message: "Choose a plan." }]}
      >
        <Select
          loading={isLoading}
          options={options}
          placeholder="Choose a plan"
        />
      </Form.Item>
    </>
  );
}

function PeopleList({ tenantId }: { tenantId: string }) {
  const [page, setPage] = useState(0);
  const { data, meta, error, isLoading, reload } = useApiQuery(
    `tenant-people:${tenantId}:${page}`,
    (s) => tenantsApi.people(tenantId, { page, size: 20 }, s),
  );
  if (error) return <LoadError what="People" error={error} retry={reload} />;
  return (
    <Table<StaffMember>
      size="small"
      rowKey="id"
      loading={isLoading}
      dataSource={data ?? []}
      pagination={{
        current: page + 1,
        pageSize: 20,
        total: meta?.totalElements ?? 0,
        onChange: (p) => setPage(p - 1),
      }}
      columns={[
        { title: "Name", dataIndex: "name" },
        { title: "Email", dataIndex: "email" },
        {
          title: "Roles",
          dataIndex: "roles",
          render: (r: string[]) => r.join(", ") || "—",
        },
        {
          title: "Status",
          dataIndex: "status",
          render: (s: string) => <Tag color={statusColor[s]}>{s}</Tag>,
        },
        {
          title: "Last sign-in",
          dataIndex: "lastLoginAt",
          render: formatDateTime,
        },
      ]}
    />
  );
}

function SignInList({ tenantId }: { tenantId: string }) {
  const { data, error, isLoading, reload } = useApiQuery(
    `tenant-signins:${tenantId}`,
    (s) => tenantsApi.signIns(tenantId, s),
  );
  if (error) return <LoadError what="Sign-ins" error={error} retry={reload} />;
  return <SignInTable rows={data ?? []} loading={isLoading} />;
}

export function SignInTable({
  rows,
  loading,
}: {
  rows: SignIn[];
  loading: boolean;
}) {
  return (
    <Table<SignIn>
      size="small"
      rowKey={(r, i) => `${r.occurredAt}-${i}`}
      loading={loading}
      dataSource={rows}
      pagination={{ pageSize: 20 }}
      locale={{ emptyText: "No sign-ins yet" }}
      columns={[
        { title: "When", dataIndex: "occurredAt", render: formatDateTime },
        {
          title: "Who",
          dataIndex: "name",
          render: (n: string | null) => n ?? "Unknown email",
        },
        {
          title: "Outcome",
          dataIndex: "outcome",
          render: (o: string) => (
            <Tag
              color={
                o === "SUCCESS"
                  ? "green"
                  : o.includes("LOCK")
                    ? "red"
                    : "default"
              }
            >
              {o}
            </Tag>
          ),
        },
        {
          title: "IP",
          dataIndex: "ip",
          render: (v: string | null) => v ?? "—",
        },
      ]}
    />
  );
}

function UsageList({ tenantId }: { tenantId: string }) {
  const { data, error, isLoading, reload } = useApiQuery(
    `tenant-usage:${tenantId}`,
    (s) => tenantsApi.usage(tenantId, s),
  );
  if (error) return <LoadError what="Usage" error={error} retry={reload} />;
  return <UsageTable rows={data ?? []} loading={isLoading} />;
}
