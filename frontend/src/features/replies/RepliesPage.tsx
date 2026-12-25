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
  RollbackOutlined,
  TeamOutlined,
  UserOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Badge,
  Button,
  Card,
  Drawer,
  Empty,
  Flex,
  Grid,
  Segmented,
  Skeleton,
  Space,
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
import { AnswerList, MoveReplyDialog } from './ReplyActions';
import {
  FolderPane,
  MailboxPicker,
  MessageList,
  type MailFolder,
  type Show,
  type Tab,
} from './ReplyPanes';
import { OriginalEmail, SentList, SentReader } from './SentPanes';
import { ReplyComposer, type ReplyMode } from './ReplyComposer';
import {
  fileSize,
  framedHtml,
  hasRemoteImages,
  REPLY_SEND,
  repliesChanged,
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
  const [answering, setAnswering] = useState<ReplyMode | null>(null);
  const [moving, setMoving] = useState(false);

  // opening an unread reply marks it read
  useEffect(() => setAnswering(null), [id]);

  useEffect(() => {
    setImages(false);
    const d = detail.data;
    if (!d || d.reply.id !== id || d.reply.read) return;
    replyApi
      .markRead(id)
      .then((r) => {
        onChanged(r.data);
        repliesChanged();
      })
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
      repliesChanged();
      toast.success('Marked as unread.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'It could not be marked unread.');
    }
  };

  const changed = (next: ReplyDetail) => {
    onChanged(next.reply);
    detail.reload();
  };
  const canAnswer = hasPermission(REPLY_SEND);
  const others = d.replyAll.to.length + d.replyAll.cc.length > 1;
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
            {formatDateTime(r.receivedAt)} · to {d.to.length ? d.to.join('; ') : d.mailboxAddress}
            {d.cc.length > 0 && ` · Cc ${d.cc.join('; ')}`}
          </Typography.Text>
        </div>
        <Space wrap>
          {canAnswer ? (
            <>
              <Button
                type="primary"
                icon={<RollbackOutlined />}
                aria-label="Reply"
                onClick={() => setAnswering('reply')}
                disabled={answering === 'reply'}
              >
                Reply
              </Button>
              <Tooltip title={others ? undefined : 'Nobody else was on this email'}>
                <Button
                  icon={<TeamOutlined />}
                  aria-label="Reply all"
                  onClick={() => setAnswering('replyAll')}
                  disabled={!others || answering === 'replyAll'}
                >
                  Reply all
                </Button>
              </Tooltip>
            </>
          ) : (
            <Button icon={<MailOutlined />} href={mailto}>
              Reply
            </Button>
          )}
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
        {d.matchedBy === 'SUBJECT' && (
          <Tooltip title="It did not name the email it answers, so it was matched to the campaign email sent to this address whose subject it answers.">
            <Tag>Matched by subject</Tag>
          </Tooltip>
        )}
        {d.matchedBy === 'ADDRESS' && (
          <Tooltip title="It did not name the email it answers, so it was matched to the last campaign email sent to this address.">
            <Tag color="warning">Matched by address</Tag>
          </Tooltip>
        )}
        {d.matchedBy === 'MANUAL' && <Tag>Campaign chosen by hand</Tag>}
        <Button size="small" type="link" onClick={() => setMoving(true)}>
          Wrong campaign?
        </Button>
        {hasPermission('audience.contact.view') && (
          <Link to={`/contacts/${encodeURIComponent(r.contactId)}`}>
            <Button size="small" type="link" icon={<UserOutlined />}>
              Contact
            </Button>
          </Link>
        )}
      </Flex>

      {answering && (
        <ReplyComposer
          key={`${d.reply.id}:${answering}`}
          detail={d}
          mode={answering}
          onClose={() => setAnswering(null)}
          onSent={(next) => {
            setAnswering(null);
            changed(next);
          }}
        />
      )}

      {d.tooLarge && (
        <Alert
          type="info"
          showIcon
          title="A large reply (over 2 MB)"
          description={
            d.text || d.html
              ? `Its text is shown here; its attachments stay in the ${d.mailboxAddress} mailbox.`
              : `Its text could not be read. Open it in the ${d.mailboxAddress} mailbox.`
          }
        />
      )}

      {(!d.tooLarge || d.text || d.html) && (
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

      <OriginalEmail replyId={r.id} />

      {d.answeredSubject && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          Answers “{d.answeredSubject}”
          {d.answeredAt ? `, sent ${formatDateTime(d.answeredAt)}` : ''}.
        </Typography.Text>
      )}

      <AnswerList answers={d.answers} />
      <MoveReplyDialog
        detail={d}
        open={moving}
        onClose={() => setMoving(false)}
        onMoved={changed}
      />
    </Flex>
  );
}

export function RepliesPage() {
  const { token } = theme.useToken();
  const screens = Grid.useBreakpoint();
  const wide = !!screens.lg;
  const withFolders = !!screens.xl;
  const [params, setParams] = useSearchParams();
  const campaignId = params.get('campaignId') ?? undefined;
  const mailboxId = params.get('mailboxId') ?? undefined;
  const folder: MailFolder = params.get('folder') === 'sent' ? 'sent' : 'inbox';
  const [openSent, setOpenSent] = useState<string | null>(() =>
    params.get('folder') === 'sent' ? params.get('open') : null,
  );
  const [search, setSearch] = useState('');
  const [show, setShow] = useState<Show>('all');
  const [tab, setTab] = useState<Tab>('focused');
  const [page, setPage] = useState(0);
  // ?open= opens an email at once (from a contact's Emails tab)
  const [open, setOpen] = useState<string | null>(() =>
    params.get('folder') === 'sent' ? null : params.get('open'),
  );
  const [changed, setChanged] = useState<Record<string, ReplyRow>>({});
  const debounced = useDebouncedValue(search, 300);

  const filters = useApiQuery(`reply-filters:${JSON.stringify(changed)}`, (s) =>
    replyApi.filters(s),
  );
  const summary = useApiQuery(`reply-summary:${JSON.stringify(changed)}`, (s) =>
    replyApi.summary(s),
  );
  const key = JSON.stringify({ campaignId, mailboxId, debounced, show, tab, page });
  const list = useApiQuery(`replies:${key}`, (s) =>
    replyApi.list(
      {
        page,
        size: PAGE,
        search: debounced.trim(),
        campaignId,
        mailboxId,
        unread: show === 'unread',
        auto: tab === 'other',
        autoOnly: tab === 'other',
      },
      s,
    ),
  );

  // the Sent folder loads only while it is shown
  const sentList = useApiQuery(
    folder === 'sent' ? `replies-sent:${JSON.stringify({ mailboxId, debounced, page })}` : null,
    (s) => replyApi.sent({ page, size: PAGE, search: debounced.trim(), mailboxId }, s),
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

  const setFolder = (f: MailFolder) => {
    const next = new URLSearchParams(params);
    if (f === 'sent') next.set('folder', 'sent');
    else next.delete('folder');
    setParams(next, { replace: true });
    setPage(0);
  };
  /** A reply from a conversation in Sent: shown in the Inbox. */
  const openReply = (id: string) => {
    setFolder('inbox');
    setOpen(id);
  };

  const unread = summary.data?.unread ?? 0;
  const mailboxes = filters.data?.mailboxes;
  const noMailboxes = mailboxes && mailboxes.length === 0;
  const filtered = !!(debounced || campaignId || mailboxId || show === 'unread');

  const messageList = (
    <MessageList
      rows={rows}
      loading={list.isLoading}
      error={
        list.error && !list.data ? <ErrorState error={list.error} onRetry={list.reload} /> : null
      }
      empty={
        <EmptyState
          title={
            tab === 'other'
              ? 'No automatic replies.'
              : filtered
                ? 'No replies match.'
                : 'No replies yet.'
          }
        >
          <Typography.Text type="secondary">
            {tab === 'other'
              ? 'Out-of-office and other automatic answers are kept here, apart from people’s replies.'
              : 'Replies appear here within 5 minutes of arriving in a sender’s mailbox.'}
          </Typography.Text>
        </EmptyState>
      }
      open={open}
      onOpen={setOpen}
      search={search}
      onSearch={(v) => {
        setSearch(v);
        setPage(0);
      }}
      tab={tab}
      onTab={(t) => {
        setTab(t);
        setPage(0);
      }}
      other={filters.data?.automatic ?? 0}
      show={show}
      onShow={(v) => {
        setShow(v);
        setPage(0);
      }}
      unread={unread}
      campaigns={filters.data?.campaigns ?? []}
      campaignId={campaignId}
      onCampaign={(v) => setFilter('campaignId', v)}
      mailboxPicker={
        !withFolders && mailboxes && mailboxes.length > 0 ? (
          <MailboxPicker
            mailboxes={mailboxes}
            selected={mailboxId}
            onSelect={(v) => setFilter('mailboxId', v)}
          />
        ) : undefined
      }
      total={list.meta?.totalElements ?? 0}
      page={page}
      pageSize={PAGE}
      onPage={setPage}
    />
  );

  const picker =
    !withFolders && mailboxes && mailboxes.length > 0 ? (
      <MailboxPicker
        mailboxes={mailboxes}
        selected={mailboxId}
        onSelect={(v) => setFilter('mailboxId', v)}
      />
    ) : undefined;
  const sentPane = (
    <SentList
      rows={sentList.data ?? []}
      loading={sentList.isLoading}
      error={
        sentList.error && !sentList.data ? (
          <ErrorState error={sentList.error} onRetry={sentList.reload} />
        ) : null
      }
      empty={
        <EmptyState title={debounced || mailboxId ? 'No sent emails match.' : 'Nothing sent yet.'}>
          <Typography.Text type="secondary">
            Campaign emails sent to your contacts, and your answers to replies, appear here.
          </Typography.Text>
        </EmptyState>
      }
      open={openSent}
      onOpen={(row) =>
        row.kind === 'ANSWER' && row.replyId ? openReply(row.replyId) : setOpenSent(row.id)
      }
      search={search}
      onSearch={(v) => {
        setSearch(v);
        setPage(0);
      }}
      mailboxPicker={picker}
      total={sentList.meta?.totalElements ?? 0}
      page={page}
      pageSize={PAGE}
      onPage={setPage}
    />
  );
  const folderSwitch = !withFolders && (
    <Segmented<MailFolder>
      aria-label="Folder"
      value={folder}
      onChange={setFolder}
      options={[
        { value: 'inbox', label: 'Inbox' },
        { value: 'sent', label: 'Sent' },
      ]}
      style={{ marginBottom: 12 }}
    />
  );
  const sentReader = openSent ? (
    <SentReader id={openSent} onOpenReply={openReply} />
  ) : (
    <Flex vertical align="center" justify="center" style={{ height: '100%', minHeight: 320 }}>
      <Empty
        image={<InboxOutlined style={{ fontSize: 48, color: token.colorTextQuaternary }} />}
        description="Select an email to read"
      />
    </Flex>
  );

  const reader = open ? (
    <Reader id={open} onChanged={onChanged} />
  ) : (
    <Flex vertical align="center" justify="center" style={{ height: '100%', minHeight: 320 }}>
      <Empty
        image={<InboxOutlined style={{ fontSize: 48, color: token.colorTextQuaternary }} />}
        description="Select an item to read"
      />
    </Flex>
  );

  const pane = (extra?: React.CSSProperties): React.CSSProperties => ({
    minHeight: 0,
    overflowY: 'auto',
    ...extra,
  });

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
          title="Replies are read from the senders’ mailboxes."
          description={
            <>
              Add each From address’s mailbox (its IMAP settings) under{' '}
              <Link to="/deliverability/accounts?tab=bounces">
                Sending accounts → Bounces and complaints
              </Link>
              . The same mailbox is read for bounces and for replies.
            </>
          }
        />
      )}
      {folderSwitch}
      {wide ? (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: withFolders ? '240px 360px 1fr' : '340px 1fr',
            height: 'calc(var(--mp-vh, 100vh) - 210px)',
            minHeight: 520,
            background: token.colorBgContainer,
            border: `1px solid ${token.colorBorderSecondary}`,
            borderRadius: token.borderRadiusLG,
            overflow: 'hidden',
          }}
        >
          {withFolders && (
            <div
              style={pane({
                borderInlineEnd: `1px solid ${token.colorBorderSecondary}`,
                background: token.colorFillQuaternary,
              })}
            >
              <FolderPane
                mailboxes={mailboxes}
                selected={mailboxId}
                onSelect={(v) => setFilter('mailboxId', v)}
                folder={folder}
                onFolder={setFolder}
              />
            </div>
          )}
          <div
            style={{
              minHeight: 0,
              borderInlineEnd: `1px solid ${token.colorBorderSecondary}`,
            }}
          >
            {folder === 'sent' ? sentPane : messageList}
          </div>
          <div style={pane({ padding: 20 })}>{folder === 'sent' ? sentReader : reader}</div>
        </div>
      ) : (
        <>
          <Card styles={{ body: { padding: 0 } }}>
            {folder === 'sent' ? sentPane : messageList}
          </Card>
          <Drawer
            open={folder === 'inbox' && !!open}
            onClose={() => setOpen(null)}
            size="large"
            title="Reply"
            destroyOnHidden
          >
            {open && <Reader id={open} onChanged={onChanged} />}
          </Drawer>
          <Drawer
            open={folder === 'sent' && !!openSent}
            onClose={() => setOpenSent(null)}
            size="large"
            title="Sent email"
            destroyOnHidden
          >
            {openSent && <SentReader id={openSent} onOpenReply={openReply} />}
          </Drawer>
        </>
      )}
    </>
  );
}
