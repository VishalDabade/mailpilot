/** A sent campaign's replies, on its own page: who answered, what, when; each opens on the Replies page. */
import { PaperClipOutlined, RobotOutlined } from '@ant-design/icons';
import { Button, Flex, Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { replyApi, type ReplyRow } from '@/features/replies/replyApi';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';

const PAGE = 10;

export function CampaignReplies({ campaignId }: { campaignId: string }) {
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const list = useApiQuery(`campaign-replies:${campaignId}:${page}`, (s) =>
    replyApi.list({ page, size: PAGE, campaignId }, s),
  );
  const all = `/replies?campaignId=${encodeURIComponent(campaignId)}`;
  if (list.error && !list.data) return <ErrorState error={list.error} onRetry={list.reload} />;
  return (
    <Flex vertical gap={12}>
      <Flex justify="space-between" align="center" gap={8} wrap>
        <Typography.Text type="secondary">
          Answers to this campaign, from the senders’ mailboxes. Open one to read and answer it.
        </Typography.Text>
        <Button onClick={() => navigate(all)}>Open in Replies</Button>
      </Flex>
      <Table<ReplyRow>
        rowKey="id"
        size="middle"
        loading={list.isLoading}
        dataSource={list.data ?? []}
        locale={{ emptyText: 'No replies to this campaign yet.' }}
        onRow={(r) => ({
          onClick: () => navigate(`${all}&open=${encodeURIComponent(r.id)}`),
          style: { cursor: 'pointer' },
        })}
        pagination={{
          current: page + 1,
          pageSize: PAGE,
          total: list.meta?.totalElements ?? 0,
          showSizeChanger: false,
          hideOnSinglePage: true,
          onChange: (p) => setPage(p - 1),
        }}
        columns={[
          {
            title: 'From',
            key: 'from',
            render: (_, r) => (
              <>
                <Typography.Text strong={!r.read}>{r.fromName ?? r.fromEmail}</Typography.Text>
                {r.fromName && (
                  <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
                    {r.fromEmail}
                  </Typography.Text>
                )}
              </>
            ),
          },
          {
            title: 'Reply',
            key: 'reply',
            render: (_, r) => (
              <>
                <Typography.Text strong={!r.read}>{r.subject ?? '(no subject)'}</Typography.Text>
                <Typography.Text
                  type="secondary"
                  ellipsis
                  style={{ display: 'block', fontSize: 12, maxWidth: 420 }}
                >
                  {r.snippet}
                </Typography.Text>
              </>
            ),
          },
          {
            title: 'Received',
            dataIndex: 'receivedAt',
            width: 190,
            render: (v: string, r) => (
              <Flex gap={4} wrap align="center">
                {formatDateTime(v)}
                {!r.read && <Tag color="blue">Unread</Tag>}
                {r.autoReply && <Tag icon={<RobotOutlined />}>Automatic</Tag>}
                {r.hasAttachments && <PaperClipOutlined aria-label="Has attachments" />}
              </Flex>
            ),
          },
        ]}
      />
    </Flex>
  );
}
