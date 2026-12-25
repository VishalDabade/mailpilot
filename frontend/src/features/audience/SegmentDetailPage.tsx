import {
  AimOutlined,
  CopyOutlined,
  DeleteOutlined,
  EditOutlined,
  SearchOutlined,
  SyncOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Col,
  Flex,
  Input,
  Popconfirm,
  Row,
  Skeleton,
  Space,
  Statistic,
  Table,
  Tabs,
  Typography,
} from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { OwnerPill } from '@/shared/ui/PersonCell';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { ActivityTimeline } from './ActivityTimeline';
import { segmentActivityText } from './activityText';
import { AUDIENCE_PERMS, contactName } from './api';
import { SEGMENT_PERMS, segmentsApi, type Segment, type SegmentContact } from './segmentApi';
import { RuleSummary } from './SegmentRules';
import { useRuleOptions } from './segmentOptions';
import { KindTag } from './SegmentsPage';

const PAGE_SIZE = 20;

/** One segment: its numbers, its rules in words, its contacts and its activity. */
export function SegmentDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const loaded = useApiQuery(`segment:${id}`, (signal) => segmentsApi.get(id, signal));
  const fields = useApiQuery('segments:fields', (signal) => segmentsApi.fields(signal));
  const options = useRuleOptions(fields.data);
  const [segment, setSegment] = useState<Segment | null>(null);
  const [busy, setBusy] = useState<'refresh' | 'copy' | 'delete' | null>(null);

  useEffect(() => {
    if (loaded.data) setSegment(loaded.data);
  }, [loaded.data]);

  const loadActivity = useCallback(
    (before?: string, signal?: AbortSignal) => segmentsApi.activity(id, before, signal),
    [id],
  );

  if (loaded.error && !segment) {
    return (
      <>
        <PageHeader
          title="Segment"
          breadcrumb={[
            { label: 'Contacts', to: '/contacts' },
            { label: 'Segments', to: '/segments' },
            { label: 'Segment' },
          ]}
        />
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      </>
    );
  }
  if (!segment) return <Skeleton active paragraph={{ rows: 8 }} />;

  const run = async (what: 'refresh' | 'copy' | 'delete') => {
    setBusy(what);
    try {
      if (what === 'refresh') {
        const r = await segmentsApi.refresh(segment.id);
        setSegment(r.data);
        toast.success(`${segment.name} now has ${r.data.contacts.toLocaleString()} contacts.`);
      } else if (what === 'copy') {
        const r = await segmentsApi.copy(segment.id);
        toast.success(`${r.data.name} created.`);
        navigate(`/segments/${r.data.id}`);
      } else {
        await segmentsApi.remove(segment.id);
        toast.success(`${segment.name} deleted.`);
        navigate('/segments');
      }
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work; try again.');
    } finally {
      setBusy(null);
    }
  };

  const canEdit = hasPermission(SEGMENT_PERMS.update);
  const isStatic = segment.kind === 'STATIC';

  return (
    <>
      <PageHeader
        title={segment.name}
        subtitle={segment.description ?? undefined}
        breadcrumb={[
          { label: 'Contacts', to: '/contacts' },
          { label: 'Segments', to: '/segments' },
          { label: segment.name },
        ]}
        extra={
          <Space wrap>
            {hasPermission(AUDIENCE_PERMS.contactView) && (
              <Button
                icon={<AimOutlined />}
                onClick={() => navigate(`/contacts/recipients?seg=${segment.id}`)}
              >
                Check recipients
              </Button>
            )}
            {isStatic && canEdit && (
              <Button
                icon={<SyncOutlined />}
                loading={busy === 'refresh'}
                onClick={() => void run('refresh')}
              >
                Refresh contacts
              </Button>
            )}
            {hasPermission(SEGMENT_PERMS.create) && (
              <Button
                icon={<CopyOutlined />}
                loading={busy === 'copy'}
                onClick={() => void run('copy')}
              >
                Copy
              </Button>
            )}
            {canEdit && (
              <Button
                type="primary"
                icon={<EditOutlined />}
                onClick={() => navigate(`/segments/${segment.id}/edit`)}
              >
                Edit
              </Button>
            )}
            {hasPermission(SEGMENT_PERMS.delete) && (
              <Popconfirm
                title="Delete this segment?"
                description="It is deleted for good. Its contacts stay."
                okText="Delete"
                okButtonProps={{ danger: true }}
                onConfirm={() => void run('delete')}
              >
                <Button danger icon={<DeleteOutlined />} loading={busy === 'delete'}>
                  Delete
                </Button>
              </Popconfirm>
            )}
          </Space>
        }
      />

      {segment.problems.map((p) => (
        <Alert key={p} type="warning" showIcon title={p} style={{ marginBottom: 16 }} />
      ))}

      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Contacts" value={segment.contacts} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Eligible recipients" value={segment.eligible} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Typography.Text type="secondary">Type</Typography.Text>
            <div style={{ marginTop: 8 }}>
              <KindTag kind={segment.kind} snapshotAt={segment.snapshotAt} />
            </div>
            {isStatic && segment.snapshotAt && (
              <Typography.Text
                type="secondary"
                style={{ fontSize: 13, display: 'block', marginTop: 4 }}
              >
                Contacts as of {formatDateTime(segment.snapshotAt)}
              </Typography.Text>
            )}
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic
              title="Owner"
              value={segment.ownerName}
              styles={{ content: { fontSize: 18 } }}
            />
          </Card>
        </Col>
      </Row>

      <Card>
        <Tabs
          items={[
            ...(hasPermission(AUDIENCE_PERMS.contactView)
              ? [{ key: 'contacts', label: 'Contacts', children: <Members segment={segment} /> }]
              : []),
            {
              key: 'rules',
              label: 'Conditions',
              children: fields.data ? (
                <RuleSummary rules={segment.definition} options={options} />
              ) : (
                <Skeleton active />
              ),
            },
            {
              key: 'activity',
              label: 'Activity',
              children: (
                <ActivityTimeline
                  load={loadActivity}
                  describe={segmentActivityText}
                  version={segment.version}
                />
              ),
            },
          ]}
        />
      </Card>
    </>
  );
}

