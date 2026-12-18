/** Opens and clicks of a sent campaign (T-02): people, rates, links and what they used. */
import { Flex, Statistic, Table, Tooltip, Typography } from 'antd';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { sendingApi, type PeopleCount, type TrackedLink } from './sendingApi';

const rate = (part: number, whole: number) =>
  whole > 0
    ? `${((part / whole) * 100).toLocaleString(undefined, { maximumFractionDigits: 1 })}%`
    : '–';

function Breakdown({ title, rows }: { title: string; rows: PeopleCount[] }) {
  if (rows.length === 0) return null;
  return (
    <Flex vertical gap={2} style={{ minWidth: 160 }}>
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        {title}
      </Typography.Text>
      {rows.map((r) => (
        <Typography.Text key={r.name} className="tabular">
          {r.name}: {r.people.toLocaleString()}
        </Typography.Text>
      ))}
    </Flex>
  );
}

/** @param refresh changes whenever the panel looks again */
export function EngagementSection({
  campaignId,
  refresh,
}: {
  campaignId: string;
  refresh: number;
}) {
  const e = useApiQuery(`campaign-engagement:${campaignId}:${refresh}`, (s) =>
    sendingApi.engagement(campaignId, s),
  );
  const d = e.data;
  if (!d) return null;
  if (!d.trackOpens && !d.trackClicks) {
    return (
      <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
        Opens and clicks were not tracked for this campaign.
      </Typography.Paragraph>
    );
  }
  const machines = [
    d.machineOpens > 0
      ? `${d.machineOpens.toLocaleString()} image ${d.machineOpens === 1 ? 'load' : 'loads'} by Apple Mail Privacy Protection and other programs`
      : null,
    d.machineClicks > 0
      ? `${d.machineClicks.toLocaleString()} link ${d.machineClicks === 1 ? 'check' : 'checks'} by security scanners`
      : null,
  ].filter(Boolean);
  return (
    <section aria-label="Opens and clicks">
      <Typography.Title level={5} style={{ marginTop: 8 }}>
        Opens and clicks
      </Typography.Title>
      <Flex gap={32} wrap style={{ margin: '8px 0 12px' }}>
        {d.trackOpens && (
          <Tooltip title="People who opened it at least once, out of those it was sent to. A click counts as an open.">
            <div>
              <Statistic title="Opened" value={rate(d.opened, d.sent)} />
              <Typography.Text type="secondary" className="tabular" style={{ fontSize: 13 }}>
                {d.opened.toLocaleString()} people · {d.opens.toLocaleString()} opens
              </Typography.Text>
            </div>
          </Tooltip>
        )}
        {d.trackClicks && (
          <Tooltip title="People who clicked a link at least once, out of those it was sent to.">
            <div>
              <Statistic title="Clicked" value={rate(d.clicked, d.sent)} />
              <Typography.Text type="secondary" className="tabular" style={{ fontSize: 13 }}>
                {d.clicked.toLocaleString()} people · {d.clicks.toLocaleString()} clicks
              </Typography.Text>
            </div>
          </Tooltip>
        )}
        {d.trackOpens && d.trackClicks && (
          <Tooltip title="Of the people who opened it, how many clicked.">
            <div>
              <Statistic title="Clicked after opening" value={rate(d.clicked, d.opened)} />
            </div>
          </Tooltip>
        )}
      </Flex>
      {machines.length > 0 && (
        <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
          Not counted: {machines.join('; ')}.
        </Typography.Paragraph>
      )}
      {(d.devices.length > 0 || d.browsers.length > 0 || d.countries.length > 0) && (
        <Flex gap={32} wrap style={{ marginBottom: 12 }}>
          <Breakdown title="Devices" rows={d.devices} />
          <Breakdown title="Browsers and email programs" rows={d.browsers} />
          <Breakdown title="Countries" rows={d.countries} />
        </Flex>
      )}
      {d.trackClicks && d.links.length > 0 && (
        <Table<TrackedLink>
          rowKey="number"
          size="small"
          pagination={false}
          dataSource={d.links}
          scroll={{ x: 'max-content' }}
          style={{ marginBottom: 16 }}
          columns={[
            {
              title: 'Link',
              dataIndex: 'url',
              key: 'url',
              render: (url: string) => (
                <Typography.Text ellipsis={{ tooltip: url }} style={{ maxWidth: 460 }}>
                  {url}
                </Typography.Text>
              ),
            },
            {
              title: 'People',
              dataIndex: 'people',
              key: 'people',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
            {
              title: 'Clicks',
              dataIndex: 'clicks',
              key: 'clicks',
              align: 'right',
              render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
            },
          ]}
        />
      )}
    </section>
  );
}
