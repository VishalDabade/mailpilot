import { Card, Flex, List, Tabs, Typography } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { activityText } from '@/features/audience/activityText';
import type { Campaign } from '@/features/campaigns/campaignApi';
import { count } from '@/features/reports/reportApi';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import type { CampaignOverview, RecentContact } from './dashboardApi';

/** One campaign line: its name (opening it), its status and what matters about it now. */
function CampaignItem({ c, detail }: { c: Campaign; detail: ReactNode }) {
  return (
    <List.Item>
      <Flex justify="space-between" align="center" gap={12} style={{ width: '100%' }} wrap>
        <div style={{ minWidth: 0 }}>
          <Link to={`/campaigns/${c.id}`}>{c.name}</Link>
          <div>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {detail}
            </Typography.Text>
          </div>
        </div>
        <StatusBadge status={c.status} />
      </Flex>
    </List.Item>
  );
}

function CampaignList({
  items,
  empty,
  detail,
  more,
}: {
  items: Campaign[];
  empty: string;
  detail: (c: Campaign) => ReactNode;
  more?: { to: string; label: string };
}) {
  return (
    <>
      <List
        size="small"
        dataSource={items}
        locale={{ emptyText: empty }}
        renderItem={(c) => <CampaignItem key={c.id} c={c} detail={detail(c)} />}
      />
      {more && items.length > 0 && (
        <div style={{ marginTop: 8 }}>
          <Link to={more.to}>{more.label}</Link>
        </div>
      )}
    </>
  );
}

function sentText(c: Campaign): string {
  const s = c.sending;
  if (!s) return `Changed ${formatDateTime(c.updatedAt)}`;
  const progress =
    s.total != null ? `${count(s.sent ?? 0)} of ${count(s.total)} sent` : 'Finding recipients';
  return `${progress} · ${formatDateTime(s.finishedAt ?? s.startedAt ?? s.requestedAt)}`;
}

/** Scheduled, draft and failed campaigns and recent sending, in tabs with their counts. */
export function CampaignTabs({ data }: { data: CampaignOverview }) {
  const n = data.byStatus;
  return (
    <Card size="small" title="Campaigns">
      <Tabs
        size="small"
        items={[
          {
            key: 'scheduled',
            label: `Coming up (${count(n.SCHEDULED ?? 0)})`,
            children: (
              <CampaignList
                items={data.scheduled}
                empty="No campaigns are scheduled"
                detail={(c) => `Goes out ${formatDateTime(c.scheduledAt)}`}
                more={{ to: '/campaigns/scheduled', label: 'All scheduled campaigns' }}
              />
            ),
          },
          {
            key: 'drafts',
            label: `Drafts (${count(n.DRAFT ?? 0)})`,
            children: (
              <CampaignList
                items={data.drafts}
                empty="No drafts"
                detail={(c) => `${c.done} of 5 sections done · changed ${formatDate(c.updatedAt)}`}
                more={{ to: '/campaigns/drafts', label: 'All drafts' }}
              />
            ),
          },
          {
            key: 'failed',
            label: `Failed (${count(n.FAILED ?? 0)})`,
            children: (
              <CampaignList
                items={data.failed}
                empty="No campaigns failed"
                detail={(c) => c.sending?.failureReason ?? `Changed ${formatDateTime(c.updatedAt)}`}
                more={{ to: '/campaigns?status=FAILED', label: 'All failed campaigns' }}
              />
            ),
          },
          {
            key: 'recent',
            label: 'Recent sending',
            children: (
              <CampaignList
                items={data.recent}
                empty="Nothing has been sent yet"
                detail={sentText}
                more={{ to: '/campaigns', label: 'All campaigns' }}
              />
            ),
          },
        ]}
      />
    </Card>
  );
}

/** The latest sign-ups, status changes, opens and clicks, each with its contact. */
export function RecentContacts({ items, canOpen }: { items: RecentContact[]; canOpen: boolean }) {
  return (
    <Card size="small" title="Recent contact activity">
      <List
        size="small"
        dataSource={items}
        locale={{ emptyText: 'No contact activity yet' }}
        renderItem={(a) => (
          <List.Item key={a.id}>
            <div style={{ minWidth: 0, width: '100%' }}>
              <Flex justify="space-between" gap={8} wrap>
                {canOpen ? (
                  <Link to={`/contacts/${a.contactId}`}>{a.email}</Link>
                ) : (
                  <Typography.Text>{a.email}</Typography.Text>
                )}
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {formatDateTime(a.occurredAt)}
                </Typography.Text>
              </Flex>
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {activityText(a, [])}
              </Typography.Text>
            </div>
          </List.Item>
        )}
      />
    </Card>
  );
}

/** Contacts and this month's emails; plan limits come with billing (S-02), automations with AU-01. */
export function UsageCard({
  contacts,
  sentThisMonth,
  monthStart,
}: {
  contacts: number | null;
  sentThisMonth: number | null;
  monthStart: string | null;
}) {
  const row = (label: string, value: ReactNode, note?: string) => (
    <Flex justify="space-between" align="baseline" style={{ padding: '6px 0' }} gap={8}>
      <div>
        <div>{label}</div>
        {note && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {note}
          </Typography.Text>
        )}
      </div>
      <span className="tabular" style={{ fontWeight: 600 }}>
        {value}
      </span>
    </Flex>
  );
  return (
    <Card size="small" title="Account usage">
      {row('Contacts', contacts == null ? '—' : count(contacts))}
      {row(
        'Emails sent this month',
        sentThisMonth == null ? '—' : count(sentThisMonth),
        monthStart ? `Since ${formatDate(monthStart)}` : undefined,
      )}
      {row('Active automations', '—', 'Automations are not available yet')}
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Plan limits will show here once billing is set up.
      </Typography.Text>
    </Card>
  );
}