function Members({ segment }: { segment: Segment }) {
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  useEffect(() => setPage(0), [q]);
  const key = `${segment.id}:${segment.version}:${segment.snapshotAt ?? ''}:${q}:${page}`;
  const members = useApiQuery(`segment:contacts:${key}`, (signal) =>
    segmentsApi.contacts(segment.id, q, page, PAGE_SIZE, signal),
  );
  return (
    <>
      <Flex style={{ marginBottom: 12 }}>
        <Input
          allowClear
          prefix={<SearchOutlined />}
          placeholder="Search by name, email or company"
          aria-label="Search the segment's contacts"
          value={search}
          maxLength={200}
          onChange={(e) => setSearch(e.target.value)}
          style={{ width: 320, maxWidth: '100%' }}
        />
      </Flex>
      {members.error ? (
        <ErrorState error={members.error} onRetry={members.reload} />
      ) : (
        <Table<SegmentContact>
          rowKey="id"
          size="middle"
          dataSource={members.data ?? []}
          loading={members.isLoading || members.isRefreshing}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: q ? 'No contacts match this search.' : 'No contacts match the conditions.',
          }}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: members.meta?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
          columns={[
            {
              title: 'Email',
              key: 'email',
              render: (_, c) => <Link to={`/contacts/${c.id}`}>{c.email}</Link>,
            },
            {
              title: 'Name',
              key: 'name',
              render: (_, c) => contactName({ ...c, email: '' }) || '—',
            },
            { title: 'Company', dataIndex: 'company', render: (v: string | null) => v ?? '—' },
            {
              title: 'Status',
              dataIndex: 'status',
              render: (s: string) => <StatusBadge status={s} />,
            },
            {
              title: 'Owner',
              dataIndex: 'ownerName',
              render: (v: string | null) => <OwnerPill name={v} />,
            },
          ]}
        />
      )}
    </>
  );
}
