/**
 * Replies: answers to campaign emails, found in the senders' mailboxes (the bounce mailboxes, read every
 * 5 minutes). A list with filters and a reading pane; on small screens the reply opens in a drawer. The
 * reply's HTML is shown in a sandboxed frame (no scripts) with remote images blocked until asked.
 */
import {
  InboxOutlined,
  MailOutlined,
  PaperClipOutlined,
  RobotOutlined,
  SearchOutlined,
  UserOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Badge,
  Button,
  Card,
  Col,
  Drawer,
  Empty,
  Flex,
  Grid,
  Input,
  List,
  Row,
  Segmented,
  Select,
  Skeleton,
  Space,
  Switch,
  Tag,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  fileSize,
  framedHtml,
  hasRemoteImages,
  replyApi,
  type ReplyDetail,
  type ReplyRow,
} from './replyApi';

const PAGE = 25;

function sender(r: ReplyRow) {
  return r.fromName ? `${r.fromName} <${r.fromEmail}>` : r.fromEmail;
}

/** One reply, to read: who, what it answers, its text or HTML, and attachment names. */
function Reader({ id, onChanged }: { id: string; onChanged: (row: ReplyRow) => void }) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const detail = useApiQuery(`reply:${id}`, (s) => replyApi.get(id, s));
  const [view, setView] = useState<'html' | 'text'>('html');
  const [images, setImages] = useState(false);

  // opening an unread reply marks it read
  useEffect(() => {
    setImages(false);
    const d = detail.data;
    if (!d || d.reply.id !== id || d.reply.read) return;
    replyApi
      .markRead(id)
      .then((r) => onChanged(r.data))
      .catch(() => undefined);
  }, [detail.data, id, onChanged]);

  if (detail.error && !detail.data)
    return <ErrorState error={detail.error} onRetry={detail.reload} />;
  const d: ReplyDetail | undefined = detail.data?.reply.id === id ? detail.data : undefined;
  if (!d) return <Skeleton active paragraph={{ rows: 8 }} />;
  const r = d.reply;
  const showHtml = view === 'html' && !!d.html;

  const markUnread = async () => {
    try {
      const res = await replyApi.markUnread(id);
      onChanged(res.data);
      toast.success('Marked as unread.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'It could not be marked unread.');
    }
  };

  const subject = r.subject ?? '(no subject)';
  const mailto = `mailto:${encodeURIComponent(r.fromEmail)}?subject=${encodeURIComponent(
    /^re:/i.test(subject) ? subject : `Re: ${subject}`,
  )}`;

  return (
    <Flex vertical gap={12}>
      <Flex justify="space-between" align="flex-start" gap={12} wrap>
        <div style={{ minWidth: 0 }}>
          <Typography.Title level={5} style={{ margin: 0 }}>
            {subject}
          </Typography.Title>
          <Typography.Text>{sender(r)}</Typography.Text>
          <br />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {formatDateTime(r.receivedAt)} · to {d.mailboxAddress}
          </Typography.Text>
        </div>
        <Space wrap>
          <Button icon={<MailOutlined />} href={mailto}>
            Reply
          </Button>
          <Button onClick={() => void markUnread()}>Mark unread</Button>
        </Space>
      </Flex>

      <Flex gap={6} wrap align="center">
        <Tag>
          Answer to{' '}
          {hasPermission('campaign.campaign.view') ? (
            <Link to={`/campaigns/${encodeURIComponent(r.campaignId)}`}>{r.campaignName}</Link>
          ) : (
            r.campaignName
          )}
        </Tag>
        {r.autoReply && (
          <Tag icon={<RobotOutlined />} color="default">
            Automatic reply
          </Tag>
        )}
        {d.matchedBy === 'ADDRESS' && (
          <Tooltip title="It did not name the email it answers, so it was matched to the last campaign email sent to this address.">
            <Tag color="warning">Matched by address</Tag>
          </Tooltip>
        )}
        {hasPermission('audience.contact.view') && (
          <Link to={`/contacts/${encodeURIComponent(r.contactId)}`}>
            <Button size="small" type="link" icon={<UserOutlined />}>
              Contact
            </Button>
          </Link>
        )}
      </Flex>

      {d.tooLarge && (
        <Alert
          type="info"
          showIcon
          message="This reply is too large to show here."
          description={`Open it in the ${d.mailboxAddress} mailbox to read it and its attachments.`}
        />
      )}

      {!d.tooLarge && (
        <>
          <Flex justify="space-between" align="center" gap={8} wrap>
            {d.html && d.text ? (
              <Segmented<'html' | 'text'>
                size="small"
                aria-label="Show as"
                value={view}
                onChange={setView}
                options={[
                  { value: 'html', label: 'Formatted' },
                  { value: 'text', label: 'Plain text' },
                ]}
              />
            ) : (
              <span />
            )}
            {showHtml && hasRemoteImages(d.html) && !images && (
              <Button size="small" onClick={() => setImages(true)}>
                Show images
              </Button>
            )}
          </Flex>
          {showHtml && d.html ? (
            <iframe
              title={`Reply from ${r.fromEmail}`}
              sandbox="allow-popups allow-popups-to-escape-sandbox"
              referrerPolicy="no-referrer"
              srcDoc={framedHtml(d.html, images)}
              style={{
                width: '100%',
                height: 460,
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: token.borderRadius,
                background: '#fff',
              }}
            />
          ) : (
            <Typography.Paragraph
              style={{
                whiteSpace: 'pre-wrap',
                overflowWrap: 'anywhere',
                margin: 0,
                padding: 12,
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: token.borderRadius,
                maxHeight: 460,
                overflow: 'auto',
              }}
            >
              {d.text || 'This reply has no text.'}
            </Typography.Paragraph>
          )}
        </>
      )}

      {d.attachments.length > 0 && (
        <div>
          <Typography.Text strong>
            <PaperClipOutlined /> {d.attachments.length}{' '}
            {d.attachments.length === 1 ? 'attachment' : 'attachments'}
          </Typography.Text>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            Files are not copied into MailPilot. Open the reply in the {d.mailboxAddress} mailbox to
            download them.
          </Typography.Text>
          <Flex gap={6} wrap style={{ marginTop: 6 }}>
            {d.attachments.map((a, i) => (
              <Tag key={`${a.name}-${i}`} icon={<PaperClipOutlined />}>
                {a.name} {a.size >= 0 && <span style={{ opacity: 0.7 }}>{fileSize(a.size)}</span>}
              </Tag>
            ))}
          </Flex>
        </div>
      )}

      {d.answeredSubject && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          Answers “{d.answeredSubject}”
          {d.answeredAt ? `, sent ${formatDateTime(d.answeredAt)}` : ''}.
        </Typography.Text>
      )}
    </Flex>
  );
}

