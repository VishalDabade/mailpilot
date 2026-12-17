import {
  DownloadOutlined,
  HistoryOutlined,
  PlusOutlined,
  ReloadOutlined,
  SearchOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Input,
  Progress,
  Select,
  Space,
  Table,
  Tooltip,
  Typography,
  theme,
} from 'antd';
import type { SorterResult } from 'antd/es/table/interface';
import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  AddSuppressionDialog,
  ImportSuppressionDialog,
  LiftDialog,
  SuppressionHistoryDrawer,
} from './SuppressionDialogs';
import {
  REASON_LABELS,
  reasonLabel,
  SOURCE_LABELS,
  SUPPRESS_AT_ONCE,
  SUPPRESSION_PERMS,
  SUPPRESSION_REASONS,
  suppressionsApi,
  type Suppression,
  type SuppressionImport,
  type SuppressionQuery,
} from './suppressionApi';

const PAGE_SIZE = 20;

/** Recent suppression imports, with progress while one is being read. */
function ImportsCard({ highlight, version }: { highlight?: string; version: number }) {
  const { token } = theme.useToken();
  const { data, reload } = useApiQuery(`suppression:imports:${version}`, (signal) =>
    suppressionsApi.imports(0, 5, signal),
  );
  const running = (data ?? []).some((i) => i.status === 'QUEUED' || i.status === 'RUNNING');
  useEffect(() => {
    if (!running) return undefined;
    const timer = window.setInterval(reload, 3000);
    return () => window.clearInterval(timer);
  }, [running, reload]);
  if (!data || data.length === 0) return null;
  return (
    <Card
      title="Recent imports"
      size="small"
      style={{ marginTop: 16 }}
      styles={{ body: { padding: 0 } }}
    >
      <Table<SuppressionImport>
        rowKey="id"
        size="small"
        pagination={false}
        dataSource={data}
        scroll={{ x: 'max-content' }}
        onRow={(i) => ({
          style: i.id === highlight ? { background: token.colorPrimaryBg } : undefined,
        })}
        columns={[
          { title: 'File', dataIndex: 'fileName' },
          {
            title: 'Status',
            key: 'status',
            render: (_, i) =>
              i.status === 'RUNNING' ? (
                <div style={{ width: 140 }}>
                  <StatusBadge status={i.status} />
                  <Progress size="small" percent={99} status="active" showInfo={false} />
                </div>
              ) : (
                <Tooltip title={i.message ?? undefined}>
                  <span>
                    <StatusBadge status={i.status} />
                  </span>
                </Tooltip>
              ),
          },
          {
            title: 'Result',
            key: 'result',
            render: (_, i) =>
              `${i.added.toLocaleString()} added · ${i.already.toLocaleString()} already · ${i.invalid.toLocaleString()} not valid`,
          },
          {
            title: 'Not valid (first rows)',
            key: 'invalid',
            render: (_, i) =>
              i.invalidSample.length
                ? i.invalidSample
                    .slice(0, 3)
                    .map((r) => `row ${r.row}: ${r.value || '(empty)'}`)
                    .join('; ')
                : '—',
          },
          { title: 'By', dataIndex: 'ownerName' },
          { title: 'Started', dataIndex: 'createdAt', render: (v: string) => formatDateTime(v) },
        ]}
      />
    </Card>
  );
}

