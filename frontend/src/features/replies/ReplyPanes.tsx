/**
 * The Replies page's left panes, laid out like a desktop mail program: the sender mailboxes as folders (each
 * From address with its unread count) and the message list (Focused / Other tabs, a filter, messages grouped
 * by day).
 */
import {
  FilterOutlined,
  InboxOutlined,
  MailOutlined,
  PaperClipOutlined,
  QuestionCircleOutlined,
  SearchOutlined,
  SendOutlined,
} from '@ant-design/icons';
import {
  Badge,
  Button,
  Dropdown,
  Flex,
  Input,
  Pagination,
  Select,
  Skeleton,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import type { ReactNode } from 'react';
import { formatDateTime } from '@/shared/ui/format';
import { dayGroup, when } from './mailDates';
import type { MailboxOption, Option, ReplyRow } from './replyApi';

export type Tab = 'focused' | 'other';
export type Show = 'all' | 'unread';
/** Received replies, or what was sent (campaign emails and answers). */
export type MailFolder = 'inbox' | 'sent';

function Folder({
  icon,
  name,
  address,
  unread,
  selected,
  onClick,
}: {
  icon: ReactNode;
  name: string;
  address?: string;
  unread: number;
  selected: boolean;
  onClick: () => void;
}) {
  const { token } = theme.useToken();
  return (
    <button
      type="button"
      onClick={onClick}
      aria-current={selected ? 'true' : undefined}
      aria-label={`${name}${address ? ` (${address})` : ''}${unread ? `, ${unread} unread` : ''}`}
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: 10,
        width: '100%',
        textAlign: 'left',
        padding: '8px 12px',
        border: 'none',
        borderRadius: token.borderRadius,
        cursor: 'pointer',
        background: selected ? token.colorPrimaryBg : 'transparent',
        color: token.colorText,
        font: 'inherit',
      }}
    >
      <span style={{ color: selected ? token.colorPrimary : token.colorTextSecondary }}>
        {icon}
      </span>
      <span style={{ flex: 1, minWidth: 0 }}>
        <Typography.Text strong={unread > 0} ellipsis style={{ display: 'block' }}>
          {name}
        </Typography.Text>
        {address && address !== name && (
          <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 12 }}>
            {address}
          </Typography.Text>
        )}
      </span>
      {unread > 0 && (
        <Typography.Text strong style={{ color: token.colorPrimary, fontSize: 12 }}>
          {unread}
        </Typography.Text>
      )}
    </button>
  );
}

/** The sender mailboxes, as folders. */
export function FolderPane({
  mailboxes,
  selected,
  onSelect,
  folder,
  onFolder,
}: {
  mailboxes: MailboxOption[] | undefined;
  selected: string | undefined;
  onSelect: (id: string | undefined) => void;
  /** With onFolder: Inbox and Sent above the mailboxes, which then pick the mailbox of either. */
  folder?: MailFolder;
  onFolder?: (f: MailFolder) => void;
}) {
  const { token } = theme.useToken();
  const total = (mailboxes ?? []).reduce((n, m) => n + m.unread, 0);
  return (
    <nav aria-label="Mailboxes" style={{ padding: 8 }}>
      {onFolder && (
        <>
          <Folder
            icon={<InboxOutlined />}
            name="Inbox"
            unread={total}
            selected={folder !== 'sent'}
            onClick={() => onFolder('inbox')}
          />
          <Folder
            icon={<SendOutlined />}
            name="Sent"
            unread={0}
            selected={folder === 'sent'}
            onClick={() => onFolder('sent')}
          />
          <div style={{ borderTop: `1px solid ${token.colorSplit}`, margin: '8px 4px' }} />
        </>
      )}
      <Typography.Text
        type="secondary"
        style={{
          display: 'block',
          padding: '4px 12px 8px',
          fontSize: 12,
          fontWeight: 600,
          letterSpacing: 0.3,
          textTransform: 'uppercase',
        }}
      >
        Mailboxes
      </Typography.Text>
      <Folder
        icon={<InboxOutlined />}
        name="All mailboxes"
        unread={total}
        selected={!selected}
        onClick={() => onSelect(undefined)}
      />
      {!mailboxes ? (
        <Skeleton active paragraph={{ rows: 3 }} title={false} style={{ padding: 12 }} />
      ) : (
        mailboxes.map((m) => (
          <Folder
            key={m.id}
            icon={<MailOutlined />}
            name={m.name}
            address={m.address}
            unread={m.unread}
            selected={selected === m.id}
            onClick={() => onSelect(m.id)}
          />
        ))
      )}
      {mailboxes && mailboxes.length === 0 && (
        <Typography.Text type="secondary" style={{ display: 'block', padding: 12, fontSize: 12 }}>
          No mailboxes yet.
        </Typography.Text>
      )}
      <div style={{ borderTop: `1px solid ${token.colorSplit}`, margin: '8px 4px 0' }} />
    </nav>
  );
}

