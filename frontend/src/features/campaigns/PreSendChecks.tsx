/** "Before you send" (D-05): what to fix and what is worth a look, checked by MailPilot's server. */
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  ExclamationCircleOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
} from '@ant-design/icons';
import { Alert, Button, Card, Flex, Spin, Typography, theme } from 'antd';
import {
  GROUP_LABELS,
  type CheckGroup,
  type CheckItem,
  type CheckLevel,
  type CheckReport,
} from './preSendApi';

export interface CheckState {
  running: boolean;
  report: CheckReport | null;
  error: string | null;
}

const ORDER: CheckGroup[] = ['SUBJECT', 'SENDER', 'CONTENT', 'LINKS', 'IMAGES', 'SPAM'];

function LevelIcon({ level }: { level: CheckLevel }) {
  const { token } = theme.useToken();
  const style = { marginTop: 4 };
  if (level === 'FAIL')
    return (
      <CloseCircleOutlined aria-label="To fix" style={{ ...style, color: token.colorError }} />
    );
  if (level === 'WARN')
    return (
      <ExclamationCircleOutlined
        aria-label="Worth a look"
        style={{ ...style, color: token.colorWarning }}
      />
    );
  return <CheckCircleOutlined aria-label="Fine" style={{ ...style, color: token.colorSuccess }} />;
}

function Row({ item }: { item: CheckItem }) {
  return (
    <Flex gap={8} align="flex-start" role="listitem">
      <LevelIcon level={item.level} />
      <div style={{ minWidth: 0 }}>
        <Typography.Text strong={item.level !== 'OK'}>{item.title}</Typography.Text>
        {item.detail && (
          <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 13 }}>
            {item.detail}
          </Typography.Paragraph>
        )}
      </div>
    </Flex>
  );
}

function Summary({ report }: { report: CheckReport }) {
  const things = (n: number, one: string, many: string) => (n === 1 ? one : `${n} ${many}`);
  if (report.verdict === 'BLOCKED')
    return (
      <Alert
        type="error"
        showIcon
        title={`${things(report.failures, 'One problem', 'problems')} to fix before sending`}
        description={
          report.warnings > 0
            ? `And ${things(report.warnings, 'one thing', 'things')} worth a look.`
            : undefined
        }
      />
    );
  if (report.verdict === 'WARNINGS')
    return (
      <Alert
        type="warning"
        showIcon
        title={`Ready to send, with ${things(report.warnings, 'one thing', 'things')} worth a look`}
      />
    );
  return <Alert type="success" showIcon title="Ready to send: nothing to fix" />;
}

export function PreSendChecks({
  state,
  complete,
  onRun,
}: {
  state: CheckState;
  /** All five sections are done (the checks need the subject, sender and email). */
  complete: boolean;
  onRun: () => void;
}) {
  const { token } = theme.useToken();
  const { report, running, error } = state;
  return (
    <Card
      style={{ marginTop: 16 }}
      title={
        <Flex gap={8} align="center">
          <SafetyCertificateOutlined />
          Before you send
        </Flex>
      }
      extra={
        complete && (
          <Button size="small" icon={<ReloadOutlined />} loading={running} onClick={onRun}>
            {report || error ? 'Check again' : 'Check now'}
          </Button>
        )
      }
    >
      {!complete ? (
        <Typography.Text type="secondary">
          Once all five sections are done, MailPilot checks the subject, the sender, every link and
          image, and the signs spam filters look for.
        </Typography.Text>
      ) : (
        <Spin spinning={running} description="Opening every link and image…">
          <Flex vertical gap={14}>
            {error && (
              <Alert
                type="warning"
                showIcon
                title="The checks could not run"
                description={`${error} You can still send: the unsubscribe link and the content are checked when it goes.`}
              />
            )}
            {report && <Summary report={report} />}
            {report &&
              ORDER.map((g) => {
                const items = report.items.filter((i) => i.group === g);
                if (items.length === 0) return null;
                return (
                  <section key={g} aria-label={GROUP_LABELS[g]}>
                    <Typography.Text
                      type="secondary"
                      style={{
                        display: 'block',
                        fontSize: 12,
                        textTransform: 'uppercase',
                        letterSpacing: 0.4,
                        marginBottom: 6,
                      }}
                    >
                      {GROUP_LABELS[g]}
                    </Typography.Text>
                    <Flex vertical gap={8} role="list" aria-label={GROUP_LABELS[g]}>
                      {items.map((i) => (
                        <Row key={`${i.level}:${i.title}`} item={i} />
                      ))}
                    </Flex>
                  </section>
                );
              })}
            {report && (
              <Typography.Text style={{ fontSize: 12, color: token.colorTextTertiary }}>
                Checked at{' '}
                {new Date(report.checkedAt).toLocaleTimeString([], {
                  hour: '2-digit',
                  minute: '2-digit',
                })}
                {report.linksChecked > 0
                  ? ` · ${report.linksChecked} web ${report.linksChecked === 1 ? 'address' : 'addresses'} opened`
                  : ''}
                . Checks run again when you change the email, subject or sender.
              </Typography.Text>
            )}
            {!report && !error && !running && (
              <Typography.Text type="secondary">Not checked yet.</Typography.Text>
            )}
          </Flex>
        </Spin>
      )}
    </Card>
  );
}
