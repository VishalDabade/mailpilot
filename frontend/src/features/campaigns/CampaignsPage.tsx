import {
  BarChartOutlined,
  CloseOutlined,
  CopyOutlined,
  DeleteOutlined,
  DownOutlined,
  EditOutlined,
  InboxOutlined,
  MailOutlined,
  MessageOutlined,
  PlusOutlined,
  ReloadOutlined,
  RollbackOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Dropdown,
  Flex,
  Input,
  Modal,
  Progress,
  Select,
  Space,
  Switch,
  Table,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { TemplateThumbnail } from '@/features/content/TemplateThumbnail';
import {
  CAMPAIGN_PERMS,
  campaignsApi,
  STATUS_FILTERS,
  type Campaign,
  type CampaignSort,
  type CampaignStatus,
} from './campaignApi';
import { describeInZone } from './sendTime';
import { useCreateCampaign } from './useCreateCampaign';

const PAGE_SIZE = 25;
const SORTS: { value: CampaignSort; label: string }[] = [
  { value: 'updatedAt,desc', label: 'Last edited' },
  { value: 'createdAt,desc', label: 'Newest' },
  { value: 'name,asc', label: 'Name' },
];
const BANNER_KEY = 'mailpilot.campaigns.hiddenDraftBanner';

/** The Create campaign menu entry: starts a draft at once and opens it. */
export function NewCampaignPage() {
  const { create } = useCreateCampaign();
  const started = useRef(false);
  useEffect(() => {
    if (started.current) return;
    started.current = true;
    // in place of this page, so going back does not start another
    void create({ replace: true });
  }, [create]);
  return <Typography.Text type="secondary">Starting a campaign…</Typography.Text>;
}

/** "Finish your draft": the latest draft that still has sections to do. */
function DraftBanner({ c, onHide }: { c: Campaign; onHide: () => void }) {
  const { token } = theme.useToken();
  const left = 5 - c.done;
  return (
    <Flex
      align="center"
      gap={12}
      role="status"
      style={{
        padding: '12px 16px',
        margin: 16,
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadiusLG,
        background: token.colorFillQuaternary,
      }}
    >
      <Progress type="circle" percent={c.done * 20} size={36} format={() => `${c.done}/5`} />
      <Flex vertical style={{ flex: 1, minWidth: 0 }}>
        <Typography.Text strong>Finish your draft email</Typography.Text>
        <Typography.Text type="secondary" ellipsis>
          {left} {left === 1 ? 'step' : 'steps'} left for “{c.name}” to be ready to send.
        </Typography.Text>
      </Flex>
      <Link to={`/campaigns/${c.id}`}>
        <Button size="small">Resume draft</Button>
      </Link>
      <Tooltip title="Hide">
        <Button
          size="small"
          type="text"
          icon={<CloseOutlined />}
          aria-label="Hide"
          onClick={onHide}
        />
      </Tooltip>
    </Flex>
  );
}

/** Campaigns (D-03): search, filter by status, duplicate, archive, delete; drafts are edited section by section. */
export function CampaignsPage({
  drafts = false,
  scheduled = false,
}: {
  drafts?: boolean;
  scheduled?: boolean;
}) {
  const { token } = theme.useToken();
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [modal, modalHolder] = Modal.useModal();
  const navigate = useNavigate();
  const { create, busy: creating } = useCreateCampaign();
  const [params, setParams] = useSearchParams();
  const sortParam = params.get('sort') as CampaignSort | null;
  const statusParam = params.get('status');
  const query = {
    page: Math.max(0, Number(params.get('page') ?? '1') - 1) || 0,
    size: PAGE_SIZE,
    sort: scheduled
      ? ('scheduledAt,asc' as CampaignSort)
      : SORTS.some((s) => s.value === sortParam)
        ? (sortParam as CampaignSort)
        : ('updatedAt,desc' as CampaignSort),
    q: params.get('q') ?? undefined,
    status: drafts
      ? ('DRAFT' as const)
      : scheduled
        ? ('SCHEDULED' as const)
        : STATUS_FILTERS.some((s) => s.value === statusParam)
          ? (statusParam as CampaignStatus | 'ARCHIVED')
          : undefined,
    mine: params.get('mine') === '1',
  };
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());
  const [hidden, setHidden] = useState(() => {
    try {
      return sessionStorage.getItem(BANNER_KEY);
    } catch {
      return null;
    }
  });

  const update = (changes: Record<string, string | number | undefined>, resetPage = true) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) {
      if (v === undefined || v === '') next.delete(k);
      else next.set(k, String(v));
    }
    if (resetPage) next.delete('page');
    setParams(next, { replace: true });
  };
  useEffect(() => {
    if (debounced !== (query.q ?? '')) update({ q: debounced || undefined });
    // run for a new debounced search text only; `update` and `query` are new on every render
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced]);

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `campaigns:${JSON.stringify(query)}`,
    (s) => campaignsApi.list(query, s),
  );
  const canCreate = hasPermission(CAMPAIGN_PERMS.create);
  const canEdit = hasPermission(CAMPAIGN_PERMS.update);
  const canDelete = hasPermission(CAMPAIGN_PERMS.delete);
  const rows = data ?? [];
  const total = meta?.totalElements ?? 0;
  const fixed = drafts || scheduled;
  const filtered = Boolean(query.q || (!fixed && query.status) || query.mine);
  const banner =
    !filtered && query.page === 0
      ? rows.find((c) => c.status === 'DRAFT' && !c.archived && c.done < 5 && c.id !== hidden)
      : undefined;

  const act = async (work: () => Promise<unknown>, done: string) => {
    try {
      await work();
      toast.success(done);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work. Try again.');
    } finally {
      reload();
    }
  };

  const sentOut = (c: Campaign) => c.status !== 'DRAFT' && c.status !== 'SCHEDULED';
  // a sent campaign's numbers and replies, one click from the list
  const resultsFor = (c: Campaign): NonNullable<MenuProps['items']> =>
    sentOut(c)
      ? [
          ...(hasPermission('analytics.report.view')
            ? [
                {
                  key: 'report',
                  icon: <BarChartOutlined />,
                  label: 'Report',
                  onClick: () => navigate(`/reports/campaigns/${encodeURIComponent(c.id)}`),
                },
              ]
            : []),
          ...(hasPermission('campaign.reply.view')
            ? [
                {
                  key: 'replies',
                  icon: <MessageOutlined />,
                  label: 'Replies',
                  onClick: () => navigate(`/campaigns/${encodeURIComponent(c.id)}?tab=replies`),
                },
              ]
            : []),
        ]
      : [];
  const menuFor = (c: Campaign): MenuProps['items'] => [
    ...resultsFor(c),
    ...(resultsFor(c).length ? [{ type: 'divider' as const }] : []),
    ...(canCreate
      ? [
          {
            key: 'duplicate',
            icon: <CopyOutlined />,
            label: 'Duplicate',
            onClick: () =>
              void act(async () => {
                const r = await campaignsApi.duplicate(c);
                navigate(`/campaigns/${r.data.id}`);
              }, `Copy of ${c.name} created.`),
          },
        ]
      : []),
    ...(canEdit
      ? [
          c.archived
            ? {
                key: 'restore',
                icon: <RollbackOutlined />,
                label: 'Restore',
                onClick: () =>
                  void act(() => campaignsApi.archive(c.id, false), `${c.name} restored.`),
              }
            : {
                key: 'archive',
                icon: <InboxOutlined />,
                label: 'Archive',
                onClick: () =>
                  void act(() => campaignsApi.archive(c.id, true), `${c.name} archived.`),
              },
        ]
      : []),
    ...(canDelete && c.status === 'DRAFT'
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete',
            onClick: () =>
              void modal.confirm({
                title: `Delete ${c.name}?`,
                content: 'The draft and its email are deleted for good.',
                okText: 'Delete',
                okButtonProps: { danger: true },
                onOk: () => act(() => campaignsApi.removeWithEmail(c), `${c.name} deleted.`),
              }),
          },
        ]
      : []),
  ];

  return (
    <>
      {modalHolder}
      <PageHeader
        title={drafts ? 'Drafts' : scheduled ? 'Scheduled' : 'Campaigns'}
        subtitle={
          drafts
            ? 'Campaigns still being prepared.'
            : scheduled
              ? 'Campaigns waiting for their time, the next one first.'
              : 'Emails to your lists, groups and segments. Build each one section by section, then send.'
        }
        extra={
          canCreate && (
            <Button
              type="primary"
              icon={<PlusOutlined />}
              loading={creating}
              onClick={() => void create()}
            >
              Create campaign
            </Button>
          )
        }
      />
      <Card styles={{ body: { padding: 0 } }}>
        <Flex
          gap={12}
          wrap
          align="center"
          role="search"
          style={{ padding: 16, borderBottom: `1px solid ${token.colorBorderSecondary}` }}
        >
          <Input
            allowClear
            prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
            placeholder="Search name or subject"
            aria-label="Search campaigns"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 260, maxWidth: '100%' }}
          />
          {!fixed && (
            <Select<string>
              allowClear
              placeholder="Any status"
              aria-label="Filter by status"
              style={{ width: 160 }}
              value={query.status}
              options={STATUS_FILTERS.map((s) => ({ ...s, title: s.label }))}
              onChange={(s) => update({ status: s })}
            />
          )}
          <Space size={6}>
            <Switch
              size="small"
              checked={query.mine}
              aria-label="Only mine"
              onChange={(on) => update({ mine: on ? '1' : undefined })}
            />
            <Typography.Text>Only mine</Typography.Text>
          </Space>
          <div style={{ flex: 1 }} />
          {meta && (
            <Typography.Text type="secondary" className="tabular" aria-live="polite">
              {total.toLocaleString()} {total === 1 ? 'campaign' : 'campaigns'}
            </Typography.Text>
          )}
          {!scheduled && (
            <Select<CampaignSort>
              aria-label="Sort"
              style={{ width: 140 }}
              value={query.sort}
              options={SORTS}
              onChange={(s) => update({ sort: s === 'updatedAt,desc' ? undefined : s })}
            />
          )}
          <Tooltip title="Refresh">
            <Button
              aria-label="Refresh"
              icon={<ReloadOutlined />}
              onClick={reload}
              loading={isRefreshing}
            />
          </Tooltip>
        </Flex>
        {banner && (
          <DraftBanner
            c={banner}
            onHide={() => {
              setHidden(banner.id);
              try {
                sessionStorage.setItem(BANNER_KEY, banner.id);
              } catch {
                // the banner simply comes back next time
              }
            }}
          />
        )}
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Campaign>
            rowKey="id"
            dataSource={rows}
            loading={isLoading || isRefreshing}
            scroll={{ x: 'max-content' }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 160 }} />
              ) : (
                <EmptyState title={filtered ? 'No campaigns match.' : 'No campaigns yet.'}>
                  {!filtered && canCreate && (
                    <Button type="primary" icon={<PlusOutlined />} onClick={() => void create()}>
                      Create campaign
                    </Button>
                  )}
                </EmptyState>
              ),
            }}
            pagination={{
              current: query.page + 1,
              pageSize: PAGE_SIZE,
              total,
              onChange: (p) => update({ page: p > 1 ? p : undefined }, false),
              placement: ['bottomEnd'],
              style: { padding: '0 16px' },
            }}
            columns={[
              {
                title: 'Name',
                key: 'name',
                render: (_: unknown, c) => (
                  <Flex gap={12} align="center" style={{ maxWidth: 440 }}>
                    {c.contentId ? (
                      <TemplateThumbnail
                        template={{
                          id: c.contentId,
                          version: c.version,
                          htmlBytes: 1,
                          name: c.name,
                        }}
                        width={44}
                        onOpen={() => navigate(`/campaigns/${c.id}`)}
                      />
                    ) : (
                      <Flex
                        align="center"
                        justify="center"
                        style={{
                          width: 44,
                          height: 59,
                          flex: 'none',
                          border: `1px dashed ${token.colorBorder}`,
                          borderRadius: token.borderRadius,
                          color: token.colorTextTertiary,
                        }}
                      >
                        <MailOutlined />
                      </Flex>
                    )}
                    <Flex vertical style={{ minWidth: 0 }}>
                      <Link to={`/campaigns/${c.id}`} style={{ fontWeight: 600 }}>
                        {c.name}
                      </Link>
                      <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
                        {c.subject ? `Subject: ${c.subject}` : 'No subject yet'}
                      </Typography.Text>
                    </Flex>
                  </Flex>
                ),
              },
              {
                title: 'Date edited',
                key: 'updatedAt',
                render: (_: unknown, c) => (
                  <Tooltip title={`${formatDateTime(c.updatedAt)} by ${c.updatedByName}`}>
                    <Flex vertical>
                      <span className="tabular">{formatDate(c.updatedAt)}</span>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {c.updatedByName}
                      </Typography.Text>
                    </Flex>
                  </Tooltip>
                ),
              },
              {
                title: 'Status',
                key: 'status',
                render: (_: unknown, c) => (
                  <Flex vertical gap={2} align="flex-start">
                    <StatusBadge status={c.archived ? 'ARCHIVED' : c.status} />
                    {c.status === 'DRAFT' && !c.archived && (
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {c.done}/5 ready
                      </Typography.Text>
                    )}
                    {c.status === 'SENDING' && c.sending?.total != null && (
                      <Typography.Text
                        type="secondary"
                        className="tabular"
                        style={{ fontSize: 12 }}
                      >
                        {(c.sending.sent ?? 0).toLocaleString()} of{' '}
                        {c.sending.total.toLocaleString()} sent
                      </Typography.Text>
                    )}
                    {c.status === 'SCHEDULED' && c.scheduledAt && c.timeZone && (
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {describeInZone(c.scheduledAt, c.timeZone)}
                      </Typography.Text>
                    )}
                    {(c.status === 'SENT' || c.status === 'FAILED' || c.status === 'CANCELLED') &&
                      c.sending?.finishedAt && (
                        <Typography.Text
                          type="secondary"
                          className="tabular"
                          style={{ fontSize: 12 }}
                        >
                          {formatDateTime(c.sending.finishedAt)}
                        </Typography.Text>
                      )}
                  </Flex>
                ),
              },
              {
                title: 'Analytics',
                key: 'analytics',
                render: (_: unknown, c) =>
                  c.sending?.sent != null ? (
                    <Flex vertical>
                      <span className="tabular">{c.sending.sent.toLocaleString()} sent</span>
                      {(c.sending.failed ?? 0) > 0 && (
                        <Typography.Text
                          type="secondary"
                          className="tabular"
                          style={{ fontSize: 12 }}
                        >
                          {(c.sending.failed ?? 0).toLocaleString()} not sent
                        </Typography.Text>
                      )}
                    </Flex>
                  ) : (
                    <Tooltip title="Opens and clicks show after sending">
                      <Typography.Text type="secondary">—</Typography.Text>
                    </Tooltip>
                  ),
              },
              {
                title: 'Send to',
                key: 'to',
                render: (_: unknown, c) =>
                  c.recipientsSummary ? (
                    <Flex vertical>
                      <span>{c.recipientsSummary}</span>
                      {c.recipientsEstimate !== null && (
                        <Typography.Text
                          type="secondary"
                          className="tabular"
                          style={{ fontSize: 12 }}
                        >
                          {c.recipientsEstimate.toLocaleString()}{' '}
                          {c.recipientsEstimate === 1 ? 'recipient' : 'recipients'}
                        </Typography.Text>
                      )}
                    </Flex>
                  ) : (
                    <Typography.Text type="secondary">—</Typography.Text>
                  ),
              },
              {
                title: 'Owner',
                dataIndex: 'ownerName',
                key: 'owner',
              },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_: unknown, c) => (
                  <Space.Compact size="small">
                    <Button
                      size="small"
                      icon={<EditOutlined />}
                      onClick={() => navigate(`/campaigns/${c.id}`)}
                    >
                      {c.status === 'DRAFT' && !c.archived && canEdit ? 'Edit' : 'View'}
                    </Button>
                    {(menuFor(c) ?? []).length > 0 && (
                      <Dropdown trigger={['click']} menu={{ items: menuFor(c) }}>
                        <Button
                          size="small"
                          icon={<DownOutlined />}
                          aria-label={`More for ${c.name}`}
                        />
                      </Dropdown>
                    )}
                  </Space.Compact>
                ),
              },
            ]}
          />
        )}
      </Card>
    </>
  );
}
