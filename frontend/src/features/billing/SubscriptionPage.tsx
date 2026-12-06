import {
  Alert,
  Button,
  Card,
  Descriptions,
  Space,
  Spin,
  Tag,
  Typography,
} from "antd";
import dayjs from "dayjs";
import { useApiQuery } from "@/shared/api/useApiQuery";
import { useAuth } from "@/auth/AuthContext";
import { billingApi } from "./api";
import { UsageTable } from "./UsageTable";

/** Modules 5.1, 5.6: current plan, its limits and use so far. Payments come with the billing slice. */
export function SubscriptionPage() {
  const { hasPermission } = useAuth();
  const { data, error, isLoading, reload } = useApiQuery("subscription", (s) =>
    billingApi.subscription(s),
  );

  return (
    <Space
      orientation="vertical"
      size="large"
      style={{ width: "100%", maxWidth: 720 }}
    >
      <Typography.Title level={3}>Subscription & billing</Typography.Title>
      {isLoading && <Spin aria-label="Loading subscription" />}
      {!isLoading && error && (
        <Alert
          type="error"
          showIcon
          title="The subscription could not be loaded"
          description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ""}`}
          action={<Button onClick={reload}>Try again</Button>}
        />
      )}
      {!isLoading && data && (
        <>
          <Card>
            <Descriptions column={1} size="small">
              <Descriptions.Item label="Plan">
                {data.planName}
              </Descriptions.Item>
              <Descriptions.Item label="Status">
                <Tag
                  color={
                    data.status === "ACTIVE"
                      ? "green"
                      : data.status === "TRIALING"
                        ? "blue"
                        : "orange"
                  }
                >
                  {data.status === "TRIALING" ? "Trial" : data.status}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item
                label={data.status === "TRIALING" ? "Trial ends" : "Renews"}
              >
                {dayjs(data.currentPeriodEnd).format("D MMM YYYY")}
              </Descriptions.Item>
            </Descriptions>
          </Card>
          {hasPermission("usage.view") && <UsageCard />}
        </>
      )}
    </Space>
  );
}

function UsageCard() {
  const { data, error, isLoading, reload } = useApiQuery("usage", (s) =>
    billingApi.usage(s),
  );
  return (
    <Card title="Usage">
      {error ? (
        <Alert
          type="error"
          showIcon
          title="Usage could not be loaded"
          description={error.message}
          action={<Button onClick={reload}>Try again</Button>}
        />
      ) : (
        <UsageTable rows={data ?? []} loading={isLoading} />
      )}
    </Card>
  );
}