const TAB_HELP: Record<Tab, string> = {
  focused: 'Focused: replies written by people, the ones to read and answer.',
  other:
    'Other: automatic answers, such as out-of-office and “I have left the company” messages, kept apart so they do not crowd the replies from people.',
};

/** The Focused / Other tabs, underlined like a mail program's, each explained on hover or focus. */
function Tabs({ tab, onTab, other }: { tab: Tab; onTab: (t: Tab) => void; other: number }) {
  const { token } = theme.useToken();
  const item = (value: Tab, label: string) => (
    <Tooltip title={TAB_HELP[value]} placement="bottom">
      <button
        type="button"
        role="tab"
        aria-selected={tab === value}
        onClick={() => onTab(value)}
        style={{
          border: 'none',
          background: 'transparent',
          padding: '6px 2px',
          marginInlineEnd: 16,
          cursor: 'pointer',
          font: 'inherit',
          fontWeight: tab === value ? 600 : 400,
          color: tab === value ? token.colorText : token.colorTextSecondary,
          borderBottom: `2px solid ${tab === value ? token.colorPrimary : 'transparent'}`,
        }}
      >
        {label}
      </button>
    </Tooltip>
  );
  return (
    <div role="tablist" aria-label="Replies" style={{ display: 'flex', alignItems: 'center' }}>
      {item('focused', 'Focused')}
      {item('other', other ? `Other (${other})` : 'Other')}
      <Tooltip title={`${TAB_HELP.focused} ${TAB_HELP.other}`}>
        <QuestionCircleOutlined
          aria-label="What are Focused and Other?"
          tabIndex={0}
          style={{ color: token.colorTextTertiary }}
        />
      </Tooltip>
    </div>
  );
}

function Row({
  r,
  selected,
  onOpen,
}: {
  r: ReplyRow;
  selected: boolean;
  onOpen: (id: string) => void;
}) {
  const { token } = theme.useToken();
  const name = r.fromName || r.fromEmail;
  return (
    <div
      role="button"
      tabIndex={0}
      aria-current={selected ? 'true' : undefined}
      aria-label={`${r.read ? '' : 'Unread. '}Reply from ${
        r.fromName ? `${r.fromName} <${r.fromEmail}>` : r.fromEmail
      }: ${r.subject ?? ''}`}
      onClick={() => onOpen(r.id)}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          onOpen(r.id);
        }
      }}
      title={formatDateTime(r.receivedAt)}
      style={{
        cursor: 'pointer',
        padding: '10px 12px 10px 13px',
        borderInlineStart: `3px solid ${r.read ? 'transparent' : token.colorPrimary}`,
        borderBottom: `1px solid ${token.colorSplit}`,
        background: selected ? token.colorPrimaryBg : undefined,
      }}
    >
      <Flex justify="space-between" gap={8}>
        <Typography.Text strong={!r.read} ellipsis style={{ minWidth: 0, fontSize: 14 }}>
          {name}
        </Typography.Text>
        <Flex gap={6} align="center" style={{ flex: 'none' }}>
          {r.hasAttachments && (
            <PaperClipOutlined
              aria-label="Has attachments"
              style={{ color: token.colorTextTertiary }}
            />
          )}
          <Typography.Text
            style={{
              fontSize: 12,
              whiteSpace: 'nowrap',
              color: r.read ? token.colorTextSecondary : token.colorPrimary,
              fontWeight: r.read ? 400 : 600,
            }}
            className="tabular"
          >
            {when(r.receivedAt)}
          </Typography.Text>
        </Flex>
      </Flex>
      <Typography.Text
        ellipsis
        style={{
          display: 'block',
          fontSize: 13,
          color: r.read ? token.colorText : token.colorPrimary,
          fontWeight: r.read ? 400 : 600,
        }}
      >
        {r.subject || '(no subject)'}
      </Typography.Text>
      <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 12 }}>
        {r.snippet || ' '}
      </Typography.Text>
      <Typography.Text
        type="secondary"
        ellipsis
        style={{ display: 'block', fontSize: 11, marginTop: 2 }}
      >
        {r.campaignName} · {r.mailboxName}
      </Typography.Text>
    </div>
  );
}