/** Deliverability → Suppression list: addresses that never get marketing email. */
export function SuppressionPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const [params] = useSearchParams();
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [reason, setReason] = useState<string | undefined>();
  const [source, setSource] = useState<string | undefined>();
  const [page, setPage] = useState(0);
  const [sort, setSort] = useState<Pick<SuppressionQuery, 'sort' | 'direction'>>({
    sort: 'createdAt',
    direction: 'desc',
  });
  const [chosen, setChosen] = useState<string[]>([]);
  const [adding, setAdding] = useState(false);
  const [importing, setImporting] = useState(false);
  const [lifting, setLifting] = useState<string[] | null>(null);
  const [historyOf, setHistoryOf] = useState<string | null>(null);
  const [imports, setImports] = useState(0);
  const [exporting, setExporting] = useState(false);
  const canCreate = hasPermission(SUPPRESSION_PERMS.create);
  const canLift = hasPermission(SUPPRESSION_PERMS.remove);
  const canImport = hasPermission(SUPPRESSION_PERMS.import);
  const canExport = hasPermission(SUPPRESSION_PERMS.export);

  const query: SuppressionQuery = { page, size: PAGE_SIZE, q, reason, source, ...sort };
  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    `suppressions:${JSON.stringify(query)}`,
    (signal) => suppressionsApi.list(query, signal),
  );
  useEffect(() => setPage(0), [q, reason, source]);
  const filtered = Boolean(q || reason || source);

  const changed = () => {
    setChosen([]);
    reload();
  };
  const exportCsv = async () => {
    setExporting(true);
    try {
      const blob = await suppressionsApi.exportCsv({ q, reason, source, ...sort });
      downloadBlob(`suppression-list-${new Date().toISOString().slice(0, 10)}.csv`, blob);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not export the list.');
    } finally {
      setExporting(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Suppression list"
        subtitle="Addresses that never get marketing email, whatever list or group they are in: hard bounces, spam complaints, invalid addresses and those blocked by hand. Their contacts' status follows the list."
        breadcrumb={[{ label: 'Deliverability' }, { label: 'Suppression list' }]}
        extra={
          <Space wrap>
            {canExport && (
              <Button
                icon={<DownloadOutlined />}
                loading={exporting}
                onClick={() => void exportCsv()}
              >
                Export
              </Button>
            )}
            {canImport && (
              <Button icon={<UploadOutlined />} onClick={() => setImporting(true)}>
                Import file
              </Button>
            )}
            {canCreate && (
              <Button type="primary" icon={<PlusOutlined />} onClick={() => setAdding(true)}>
                Suppress addresses
              </Button>
            )}
          </Space>
        }
      />
      <Card styles={{ body: { padding: 0 } }}>
        <Flex gap={8} wrap style={{ padding: 16 }} align="center">
          <Input
            allowClear
            prefix={<SearchOutlined />}
            placeholder="Search addresses"
            aria-label="Search addresses"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 260 }}
          />
          <Select
            allowClear
            placeholder="Reason"
            aria-label="Filter by reason"
            style={{ width: 170 }}
            value={reason}
            onChange={setReason}
            options={SUPPRESSION_REASONS.map((r) => ({ value: r, label: REASON_LABELS[r] }))}
          />
          <Select
            allowClear
            placeholder="Added by way of"
            aria-label="Filter by source"
            style={{ width: 170 }}
            value={source}
            onChange={setSource}
            options={Object.entries(SOURCE_LABELS).map(([value, label]) => ({ value, label }))}
          />
          <div style={{ flex: 1 }} />
          {chosen.length > 0 && canLift && (
            <>
              <Typography.Text>{chosen.length.toLocaleString()} chosen</Typography.Text>
              <Button danger onClick={() => setLifting(chosen)}>
                Lift chosen
              </Button>
              <Button onClick={() => setChosen([])}>Clear</Button>
            </>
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
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<Suppression>
            rowKey="email"
            dataSource={data ?? []}
            loading={isLoading}
            scroll={{ x: 'max-content' }}
            rowSelection={
              canLift
                ? {
                    selectedRowKeys: chosen,
                    preserveSelectedRowKeys: true,
                    onChange: (keys) => setChosen((keys as string[]).slice(0, SUPPRESS_AT_ONCE)),
                  }
                : undefined
            }
            onChange={(_, __, sorter) => {
              const s = (Array.isArray(sorter) ? sorter[0] : sorter) as
                | SorterResult<Suppression>
                | undefined;
              if (s?.order && (s.columnKey === 'email' || s.columnKey === 'createdAt')) {
                setSort({ sort: s.columnKey, direction: s.order === 'ascend' ? 'asc' : 'desc' });
              } else {
                setSort({ sort: 'createdAt', direction: 'desc' });
              }
            }}
            locale={{
              emptyText: isLoading ? (
                <div style={{ height: 120 }} />
              ) : (
                <EmptyState
                  title={
                    filtered
                      ? 'No suppressed address matches.'
                      : 'No suppressed addresses yet. Bounces and complaints are added here automatically once campaigns are sent.'
                  }
                />
              ),
            }}
            pagination={{
              current: page + 1,
              pageSize: PAGE_SIZE,
              total: meta?.totalElements ?? 0,
              hideOnSinglePage: true,
              showSizeChanger: false,
              showTotal: (n) => `${n.toLocaleString()} addresses`,
              onChange: (p) => setPage(p - 1),
            }}
            columns={[
              {
                title: 'Email',
                dataIndex: 'email',
                key: 'email',
                sorter: true,
                sortOrder:
                  sort.sort === 'email' ? (sort.direction === 'asc' ? 'ascend' : 'descend') : null,
              },
              {
                title: 'Reason',
                dataIndex: 'reason',
                render: (r: string) => reasonLabel(r),
              },
              {
                title: 'Added by way of',
                dataIndex: 'source',
                render: (s: string) => SOURCE_LABELS[s] ?? s,
              },
              {
                title: 'Note',
                dataIndex: 'note',
                render: (n: string | null) => n ?? '—',
              },
              {
                title: 'Added',
                dataIndex: 'createdAt',
                key: 'createdAt',
                sorter: true,
                sortOrder:
                  sort.sort === 'createdAt'
                    ? sort.direction === 'asc'
                      ? 'ascend'
                      : 'descend'
                    : null,
                render: (v: string) => formatDateTime(v),
              },
              { title: 'By', dataIndex: 'createdByName' },
              {
                title: '',
                key: 'actions',
                align: 'right',
                render: (_, s) => (
                  <Space>
                    <Tooltip title="History">
                      <Button
                        size="small"
                        aria-label={`History of ${s.email}`}
                        icon={<HistoryOutlined />}
                        onClick={() => setHistoryOf(s.email)}
                      />
                    </Tooltip>
                    {canLift && (
                      <Button size="small" onClick={() => setLifting([s.email])}>
                        Lift
                      </Button>
                    )}
                  </Space>
                ),
              },
            ]}
          />
        )}
      </Card>
      {canImport && <ImportsCard highlight={params.get('import') ?? undefined} version={imports} />}

      {adding && (
        <AddSuppressionDialog
          onClose={() => setAdding(false)}
          onDone={() => {
            setAdding(false);
            changed();
          }}
        />
      )}
      {importing && (
        <ImportSuppressionDialog
          onClose={() => setImporting(false)}
          onDone={() => {
            setImporting(false);
            setImports((n) => n + 1);
            changed();
          }}
        />
      )}
      {lifting && (
        <LiftDialog
          emails={lifting}
          onClose={() => setLifting(null)}
          onDone={() => {
            setLifting(null);
            changed();
          }}
        />
      )}
      {historyOf && (
        <SuppressionHistoryDrawer email={historyOf} onClose={() => setHistoryOf(null)} />
      )}
    </>
  );
}
