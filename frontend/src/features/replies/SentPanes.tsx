/**
 * The Sent folder of the Replies page (campaign emails sent to contacts, and answers sent from MailPilot),
 * and the conversation: each campaign email as its contact got it, beside the replies it got.
 */
import {
  CommentOutlined,
  EyeOutlined,
  LinkOutlined,
  RollbackOutlined,
  SearchOutlined,
  SendOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { Button, Collapse, Flex, Input, Pagination, Skeleton, Tag, Typography, theme } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { dayGroup, when } from './mailDates';
import { framedHtml, replyApi, type ReplyRow, type SentDetail, type SentRow } from './replyApi';

/** Opened and clicked, as tags. */
function Engagement({
  openedAt,
  clickedAt,
}: {
  openedAt: string | null;
  clickedAt: string | null;
}) {
  return (
    <>
      {openedAt && (
        <Tag icon={<EyeOutlined />} color="blue" style={{ marginInlineEnd: 0 }}>
          Opened
        </Tag>
      )}
      {clickedAt && (
        <Tag icon={<LinkOutlined />} color="geekblue" style={{ marginInlineEnd: 0 }}>
          Clicked
        </Tag>
      )}
    </>
  );
}

function SentItem({
  r,
  selected,
  onOpen,
}: {
  r: SentRow;
  selected: boolean;
  onOpen: (r: SentRow) => void;
}) {
  const { token } = theme.useToken();
  return (
    <button
      type="button"
      onClick={() => onOpen(r)}
      aria-current={selected ? 'true' : undefined}
      aria-label={`${r.kind === 'ANSWER' ? 'Answer' : 'Email'} to ${r.toEmail}: ${r.subject}`}
      style={{
        display: 'block',
        width: '100%',
        textAlign: 'left',
        padding: '10px 16px',
        border: 'none',
        borderBottom: `1px solid ${token.colorSplit}`,
        borderInlineStart: `3px solid ${selected ? token.colorPrimary : 'transparent'}`,
        background: selected ? token.colorPrimaryBg : 'transparent',
        cursor: 'pointer',
        font: 'inherit',
        color: token.colorText,
      }}
    >
      <Flex justify="space-between" gap={8}>
        <Typography.Text ellipsis style={{ flex: 1, minWidth: 0 }}>
          To {r.toEmail}
        </Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {when(r.sentAt)}
        </Typography.Text>
      </Flex>
      <Typography.Text strong ellipsis style={{ display: 'block' }}>
        {r.subject || '(no subject)'}
      </Typography.Text>
      <Flex gap={4} wrap align="center" style={{ marginTop: 4 }}>
        {r.kind === 'ANSWER' ? (
          <Tag icon={<RollbackOutlined />} style={{ marginInlineEnd: 0 }}>
            Your answer
          </Tag>
        ) : (
          <Typography.Text type="secondary" ellipsis style={{ fontSize: 12, maxWidth: 160 }}>
            {r.campaignName}
          </Typography.Text>
        )}
        {r.status !== 'SENT' && <StatusBadge status={r.status} />}
        <Engagement openedAt={r.openedAt} clickedAt={r.clickedAt} />
        {r.replies > 0 && (
          <Tag icon={<CommentOutlined />} color="blue" style={{ marginInlineEnd: 0 }}>
            {r.replies === 1 ? '1 reply' : `${r.replies} replies`}
          </Tag>
        )}
      </Flex>
    </button>
  );
}

/** The Sent folder's list: search, the emails grouped by day, pages. */
export function SentList({
  rows,
  loading,
  error,
  empty,
  open,
  onOpen,
  search,
  onSearch,
  mailboxPicker,
  total,
  page,
  pageSize,
  onPage,
}: {
  rows: SentRow[];
  loading: boolean;
  error: ReactNode;
  empty: ReactNode;
  open: string | null;
  onOpen: (r: SentRow) => void;
  search: string;
  onSearch: (v: string) => void;
  mailboxPicker?: ReactNode;
  total: number;
  page: number;
  pageSize: number;
  onPage: (p: number) => void;
}) {
  const { token } = theme.useToken();
  let group = '';
  return (
    <Flex vertical style={{ height: '100%', minHeight: 0 }}>
      <Flex vertical gap={8} style={{ padding: 12 }}>
        {mailboxPicker}
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search recipient, subject or campaign"
          aria-label="Search sent emails"
          value={search}
          onChange={(e) => onSearch(e.target.value)}
        />
      </Flex>
      <div
        style={{
          flex: 1,
          minHeight: 0,
          overflowY: 'auto',
          borderTop: `1px solid ${token.colorSplit}`,
        }}
        aria-busy={loading}
      >
        {error ? (
          <div style={{ padding: 16 }}>{error}</div>
        ) : loading && rows.length === 0 ? (
          <Skeleton active paragraph={{ rows: 6 }} style={{ padding: 16 }} />
        ) : rows.length === 0 ? (
          <div style={{ padding: 16 }}>{empty}</div>
        ) : (
          rows.map((r) => {
            const g = dayGroup(r.sentAt);
            const heading = g !== group;
            group = g;
            return (
              <div key={`${r.kind}:${r.id}`}>
                {heading && (
                  <Typography.Text
                    type="secondary"
                    style={{
                      display: 'block',
                      padding: '8px 16px 4px',
                      fontSize: 12,
                      fontWeight: 600,
                      background: token.colorFillQuaternary,
                    }}
                  >
                    {g}
                  </Typography.Text>
                )}
                <SentItem r={r} selected={r.id === open} onOpen={onOpen} />
              </div>
            );
          })
        )}
        {total > pageSize && (
          <Flex justify="center" style={{ padding: 12 }}>
            <Pagination
              size="small"
              current={page + 1}
              pageSize={pageSize}
              total={total}
              showSizeChanger={false}
              onChange={(p) => onPage(p - 1)}
            />
          </Flex>
        )}
      </div>
    </Flex>
  );
}

/** A campaign email as its contact got it, in a sandboxed frame. */
function EmailCopy({ d }: { d: SentDetail }) {
  const { token } = theme.useToken();
  if (!d.html)
    return (
      <Typography.Text type="secondary">This email’s design is no longer kept.</Typography.Text>
    );
  return (
    <iframe
      title={`Email to ${d.toEmail}`}
      sandbox="allow-popups allow-popups-to-escape-sandbox"
      referrerPolicy="no-referrer"
      srcDoc={framedHtml(d.html, true)}
      style={{
        width: '100%',
        height: 460,
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadius,
        background: '#fff',
      }}
    />
  );
}

/** One reply in a conversation: who, when, its first lines; opens it in the Inbox. */
function ReplyLine({ r, onOpen }: { r: ReplyRow; onOpen: (id: string) => void }) {
  const { token } = theme.useToken();
  return (
    <button
      type="button"
      onClick={() => onOpen(r.id)}
      aria-label={`Open the reply from ${r.fromEmail}`}
      style={{
        display: 'block',
        width: '100%',
        textAlign: 'left',
        padding: '10px 12px',
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadius,
        background: token.colorFillQuaternary,
        cursor: 'pointer',
        font: 'inherit',
        color: token.colorText,
      }}
    >
      <Flex justify="space-between" gap={8}>
        <Typography.Text strong ellipsis>
          {r.fromName ? `${r.fromName} <${r.fromEmail}>` : r.fromEmail}
        </Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {formatDateTime(r.receivedAt)}
        </Typography.Text>
      </Flex>
      <Typography.Text type="secondary" ellipsis style={{ display: 'block' }}>
        {r.snippet || r.subject || '(no text)'}
      </Typography.Text>
    </button>
  );
}

/** A sent campaign email, as its contact got it, with the replies it got: the conversation. */
export function SentReader({ id, onOpenReply }: { id: string; onOpenReply: (id: string) => void }) {
  const { hasPermission } = useAuth();
  const detail = useApiQuery(`sent:${id}`, (s) => replyApi.sentEmail(id, s));
  if (detail.error && !detail.data)
    return <ErrorState error={detail.error} onRetry={detail.reload} />;
  const d = detail.data?.id === id ? detail.data : undefined;
  if (!d) return <Skeleton active paragraph={{ rows: 8 }} />;
  const people = d.replies.filter((r) => !r.autoReply);
  return (
    <Flex vertical gap={12}>
      <div>
        <Typography.Title level={5} style={{ margin: 0 }}>
          {d.subject || '(no subject)'}
        </Typography.Title>
        <Typography.Text>
          To {d.toEmail}
          {d.fromEmail && (
            <Typography.Text type="secondary">
              {' '}
              · from {d.fromName ? `${d.fromName} <${d.fromEmail}>` : d.fromEmail}
            </Typography.Text>
          )}
        </Typography.Text>
        <br />
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          Sent {formatDateTime(d.sentAt)}
          {d.openedAt && ` · first opened ${formatDateTime(d.openedAt)}`}
          {d.clickedAt && ` · first clicked ${formatDateTime(d.clickedAt)}`}
        </Typography.Text>
      </div>
      <Flex gap={6} wrap align="center">
        <Tag icon={<SendOutlined />}>
          {hasPermission('campaign.campaign.view') ? (
            <Link to={`/campaigns/${encodeURIComponent(d.campaignId)}`}>{d.campaignName}</Link>
          ) : (
            d.campaignName
          )}
        </Tag>
        <StatusBadge status={d.status} />
        <Engagement openedAt={d.openedAt} clickedAt={d.clickedAt} />
        {hasPermission('audience.contact.view') && (
          <Link to={`/contacts/${encodeURIComponent(d.contactId)}`}>
            <Button size="small" type="link" icon={<UserOutlined />}>
              Contact
            </Button>
          </Link>
        )}
      </Flex>
      <EmailCopy d={d} />
      <div>
        <Typography.Text strong>
          <CommentOutlined />{' '}
          {people.length === 0 ? 'No replies yet' : `Replies (${people.length})`}
        </Typography.Text>
        <Flex vertical gap={8} style={{ marginTop: 8 }}>
          {d.replies.map((r) => (
            <ReplyLine key={r.id} r={r} onOpen={onOpenReply} />
          ))}
        </Flex>
      </div>
    </Flex>
  );
}

/** In a reply: the campaign email it answers, as that contact got it, folded away until opened. */
export function OriginalEmail({ replyId }: { replyId: string }) {
  return (
    <Collapse
      size="small"
      items={[
        {
          key: 'original',
          label: 'The email they replied to',
          children: <OriginalBody replyId={replyId} />,
        },
      ]}
    />
  );
}

function OriginalBody({ replyId }: { replyId: string }) {
  const original = useApiQuery(`reply-original:${replyId}`, (s) => replyApi.original(replyId, s));
  if (original.error && !original.data)
    return <ErrorState error={original.error} onRetry={original.reload} />;
  const d = original.data;
  if (!d) return <Skeleton active paragraph={{ rows: 4 }} />;
  return (
    <Flex vertical gap={8}>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        “{d.subject}” to {d.toEmail}, sent {formatDateTime(d.sentAt)}
      </Typography.Text>
      <EmailCopy d={d} />
    </Flex>
  );
}
