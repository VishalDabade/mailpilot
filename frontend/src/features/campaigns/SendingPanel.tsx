/** A sent campaign: live progress and the sending log (D-04). */
import {
  CaretRightOutlined,
  PauseOutlined,
  ReloadOutlined,
  SearchOutlined,
  StopOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Flex,
  Input,
  Modal,
  Progress,
  Segmented,
  Space,
  Statistic,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDateTime } from '@/shared/ui/format';
import { useToast } from '@/shared/ui/toast';
import { campaignsApi, type Campaign } from './campaignApi';
import { EngagementSection } from './EngagementSection';
import {
  MESSAGE_STATUS_LABELS,
  sendingApi,
  type MessageStatus,
  type SentMessage,
} from './sendingApi';

const LOG_SIZE = 20;
const POLL_MS = 3000;

const STATUS_COLORS: Record<MessageStatus, string> = {
  QUEUED: 'default',
  SENDING: 'processing',
  SENT: 'success',
  DEFERRED: 'warning',
  FAILED: 'error',
  BOUNCED: 'error',
  COMPLAINED: 'error',
  CANCELLED: 'default',
};

/** Whether the campaign is still being sent (so the page keeps looking). */
function inProgress(c: Campaign): boolean {
  return c.status === 'PROCESSING' || c.status === 'SENDING' || c.status === 'PAUSED';
}

const TITLES: Partial<Record<Campaign['status'], string>> = {
  PROCESSING: 'Sending',
  SENDING: 'Sending',
  PAUSED: 'Paused',
  SENT: 'Sent',
  CANCELLED: 'Cancelled',
  FAILED: 'Not sent',
};

/**
 * @param canControl may pause, resume and cancel
 * @param onChanged the campaign after pausing, resuming or cancelling
 */