/** The message list: search, tabs, filter, and the replies grouped by day. */
export function MessageList({
  rows,
  loading,
  error,
  empty,
  open,
  onOpen,
  search,
  onSearch,
  tab,
  onTab,
  other,
  show,
  onShow,
  unread,
  campaigns,
  campaignId,
  onCampaign,
  mailboxPicker,
  total,
  page,
  pageSize,
  onPage,
}: {
  rows: ReplyRow[];
  loading: boolean;
  error: ReactNode;
  empty: ReactNode;
  open: string | null;
  onOpen: (id: string) => void;
  search: string;
  onSearch: (v: string) => void;
  tab: Tab;
  onTab: (t: Tab) => void;
  other: number;
  show: Show;
  onShow: (s: Show) => void;
  unread: number;
  campaigns: Option[];
  campaignId: string | undefined;
  onCampaign: (id: string | undefined) => void;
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
      <Flex vertical gap={8} style={{ padding: '12px 12px 0' }}>
        {mailboxPicker}
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search sender, subject, text or campaign"
          aria-label="Search replies"
          value={search}
          onChange={(e) => onSearch(e.target.value)}
        />
        <Flex justify="space-between" align="center" gap={8}>
          <Tabs tab={tab} onTab={onTab} other={other} />
          <Dropdown
            trigger={['click']}
            menu={{
              selectable: true,
              selectedKeys: [show],
              onClick: ({ key }) => onShow(key as Show),
              items: [
                { key: 'all', label: 'All' },
                { key: 'unread', label: unread ? `Unread (${unread})` : 'Unread' },
              ],
            }}
          >
            <Button
              type="text"
              size="small"
              icon={<FilterOutlined />}
              aria-label="Filter"
              style={{ color: show === 'unread' ? token.colorPrimary : undefined }}
            >
              {show === 'unread' ? 'Unread' : 'Filter'}
            </Button>
          </Dropdown>
        </Flex>
        <Select
          size="small"
          allowClear
          placeholder="All campaigns"
          aria-label="Campaign"
          value={campaignId}
          onChange={(v?: string) => onCampaign(v)}
          options={campaigns.map((c) => ({ value: c.id, label: `${c.name} (${c.replies})` }))}
          showSearch
          optionFilterProp="label"
          style={{ marginBottom: 8 }}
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
            const g = dayGroup(r.receivedAt);
            const heading = g !== group;
            group = g;
            return (
              <div key={r.id}>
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
                <Row r={r} selected={r.id === open} onOpen={onOpen} />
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

/** On narrow screens the folders become a picker above the list. */
export function MailboxPicker({
  mailboxes,
  selected,
  onSelect,
}: {
  mailboxes: MailboxOption[];
  selected: string | undefined;
  onSelect: (id: string | undefined) => void;
}) {
  return (
    <Select
      aria-label="Mailbox"
      value={selected ?? ''}
      onChange={(v: string) => onSelect(v || undefined)}
      options={[
        {
          value: '',
          label: (
            <Flex justify="space-between">
              <span>All mailboxes</span>
              <Badge count={mailboxes.reduce((n, m) => n + m.unread, 0)} size="small" />
            </Flex>
          ),
        },
        ...mailboxes.map((m) => ({
          value: m.id,
          label: (
            <Flex justify="space-between" gap={8}>
              <span style={{ minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis' }}>
                {m.name}
                {m.address !== m.name ? ` · ${m.address}` : ''}
              </span>
              <Badge count={m.unread} size="small" />
            </Flex>
          ),
        })),
      ]}
    />
  );
}
