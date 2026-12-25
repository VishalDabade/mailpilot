/** A contact's conversation: the campaign emails sent to them and the answers to their replies. */
import { CommentOutlined, EyeOutlined, LinkOutlined, RollbackOutlined } from '@ant-design/icons';
import { Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { replyApi, type SentRow } from './replyApi';

const PAGE = 10;

/** Where a sent email opens: a campaign email in the Sent folder, an answer with the reply it answers. */
function sentEmailLink(r: SentRow): string {
  return r.kind === 'ANSWER' && r.replyId
    ? `/replies?open=${encodeURIComponent(r.replyId)}`
    : `/replies?folder=sent&open=${encodeURIComponent(r.id)}`;
}

export function ContactEmails({ contactId }: { contactId: string }) {
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const list = useApiQuery(`contact-emails:${contactId}:${page}`, (s) =>
    replyApi.sent({ page, size: PAGE, contactId }, s),
  );
  if (list.error && !list.data) return <ErrorState error={list.error} onRetry={list.reload} />;
  return (
    <Table<SentRow>
      rowKey={(r) => `${r.kind}:${r.id}`}
      size="middle"
      loading={list.isLoading}
      dataSource={list.data ?? []}
      locale={{ emptyText: 'Nothing has been sent to this contact yet.' }}
      onRow={(r) => ({
        onClick: () => navigate(sentEmailLink(r)),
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
          title: 'Sent',
          dataIndex: 'sentAt',
          width: 180,
          render: (v: string) => formatDateTime(v),
        },
        {
          title: 'Email',
          key: 'email',
          render: (_, r) => (
            <>
              <Typography.Text strong>{r.subject || '(no subject)'}</Typography.Text>
              <br />
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {r.kind === 'ANSWER' ? (
                  <>
                    <RollbackOutlined /> Your answer · {r.campaignName}
                  </>
                ) : (
                  r.campaignName
                )}
              </Typography.Text>
            </>
          ),
        },
        {
          title: 'Status',
          key: 'status',
          width: 280,
          render: (_, r) => (
            <span style={{ display: 'inline-flex', gap: 4, flexWrap: 'wrap' }}>
              <StatusBadge status={r.status} />
              {r.openedAt && (
                <Tag icon={<EyeOutlined />} color="blue" style={{ marginInlineEnd: 0 }}>
                  Opened
                </Tag>
              )}
              {r.clickedAt && (
                <Tag icon={<LinkOutlined />} color="geekblue" style={{ marginInlineEnd: 0 }}>
                  Clicked
                </Tag>
              )}
              {r.replies > 0 && (
                <Tag icon={<CommentOutlined />} color="blue" style={{ marginInlineEnd: 0 }}>
                  {r.replies === 1 ? '1 reply' : `${r.replies} replies`}
                </Tag>
              )}
            </span>
          ),
        },
      ]}
    />
  );
}
