import { Progress, Table, Tag, Tooltip, Typography } from "antd";
import dayjs from "dayjs";
import type { MetricUsage } from "./api";

const METRIC_LABELS: Record<string, string> = {
  CONTACTS: "Contacts",
  EMAILS_PER_CYCLE: "Emails this billing period",
  USERS: "Users",
  WORKSPACES: "Workspaces",
  STORAGE_BYTES: "Storage",
  API_CALLS: "API calls this billing period",
  AUTOMATIONS: "Automations",
  DOMAINS: "Sender domains",
};

const MB = 1024 * 1024;

function amount(metric: string, n: number) {
  return metric === "STORAGE_BYTES"
    ? `${Math.round(n / MB).toLocaleString("en-IN")} MB`
    : n.toLocaleString("en-IN");
}

/** Module 5.6 / 2.5: use against each plan limit. Shared by the company app and the platform console. */
export function UsageTable({
  rows,
  loading,
}: {
  rows: MetricUsage[];
  loading?: boolean;
}) {
  return (
    <Table<MetricUsage>
      rowKey="metric"
      size="small"
      pagination={false}
      loading={loading}
      dataSource={rows}
      columns={[
        {
          title: "What",
          dataIndex: "metric",
          render: (m: string, r) => (
            <>
              {METRIC_LABELS[m] ?? m}
              {r.perCycle && r.cycleEnd && (
                <Typography.Text
                  type="secondary"
                  style={{ display: "block", fontSize: 12 }}
                >
                  Resets {dayjs(r.cycleEnd).format("D MMM YYYY")}
                </Typography.Text>
              )}
            </>
          ),
        },
        {
          title: "Used",
          key: "used",
          width: "40%",
          render: (_, r) => {
            const taken = r.used + r.reserved;
            if (r.limit === null) {
              return `${amount(r.metric, taken)} (no limit)`;
            }
            const percent =
              r.limit === 0
                ? 100
                : Math.min(100, Math.round((taken / r.limit) * 100));
            return (
              <Tooltip
                title={
                  r.reserved > 0
                    ? `${amount(r.metric, r.reserved)} held for work in progress`
                    : undefined
                }
              >
                <div>
                  <span>{`${amount(r.metric, taken)} of ${amount(r.metric, r.limit)}`}</span>
                  <Progress
                    percent={percent}
                    size="small"
                    showInfo={false}
                    status={percent >= 100 ? "exception" : "normal"}
                    aria-label={`${METRIC_LABELS[r.metric] ?? r.metric}: ${percent}% used`}
                  />
                </div>
              </Tooltip>
            );
          },
        },
        {
          title: "Left",
          dataIndex: "available",
          render: (n: number | null, r) =>
            n === null ? "—" : amount(r.metric, n),
        },
        {
          title: "At the limit",
          dataIndex: "enforcement",
          render: (e: string | null) =>
            e === null ? (
              "—"
            ) : e === "HARD" ? (
              <Tag>Stops</Tag>
            ) : (
              <Tag color="gold">Warns only</Tag>
            ),
        },
      ]}
    />
  );
}
