import { CheckCircleFilled } from '@ant-design/icons';
import { Alert, Button, Card, Flex, List, Progress, Tag, Typography, theme } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { TEMPLATE_PERMS, templatesApi } from '@/features/content/templateApi';
import { settingsApi } from '@/features/settings/api';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import type { AudienceOverview, DeliverySetup } from './dashboardApi';
import { HIDDEN_KEY, setupSteps, trackingUnreachable } from './setupSteps';

/**
 * Links MailPilot adds to emails that contacts cannot open: the unsubscribe link (always needed) and,
 * when tracking is on, the open and click links.
 */
export function PublicLinksWarning({ setup }: { setup: DeliverySetup }) {
  return (
    <>
      {!setup.unsubscribe.reachable && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title="Your contacts cannot open the unsubscribe link"
          description={
            <>
              Unsubscribe links start at{' '}
              <Typography.Text code>{setup.unsubscribe.baseUrl}</Typography.Text>, which only works
              on this computer. Before sending to real contacts, set{' '}
              <Typography.Text code>UNSUBSCRIBE_BASE_URL</Typography.Text> (or{' '}
              <Typography.Text code>APP_URL</Typography.Text>) to a public address that passes{' '}
              <Typography.Text code>/unsubscribe/</Typography.Text> to MailPilot.
            </>
          }
        />
      )}
      <TrackingWarning setup={setup} />
    </>
  );
}

/** Opens and clicks would not be counted: the tracking address cannot be reached by contacts. */
function TrackingWarning({ setup }: { setup: DeliverySetup }) {
  if (!trackingUnreachable(setup)) return null;
  return (
    <Alert
      type="warning"
      showIcon
      style={{ marginBottom: 16 }}
      title="Opens and clicks are not being counted"
      description={
        <>
          Tracking links start at <Typography.Text code>{setup.tracking.baseUrl}</Typography.Text>,
          which your contacts cannot reach. Emails are still delivered and their links still work.
          To count opens and clicks, set <Typography.Text code>TRACKING_BASE_URL</Typography.Text>{' '}
          to a public address that passes <Typography.Text code>/t/</Typography.Text> to MailPilot.
        </>
      }
    />
  );
}

/**
 * First-time setup (module.md section 30, T-05): each step ticked off from real data, linking to where it
 * is done. Optional steps are shown but not counted. Once every needed step is done it can be hidden.
 */
export function GettingStarted({
  setup,
  audience,
}: {
  setup: DeliverySetup;
  audience: AudienceOverview;
}) {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const [hidden, setHidden] = useState(() => localStorage.getItem(HIDDEN_KEY) === '1');
  const canCompany = hasPermission('settings.company.view');
  const canTemplates = hasPermission(TEMPLATE_PERMS.view);
  const company = useApiQuery(canCompany && !hidden ? 'setup:company' : null, (signal) =>
    settingsApi.company(signal),
  );
  const templates = useApiQuery(canTemplates && !hidden ? 'setup:templates' : null, (signal) =>
    templatesApi.list({ page: 0, size: 1, sort: 'updatedAt,desc' }, signal),
  );
  if (hidden) return null;
  if ((canCompany && company.isLoading) || (canTemplates && templates.isLoading)) return null;

  const steps = setupSteps({
    setup,
    audience,
    companySaved: canCompany && company.data ? company.data.updatedAt !== null : null,
    templates: canTemplates && templates.meta ? templates.meta.totalElements : null,
  });
  const needed = steps.filter((s) => !s.optional);
  const done = needed.filter((s) => s.done).length;
  const complete = done === needed.length;
  const hide = () => {
    localStorage.setItem(HIDDEN_KEY, '1');
    setHidden(true);
  };

  return (
    <Card
      size="small"
      title="Getting started"
      style={{ marginBottom: 16 }}
      extra={
        complete && (
          <Button size="small" onClick={hide}>
            Hide
          </Button>
        )
      }
    >
      <Flex align="center" gap={12} style={{ marginBottom: 8 }}>
        <Progress
          percent={Math.round((done * 100) / Math.max(1, needed.length))}
          showInfo={false}
          style={{ flex: 1, margin: 0 }}
          aria-label="Setup progress"
        />
        <Typography.Text type="secondary" className="tabular">
          {done} of {needed.length} done
        </Typography.Text>
      </Flex>
      {complete && (
        <Typography.Paragraph type="success" style={{ marginBottom: 8 }}>
          Everything you need is set up.
        </Typography.Paragraph>
      )}
      <List
        size="small"
        dataSource={steps}
        renderItem={(s, i) => (
          <List.Item key={s.key}>
            <Flex gap={12} align="start" style={{ width: '100%' }}>
              <span aria-hidden style={{ width: 22, textAlign: 'center', paddingTop: 1 }}>
                {s.done ? (
                  <CheckCircleFilled style={{ color: token.colorSuccess, fontSize: 16 }} />
                ) : (
                  <Typography.Text type="secondary">{i + 1}</Typography.Text>
                )}
              </span>
              <div style={{ flex: 1, minWidth: 0 }}>
                <Flex gap={8} align="center" wrap>
                  {hasPermission(s.permission) && !s.done ? (
                    <Link to={s.to}>{s.title}</Link>
                  ) : (
                    <Typography.Text delete={s.done} type={s.done ? 'secondary' : undefined}>
                      {s.title}
                    </Typography.Text>
                  )}
                  {s.optional && <Tag>Optional</Tag>}
                  {s.done && <span className="sr-only">(done)</span>}
                </Flex>
                {!s.done && (
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {s.detail}
                  </Typography.Text>
                )}
              </div>
            </Flex>
          </List.Item>
        )}
      />
    </Card>
  );
}