export function SendingPanel({
  c,
  onTick,
  canControl,
  onChanged,
}: {
  c: Campaign;
  onTick: () => void;
  canControl: boolean;
  onChanged: (next: Campaign) => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [modal, modalHolder] = Modal.useModal();
  const [tick, setTick] = useState(0);
  const [busy, setBusy] = useState(false);
  const live = inProgress(c);

  const act = async (work: () => Promise<{ data: Campaign }>, done: string) => {
    setBusy(true);
    try {
      const r = await work();
      onChanged(r.data);
      toast.success(done);
      setTick((t) => t + 1);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work. Try again.');
    } finally {
      setBusy(false);
    }
  };
  const cancel = () =>
    void modal.confirm({
      title: `Cancel sending ${c.name}?`,
      content:
        'Emails not sent yet are not sent. Emails already sent stay sent. This cannot be undone; to send the rest, duplicate the campaign.',
      okText: 'Cancel sending',
      okButtonProps: { danger: true },
      cancelText: 'Keep sending',
      onOk: () => act(() => campaignsApi.cancel(c.id), `${c.name} is cancelled.`),
    });
  const summary = useApiQuery(`campaign-send:${c.id}:${tick}`, (s) => sendingApi.summary(c.id, s));
  const [status, setStatus] = useState<MessageStatus | 'ALL'>('ALL');
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  const log = useApiQuery(`campaign-log:${c.id}:${status}:${q}:${page}:${tick}`, (s) =>
    sendingApi.log(
      c.id,
      {
        page,
        size: LOG_SIZE,
        status: status === 'ALL' ? undefined : status,
        search: q || undefined,
      },
      s,
    ),
  );

  // while sending: look again every few seconds
  useEffect(() => {
    if (!live) return undefined;
    const timer = window.setInterval(() => {
      setTick((t) => t + 1);
      onTick();
    }, POLL_MS);
    return () => window.clearInterval(timer);
  }, [live, onTick]);

  const s = summary.data;
  const total = s?.total ?? c.sending?.total ?? 0;
  const done = s
    ? s.sent + s.failed + s.bounced + s.complained
    : (c.sending?.sent ?? 0) + (c.sending?.failed ?? 0);
  const percent = total > 0 ? Math.round((done / total) * 100) : c.status === 'SENT' ? 100 : 0;
  const reason = s?.failureReason ?? c.sending?.failureReason;

  return (
    <Card
      title={TITLES[c.status] ?? 'Sending'}
      style={{ marginBottom: 16 }}
      extra={
        <Space>
          {canControl && (c.status === 'PROCESSING' || c.status === 'SENDING') && (
            <Button
              size="small"
              icon={<PauseOutlined />}
              loading={busy}
              onClick={() => void act(() => campaignsApi.pause(c.id), `${c.name} is paused.`)}
            >
              Pause
            </Button>
          )}
          {canControl && c.status === 'PAUSED' && (
            <Button
              size="small"
              type="primary"
              icon={<CaretRightOutlined />}
              loading={busy}
              onClick={() =>
                void act(() => campaignsApi.resume(c.id), `${c.name} goes on sending.`)
              }
            >
              Resume
            </Button>
          )}
          {canControl && live && (
            <Button size="small" danger icon={<StopOutlined />} disabled={busy} onClick={cancel}>
              Cancel sending
            </Button>
          )}
          <Tooltip title="Refresh">
            <Button
              size="small"
              aria-label="Refresh sending"
              icon={<ReloadOutlined />}
              onClick={() => {
                setTick((t) => t + 1);
                onTick();
              }}
            />
          </Tooltip>
        </Space>
      }
    >
      {modalHolder}
      {c.status === 'PAUSED' && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 12 }}
          title="Sending is paused"
          description="Emails not sent yet wait. Resume to send them, or cancel sending."
        />
      )}
      {c.status === 'PROCESSING' && !s && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 12 }}
          title="Getting ready"
          description="MailPilot is collecting the recipients and the email. Sending starts in a moment."
        />
      )}
      {reason && (
        <Alert
          type={c.status === 'FAILED' ? 'error' : 'warning'}
          showIcon
          style={{ marginBottom: 12 }}
          title={
            c.status === 'FAILED' ? 'The campaign could not be sent' : 'Some emails were not sent'
          }
          description={reason}
        />
      )}
      <Progress
        percent={percent}
        status={
          c.status === 'FAILED'
            ? 'exception'
            : c.status === 'PAUSED' || c.status === 'CANCELLED'
              ? 'normal'
              : live
                ? 'active'
                : 'success'
        }
        aria-label="Sending progress"
      />
      <Typography.Text type="secondary" className="tabular" style={{ fontSize: 13 }}>
        {done.toLocaleString()} of {total.toLocaleString()} handled
        {s?.startedAt ? ` · started ${formatDateTime(s.startedAt)}` : ''}
        {s?.finishedAt ? ` · finished ${formatDateTime(s.finishedAt)}` : ''}
        {s?.providerName ? ` · through ${s.providerName}` : ''}
      </Typography.Text>
      {s && (
        <Flex gap={32} wrap style={{ margin: '16px 0' }}>
          <Statistic title="Sent" value={s.sent} />
          <Statistic title="Waiting" value={s.queued} />
          <Statistic title="Trying again" value={s.deferred} />
          <Statistic title="Failed" value={s.failed} />
          <Statistic title="Bounced" value={s.bounced} />
          {s.complained > 0 && <Statistic title="Marked as spam" value={s.complained} />}
          {s.cancelled > 0 && <Statistic title="Not sent" value={s.cancelled} />}
        </Flex>
      )}
      <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
        Sent means your email provider accepted the email. Bounces that the receiving server reports
        later, and spam complaints, are added as they are read from your bounce mailboxes.
      </Typography.Paragraph>
      {s && s.sent + s.complained > 0 && <EngagementSection campaignId={c.id} refresh={tick} />}

      <Flex justify="space-between" align="center" style={{ marginTop: 8 }}>
        <Typography.Title level={5} style={{ margin: 0 }}>
          Sending log
        </Typography.Title>
        {hasPermission('analytics.report.view') && s && s.sent + s.complained > 0 && (
          <Link to={`/reports/campaigns/${c.id}`}>Each recipient: opens, clicks and links</Link>
        )}
      </Flex>
      <Flex gap={12} wrap align="center" style={{ marginBottom: 12 }}>
        <Segmented<MessageStatus | 'ALL'>
          aria-label="Show"
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={[
            { value: 'ALL', label: 'All' },
            { value: 'SENT', label: 'Sent' },
            { value: 'DEFERRED', label: 'Trying again' },
            { value: 'FAILED', label: 'Failed' },
            { value: 'BOUNCED', label: 'Bounced' },
            { value: 'COMPLAINED', label: 'Marked as spam' },
          ]}
        />
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search address"
          aria-label="Search address"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
          style={{ width: 240 }}
        />
      </Flex>
      <Table<SentMessage>
        rowKey="id"
        size="small"
        dataSource={log.data ?? []}
        loading={log.isLoading}
        scroll={{ x: 'max-content' }}
        pagination={{
          current: page + 1,
          pageSize: LOG_SIZE,
          total: log.meta?.totalElements ?? 0,
          showSizeChanger: false,
          onChange: (p) => setPage(p - 1),
        }}
        columns={[
          { title: 'Recipient', dataIndex: 'email', key: 'email' },
          {
            title: 'Status',
            key: 'status',
            render: (_: unknown, m) => (
              <Tag color={STATUS_COLORS[m.status]} style={{ marginInlineEnd: 0 }}>
                {MESSAGE_STATUS_LABELS[m.status]}
              </Tag>
            ),
          },
          {
            title: 'When',
            key: 'when',
            render: (_: unknown, m) => (
              <span className="tabular">
                {m.status === 'DEFERRED' && m.nextAttemptAt
                  ? `Next try ${formatDateTime(m.nextAttemptAt)}`
                  : formatDateTime(m.sentAt ?? m.updatedAt)}
              </span>
            ),
          },
          {
            title: 'Opened',
            key: 'opened',
            align: 'right',
            render: (_: unknown, m) =>
              m.openedAt ? (
                <Tooltip title={`First opened ${formatDateTime(m.openedAt)}`}>
                  <span className="tabular">{m.opens > 0 ? `${m.opens}×` : 'Yes'}</span>
                </Tooltip>
              ) : (
                <Typography.Text type="secondary">–</Typography.Text>
              ),
          },
          {
            title: 'Clicked',
            key: 'clicked',
            align: 'right',
            render: (_: unknown, m) =>
              m.clickedAt ? (
                <Tooltip title={`First clicked ${formatDateTime(m.clickedAt)}`}>
                  <span className="tabular">{m.clicks}×</span>
                </Tooltip>
              ) : (
                <Typography.Text type="secondary">–</Typography.Text>
              ),
          },
          {
            title: 'Tries',
            dataIndex: 'attempts',
            key: 'attempts',
            align: 'right',
          },
          {
            title: 'Details',
            key: 'details',
            render: (_: unknown, m) => (
              <Typography.Text
                type={m.lastError ? 'danger' : 'secondary'}
                style={{ fontSize: 13, maxWidth: 420, display: 'inline-block' }}
              >
                {m.lastError ?? m.reply ?? ''}
              </Typography.Text>
            ),
          },
        ]}
      />
    </Card>
  );
}
