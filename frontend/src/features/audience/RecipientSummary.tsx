import { SearchOutlined } from '@ant-design/icons';
import { Alert, Card, Col, Flex, Input, Row, Statistic, Table, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useApiQuery, type QueryState } from '@/shared/api/useApiQuery';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { humanize } from '@/shared/ui/format';
import { EmptyState } from '@/shared/ui/states';
import { contactName } from './api';
import {
  hasChoice,
  recipientsApi,
  type Recipient,
  type RecipientCount,
  type RecipientSelection,
} from './recipientApi';

const PREVIEW_SIZE = 20;

const SKIPPED: Record<string, string> = {
  UNSUBSCRIBED: 'Unsubscribed',
  PENDING: 'Waiting for double opt-in confirmation',
  BOUNCED: 'Bounced',
  COMPLAINED: 'Complained (marked as spam)',
  SUPPRESSED: 'Suppressed',
};

/** The steps from "in the chosen lists, groups and segments" to "will receive", as table rows. */
function steps(
  c: RecipientCount,
): { key: string; label: string; value: number; strong?: boolean }[] {
  const rows = [
    { key: 'memberships', label: 'In the chosen lists, groups and segments', value: c.memberships },
    {
      key: 'duplicates',
      label: 'Duplicates removed (in more than one)',
      value: -c.duplicates,
    },
    { key: 'excluded', label: 'Left out by the ones to leave out', value: -c.excluded },
  ];
  for (const [status, n] of Object.entries(c.notSubscribed)) {
    if (n)
      rows.push({
        key: status,
        label: `Not sent: ${SKIPPED[status] ?? humanize(status)}`,
        value: -n,
      });
  }
  return [
    ...rows,
    { key: 'eligible', label: 'Eligible recipients', value: c.eligible, strong: true },
  ];
}

/**
 * Beside the choice of lists, groups and segments: how many will receive, and how many are left out and
 * why, so the number is in view while choosing (the campaign's To step).
 */
export function RecipientTally({ count }: { count: QueryState<RecipientCount> | null }) {
  if (!count) {
    return (
      <Card size="small" title="Eligible recipients">
        <Typography.Text type="secondary">
          Choose at least one list, group or segment to send to.
        </Typography.Text>
      </Card>
    );
  }
  if (count.error) {
    return <Alert type="error" showIcon role="alert" title={count.error.message} />;
  }
  const c = count.data;
  const left = c
    ? steps(c).filter((s) => !s.strong && s.key !== 'memberships' && s.value !== 0)
    : [];
  return (
    <Card size="small" loading={!c} aria-label="Recipients">
      <Statistic title="Eligible recipients" value={c?.eligible ?? 0} />
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        Subscribed contacts, each once
        {c ? `, of ${c.memberships.toLocaleString()} in the chosen ones` : ''}
      </Typography.Text>
      {c && (
        <Flex vertical gap={4} style={{ marginTop: 12 }}>
          <Typography.Text strong style={{ fontSize: 13 }}>
            {left.length ? 'Left out' : 'Nobody is left out'}
          </Typography.Text>
          {left.map((s) => (
            <Flex key={s.key} justify="space-between" gap={8} style={{ fontSize: 13 }}>
              <Typography.Text type="secondary">
                {s.label.replace(/^Not sent: /, '')}
              </Typography.Text>
              <span className="tabular">{Math.abs(s.value).toLocaleString()}</span>
            </Flex>
          ))}
        </Flex>
      )}
    </Card>
  );
}

/**
 * How many an email to the selection reaches, why the others are left out, and who they are. With
 * `count` it uses that count (shared with a RecipientTally); `totals={false}` leaves the numbers out.
 */
export function RecipientSummary({
  selection,
  count: shared,
  totals = true,
}: {
  selection: RecipientSelection;
  count?: QueryState<RecipientCount> | null;
  totals?: boolean;
}) {
  const key = JSON.stringify(selection);
  const chosen = hasChoice(selection);
  const own = useApiQuery(
    chosen && shared === undefined ? `recipients:count:${key}` : null,
    (signal) => recipientsApi.count(selection, signal),
  );
  const count = shared ?? own;
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  useEffect(() => setPage(0), [key, q]);
  const preview = useApiQuery(
    chosen && count.data ? `recipients:preview:${key}:${q}:${page}` : null,
    (signal) => recipientsApi.preview(selection, q, page, PREVIEW_SIZE, signal),
  );

  if (!chosen) {
    return (
      <Card>
        <EmptyState title="Choose at least one list, group or segment to send to." />
      </Card>
    );
  }
  if (count.error) {
    return <Alert type="error" showIcon role="alert" title={count.error.message} />;
  }
  const c = count.data;
  return (
    <>
      {totals && (
        <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
          <Col xs={24} md={8}>
            <Card loading={!c}>
              <Statistic title="Eligible recipients" value={c?.eligible ?? 0} />
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                Subscribed contacts, each once
              </Typography.Text>
            </Card>
          </Col>
          <Col xs={24} md={16}>
            <Card title="How the number comes about" loading={!c} styles={{ body: { padding: 0 } }}>
              {c && (
                <Table
                  rowKey="key"
                  size="small"
                  pagination={false}
                  showHeader={false}
                  dataSource={steps(c)}
                  columns={[
                    {
                      key: 'label',
                      render: (_, r) =>
                        r.strong ? <Typography.Text strong>{r.label}</Typography.Text> : r.label,
                    },
                    {
                      key: 'value',
                      align: 'right',
                      render: (_, r) => {
                        const text = `${r.value < 0 ? '−' : ''}${Math.abs(r.value).toLocaleString()}`;
                        return (
                          <span className="tabular">
                            {r.strong ? <Typography.Text strong>{text}</Typography.Text> : text}
                          </span>
                        );
                      },
                    },
                  ]}
                />
              )}
            </Card>
          </Col>
        </Row>
      )}
      <Card
        title="Who will receive"
        styles={{ body: { padding: 0 } }}
        extra={
          <Input
            allowClear
            prefix={<SearchOutlined />}
            placeholder="Search name, email or company"
            aria-label="Search recipients"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 280 }}
          />
        }
      >
        <Table<Recipient>
          rowKey="id"
          dataSource={preview.data ?? []}
          loading={preview.isLoading || !c}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: preview.isLoading ? (
              <div style={{ height: 120 }} />
            ) : (
              <EmptyState title={q ? 'Nobody matches the search.' : 'Nobody would receive it.'} />
            ),
          }}
          pagination={{
            current: page + 1,
            pageSize: PREVIEW_SIZE,
            total: preview.meta?.totalElements ?? 0,
            hideOnSinglePage: true,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          columns={[
            {
              title: 'Email',
              key: 'email',
              render: (_, r) => <Link to={`/contacts/${r.id}`}>{r.email}</Link>,
            },
            {
              title: 'Name',
              key: 'name',
              render: (_, r) => contactName({ ...r, email: '' }) || '—',
            },
            { title: 'Company', dataIndex: 'company', render: (v: string | null) => v ?? '—' },
            { title: 'Owner', dataIndex: 'ownerName', render: (v: string | null) => v ?? '—' },
          ]}
        />
      </Card>
      {c && c.chosen.some((s) => s.contacts === 0) && (
        <Flex style={{ marginTop: 12 }}>
          <Typography.Text type="secondary">
            Empty:{' '}
            {c.chosen
              .filter((s) => s.contacts === 0)
              .map((s) => s.name)
              .join(', ')}
            .
          </Typography.Text>
        </Flex>
      )}
    </>
  );
}
