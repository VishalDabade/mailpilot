import { PlusOutlined, UploadOutlined } from '@ant-design/icons';
import { Button, Card, Col, Flex, Row, Segmented, Skeleton, Space, Typography } from 'antd';
import { useMemo, useState, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { AUDIENCE_PERMS } from '@/features/audience/api';
import { CAMPAIGN_PERMS } from '@/features/campaigns/campaignApi';
import { useCreateCampaign } from '@/features/campaigns/useCreateCampaign';
import { DailyChart, StatTile } from '@/features/reports/ReportParts';
import { count, rate, REPORT_VIEW } from '@/features/reports/reportApi';
import { presetPeriod, SERIES_COLORS } from '@/features/reports/reportPeriods';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { dashboardApi, DASHBOARD_VIEW } from './dashboardApi';
import { CampaignTabs, RecentContacts, UsageCard } from './DashboardParts';
import { GettingStarted, PublicLinksWarning } from './GettingStarted';

type Days = '7' | '30' | '90';
const DAY_OPTIONS: { value: Days; label: string }[] = [
  { value: '7', label: '7 days' },
  { value: '30', label: '30 days' },
  { value: '90', label: '90 days' },
];
const IMPORT = 'audience.contact.import';

function Section({
  title,
  extra,
  children,
}: {
  title: string;
  extra?: ReactNode;
  children: ReactNode;
}) {
  return (
    <section aria-label={title} style={{ marginBottom: 16 }}>
      <Flex justify="space-between" align="center" wrap gap={8} style={{ marginBottom: 8 }}>
        <Typography.Title level={5} style={{ margin: 0 }}>
          {title}
        </Typography.Title>
        {extra}
      </Flex>
      {children}
    </section>
  );
}

/**
 * The dashboard (module.md section 1, T-04): headline figures and rates of the chosen days, campaign
 * performance and contact growth, what is coming up in campaigns, recent contact activity, usage, and
 * quick ways to start a campaign or an import. Each part shows only with the permission it needs.
 */
export function DashboardPage() {
  const { user, hasPermission } = useAuth();
  const navigate = useNavigate();
  const { create, busy } = useCreateCampaign();
  const [days, setDays] = useState<Days>('30');
  const period = useMemo(() => presetPeriod(days), [days]);
  const canFigures = hasPermission(DASHBOARD_VIEW);
  const canCampaigns = hasPermission(CAMPAIGN_PERMS.view);
  const canReports = hasPermission(REPORT_VIEW);
  const canContacts = hasPermission(AUDIENCE_PERMS.contactView);
  const key = `${period.from}:${period.to}`;

  const delivery = useApiQuery(canFigures ? `dashboard:delivery:${key}` : null, (signal) =>
    dashboardApi.delivery(period, signal),
  );
  const audience = useApiQuery(canFigures ? `dashboard:audience:${key}` : null, (signal) =>
    dashboardApi.audience(period, signal),
  );
  const setup = useApiQuery(canFigures ? 'dashboard:setup' : null, (signal) =>
    dashboardApi.setup(signal),
  );
  const campaigns = useApiQuery(canCampaigns ? 'dashboard:campaigns' : null, (signal) =>
    dashboardApi.campaigns(signal),
  );

  const actions = (
    <Space wrap>
      {hasPermission(IMPORT) && (
        <Button icon={<UploadOutlined />} onClick={() => navigate('/contacts/imports')}>
          Import contacts
        </Button>
      )}
      {hasPermission(CAMPAIGN_PERMS.create) && (
        <Button type="primary" icon={<PlusOutlined />} loading={busy} onClick={() => void create()}>
          New campaign
        </Button>
      )}
    </Space>
  );

  const header = (
    <PageHeader
      title={`Welcome, ${user?.name ?? ''}`}
      subtitle="Your email marketing at a glance"
      extra={actions}
    />
  );

  if (!canFigures && !canCampaigns) {
    return (
      <>
        {header}
        <Card>
          <Typography.Paragraph style={{ marginBottom: 0 }}>
            Use the menu to open the parts of MailPilot you have access to.
          </Typography.Paragraph>
        </Card>
      </>
    );
  }

  const d = delivery.data;
  const a = audience.data;
  const t = d?.totals;
  const label = `the last ${days} days`;

  const figures = canFigures && (
    <Section
      title="Overview"
      extra={
        <Segmented<Days>
          aria-label="Days shown"
          size="small"
          options={DAY_OPTIONS}
          value={days}
          onChange={setDays}
        />
      }
    >
      {delivery.error && !d ? (
        <ErrorState error={delivery.error} onRetry={delivery.reload} compact />
      ) : audience.error && !a ? (
        <ErrorState error={audience.error} onRetry={audience.reload} compact />
      ) : !d || !a ? (
        <Skeleton active />
      ) : (
        <Flex gap={12} wrap>
          <StatTile
            label="Contacts"
            value={count(a.summary.total)}
            note={`${count(a.summary.added)} added in ${label}`}
          />
          {campaigns.data && (
            <StatTile
              label="Campaigns"
              value={count(campaigns.data.total)}
              note={`${count(campaigns.data.byStatus.DRAFT ?? 0)} drafts`}
            />
          )}
          <StatTile label="Campaigns sent" value={count(d.campaignsSent)} note={`In ${label}`} />
          <StatTile
            label="Emails delivered"
            value={count(t?.delivered ?? 0)}
            note={`${count(t?.sent ?? 0)} sent`}
          />
          <StatTile
            label="Open rate"
            value={rate(t?.openRate)}
            note={`${count(t?.uniqueOpens ?? 0)} people opened`}
          />
          <StatTile
            label="Click rate"
            value={rate(t?.clickRate)}
            note={`${count(t?.uniqueClicks ?? 0)} people clicked`}
          />
          <StatTile
            label="Bounce rate"
            value={rate(t?.bounceRate)}
            note={`${count(t?.bounced ?? 0)} bounced`}
          />
          <StatTile
            label="Unsubscribe rate"
            value={rate(t?.unsubscribeRate)}
            note={`${count(t?.unsubscribed ?? 0)} unsubscribed`}
          />
        </Flex>
      )}
    </Section>
  );

  const charts = canFigures && d && a && (
    <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
      <Col xs={24} xl={12}>
        <DailyChart
          title="Campaign performance"
          days={d.days.map((x) => x.date)}
          series={[
            {
              key: 'sent',
              label: 'Sent',
              color: SERIES_COLORS.volume,
              kind: 'bar',
              values: d.days.map((x) => x.sent),
            },
            {
              key: 'opened',
              label: 'People who opened',
              color: SERIES_COLORS.first,
              kind: 'line',
              values: d.days.map((x) => x.uniqueOpens),
            },
            {
              key: 'clicked',
              label: 'People who clicked',
              color: SERIES_COLORS.second,
              kind: 'line',
              values: d.days.map((x) => x.uniqueClicks),
            },
          ]}
        />
        {canReports && (
          <Link to="/reports/campaigns" style={{ fontSize: 13 }}>
            Campaign reports
          </Link>
        )}
      </Col>
      <Col xs={24} xl={12}>
        <DailyChart
          title="Contact growth"
          days={a.days.map((x) => x.date)}
          series={[
            {
              key: 'added',
              label: 'Added',
              color: SERIES_COLORS.volume,
              kind: 'bar',
              values: a.days.map((x) => x.added),
            },
            {
              key: 'unsubscribed',
              label: 'Unsubscribed',
              color: SERIES_COLORS.second,
              kind: 'line',
              values: a.days.map((x) => x.unsubscribed),
            },
          ]}
        />
        {canReports && (
          <Link to="/reports/contacts" style={{ fontSize: 13 }}>
            Contact reports
          </Link>
        )}
      </Col>
    </Row>
  );

  return (
    <>
      {header}
      {setup.data && <PublicLinksWarning setup={setup.data} />}
      {setup.data && a && <GettingStarted setup={setup.data} audience={a} />}
      {figures}
      {charts}
      <Row gutter={[16, 16]}>
        {canCampaigns && (
          <Col xs={24} xl={canFigures ? 12 : 24}>
            {campaigns.error && !campaigns.data ? (
              <ErrorState error={campaigns.error} onRetry={campaigns.reload} compact />
            ) : campaigns.data ? (
              <CampaignTabs data={campaigns.data} />
            ) : (
              <Skeleton active />
            )}
          </Col>
        )}
        {canFigures && (
          <Col xs={24} xl={12}>
            <Flex vertical gap={16}>
              {a?.recent && <RecentContacts items={a.recent} canOpen={canContacts} />}
              <UsageCard
                contacts={a?.summary.total ?? null}
                sentThisMonth={d?.sentThisMonth ?? null}
                monthStart={d?.monthStart ?? null}
              />
            </Flex>
          </Col>
        )}
      </Row>
    </>
  );
}