export function RepliesPage() {
  const { token } = theme.useToken();
  const screens = Grid.useBreakpoint();
  const wide = !!screens.lg;
  const [params, setParams] = useSearchParams();
  const campaignId = params.get('campaignId') ?? undefined;
  const mailboxId = params.get('mailboxId') ?? undefined;
  const [search, setSearch] = useState('');
  const [show, setShow] = useState<'all' | 'unread'>('all');
  const [auto, setAuto] = useState(false);
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const [changed, setChanged] = useState<Record<string, ReplyRow>>({});
  const debounced = useDebouncedValue(search, 300);

  const filters = useApiQuery('reply-filters', (s) => replyApi.filters(s));
  const summary = useApiQuery(`reply-summary:${JSON.stringify(changed)}`, (s) =>
    replyApi.summary(s),
  );
  const key = JSON.stringify({ campaignId, mailboxId, debounced, show, auto, page });
  const list = useApiQuery(`replies:${key}`, (s) =>
    replyApi.list(
      {
        page,
        size: PAGE,
        search: debounced.trim(),
        campaignId,
        mailboxId,
        unread: show === 'unread',
        auto,
      },
      s,
    ),
  );

  const rows = useMemo(
    () => (list.data ?? []).map((r) => changed[r.id] ?? r),
    [list.data, changed],
  );
  const onChanged = useMemo(
    () => (row: ReplyRow) => setChanged((c) => ({ ...c, [row.id]: row })),
    [],
  );

  const setFilter = (name: 'campaignId' | 'mailboxId', value: string | undefined) => {
    const next = new URLSearchParams(params);
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next, { replace: true });
    setPage(0);
  };

  const unread = summary.data?.unread ?? 0;
  const noMailboxes = filters.data && filters.data.mailboxes.length === 0;

  const listCard = (
    <Card styles={{ body: { padding: 0 } }}>
      <Flex vertical gap={8} style={{ padding: 12, borderBottom: `1px solid ${token.colorSplit}` }}>
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search sender, subject, text or campaign"
          aria-label="Search replies"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
        />
        <Flex gap={8} wrap align="center">
          <Segmented<'all' | 'unread'>
            size="small"
            aria-label="Show"
            value={show}
            onChange={(v) => {
              setShow(v);
              setPage(0);
            }}
            options={[
              { value: 'all', label: 'All' },
              { value: 'unread', label: `Unread${unread ? ` (${unread})` : ''}` },
            ]}
          />
          <Select
            size="small"
            allowClear
            placeholder="All campaigns"
            aria-label="Campaign"
            value={campaignId}
            onChange={(v?: string) => setFilter('campaignId', v)}
            style={{ minWidth: 160, flex: 1 }}
            options={(filters.data?.campaigns ?? []).map((c) => ({
              value: c.id,
              label: `${c.name} (${c.replies})`,
            }))}
            showSearch
            optionFilterProp="label"
          />
          {(filters.data?.mailboxes.length ?? 0) > 1 && (
            <Select
              size="small"
              allowClear
              placeholder="All mailboxes"
              aria-label="Mailbox"
              value={mailboxId}
              onChange={(v?: string) => setFilter('mailboxId', v)}
              style={{ minWidth: 140 }}
              options={(filters.data?.mailboxes ?? []).map((m) => ({
                value: m.id,
                label: m.name,
              }))}
            />
          )}
        </Flex>
        <Flex gap={6} align="center">
          <Switch
            size="small"
            checked={auto}
            onChange={(v) => {
              setAuto(v);
              setPage(0);
            }}
            aria-label="Show automatic replies"
          />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            Show automatic replies (out of office)
          </Typography.Text>
        </Flex>
      </Flex>
      {list.error && !list.data ? (
        <div style={{ padding: 16 }}>
          <ErrorState error={list.error} onRetry={list.reload} />
        </div>
      ) : (
        <List<ReplyRow>
          loading={list.isLoading}
          dataSource={rows}
          locale={{
            emptyText: (
              <EmptyState
                title={
                  debounced || campaignId || show === 'unread'
                    ? 'No replies match.'
                    : 'No replies yet.'
                }
              >
                <Typography.Text type="secondary">
                  Replies appear here within 5 minutes of arriving in a sender’s mailbox.
                </Typography.Text>
              </EmptyState>
            ),
          }}
          pagination={
            (list.meta?.totalElements ?? 0) > PAGE
              ? {
                  current: page + 1,
                  pageSize: PAGE,
                  total: list.meta?.totalElements ?? 0,
                  size: 'small',
                  align: 'center',
                  onChange: (p) => setPage(p - 1),
                }
              : false
          }
          renderItem={(r) => {
            const selected = r.id === open;
            return (
              <List.Item
                key={r.id}
                onClick={() => setOpen(r.id)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    setOpen(r.id);
                  }
                }}
                tabIndex={0}
                role="button"
                aria-current={selected ? 'true' : undefined}
                aria-label={`${r.read ? '' : 'Unread. '}Reply from ${sender(r)}: ${r.subject ?? ''}`}
                style={{
                  cursor: 'pointer',
                  padding: '10px 12px',
                  background: selected ? token.colorPrimaryBg : undefined,
                  borderInlineStart: `3px solid ${r.read ? 'transparent' : token.colorPrimary}`,
                }}
              >
                <Flex vertical gap={2} style={{ minWidth: 0, width: '100%' }}>
                  <Flex justify="space-between" gap={8}>
                    <Typography.Text strong={!r.read} ellipsis style={{ minWidth: 0 }}>
                      {r.fromName || r.fromEmail}
                    </Typography.Text>
                    <Typography.Text
                      type="secondary"
                      style={{ fontSize: 12, whiteSpace: 'nowrap' }}
                      className="tabular"
                    >
                      {formatDateTime(r.receivedAt)}
                    </Typography.Text>
                  </Flex>
                  <Typography.Text strong={!r.read} ellipsis style={{ fontSize: 13 }}>
                    {r.hasAttachments && <PaperClipOutlined style={{ marginInlineEnd: 4 }} />}
                    {r.subject || '(no subject)'}
                  </Typography.Text>
                  <Typography.Text type="secondary" ellipsis style={{ fontSize: 12 }}>
                    {r.snippet || ' '}
                  </Typography.Text>
                  <Flex gap={4} wrap>
                    <Tag style={{ fontSize: 11, marginInlineEnd: 0 }}>{r.campaignName}</Tag>
                    {r.autoReply && (
                      <Tag icon={<RobotOutlined />} style={{ fontSize: 11, marginInlineEnd: 0 }}>
                        Automatic
                      </Tag>
                    )}
                  </Flex>
                </Flex>
              </List.Item>
            );
          }}
        />
      )}
    </Card>
  );

  const reader = open ? (
    <Reader id={open} onChanged={onChanged} />
  ) : (
    <Empty
      image={<InboxOutlined style={{ fontSize: 40, color: token.colorTextQuaternary }} />}
      description="Choose a reply to read it."
    />
  );

  return (
    <>
      <PageHeader
        title="Replies"
        subtitle="Answers to your campaign emails, from the senders’ mailboxes. MailPilot only reads them: nothing in the mailbox is marked, moved or deleted."
        tags={unread > 0 ? <Badge count={unread} title={`${unread} unread`} /> : undefined}
      />
      {noMailboxes && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          message="Replies are read from the senders’ mailboxes."
          description={
            <>
              Add each From address’s mailbox (its IMAP settings) under{' '}
              <Link to="/deliverability/bounces">Deliverability → Bounces</Link>. The same mailbox
              is read for bounces and for replies.
            </>
          }
        />
      )}
      {wide ? (
        <Row gutter={16} align="top">
          <Col lg={10} xl={9}>
            {listCard}
          </Col>
          <Col lg={14} xl={15}>
            <Card style={{ position: 'sticky', top: 16 }}>{reader}</Card>
          </Col>
        </Row>
      ) : (
        <>
          {listCard}
          <Drawer
            open={!!open}
            onClose={() => setOpen(null)}
            size="large"
            title="Reply"
            destroyOnHidden
          >
            {open && <Reader id={open} onChanged={onChanged} />}
          </Drawer>
        </>
      )}
    </>
  );
}
