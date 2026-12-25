import { DownloadOutlined, InboxOutlined, ReloadOutlined, UploadOutlined } from '@ant-design/icons';
import {
  Button,
  Card,
  Flex,
  Progress,
  Space,
  Table,
  Tabs,
  Tooltip,
  Typography,
  Upload,
} from 'antd';
import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { downloadBlob } from '@/shared/ui/csv';
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS } from './api';
import { ExportDialog } from './ExportDialog';
import { ExportsCard } from './ExportsCard';
import {
  IMPORT_MAX_BYTES,
  IMPORT_PERMISSION,
  importPercent,
  importsApi,
  inProgress,
  type ContactImport,
} from './importApi';

const PAGE_SIZE = 20;

/** Upload a file to import, and the imports done so far. */
export function ImportsPage() {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const [uploading, setUploading] = useState(false);
  const canImport = hasPermission(IMPORT_PERMISSION);
  const canExport = hasPermission(AUDIENCE_PERMS.contactExport);
  const [params, setParams] = useSearchParams();
  // the Export tab when asked for, or when an export is pointed to (from its notification)
  const tab = params.get('tab') === 'export' || params.get('export') ? 'export' : 'import';
  const [exportingAll, setExportingAll] = useState(false);

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    canImport ? `imports:${page}` : null,
    (signal) => importsApi.history(page, PAGE_SIZE, signal),
  );

  const running = (data ?? []).some((i) => inProgress(i.status));
  useEffect(() => {
    if (!running) return undefined;
    const timer = window.setInterval(reload, 3000);
    return () => window.clearInterval(timer);
  }, [running, reload]);

  const sample = async (format: 'CSV' | 'XLSX') => {
    try {
      const blob = await importsApi.sample(format);
      downloadBlob(`contacts-import-sample.${format === 'CSV' ? 'csv' : 'xlsx'}`, blob);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not download the sample file.');
    }
  };

  const upload = async (file: File) => {
    const name = file.name.toLowerCase();
    if (!name.endsWith('.csv') && !name.endsWith('.xlsx')) {
      toast.error('Choose a .csv or .xlsx file.');
      return;
    }
    if (file.size > IMPORT_MAX_BYTES) {
      toast.error('The file is larger than 50 MB. Split it into smaller files.');
      return;
    }
    setUploading(true);
    try {
      const { data: created } = await importsApi.upload(file);
      navigate(`/contacts/imports/${created.id}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not upload the file.');
    } finally {
      setUploading(false);
    }
  };

  const importView = (
    <>
      <Typography.Paragraph type="secondary">
        Add or update contacts from a CSV or Excel file. You check which column is which field, then
        choose a list, group and tags; afterwards you can see and correct every rejected row.
      </Typography.Paragraph>
      {
        <Card style={{ marginBottom: 16 }}>
          <Upload.Dragger
            accept=".csv,.xlsx"
            multiple={false}
            showUploadList={false}
            disabled={uploading}
            beforeUpload={(file) => {
              void upload(file);
              return false;
            }}
          >
            <p className="ant-upload-drag-icon">
              <InboxOutlined />
            </p>
            <p className="ant-upload-text">
              {uploading ? 'Uploading…' : 'Click or drop a file here to import contacts'}
            </p>
            <p className="ant-upload-hint">
              A .csv file saved as UTF-8 (comma, semicolon or tab between values) or an Excel .xlsx
              file, up to 50 MB and 1,000,000 rows. The first row must name the columns, and one
              column must hold email addresses.
            </p>
          </Upload.Dragger>
          <Flex justify="space-between" align="flex-start" gap={16} wrap style={{ marginTop: 16 }}>
            <ul
              aria-label="How to fill the file"
              style={{
                margin: 0,
                paddingInlineStart: 18,
                color: 'var(--ant-color-text-secondary)',
              }}
            >
              <li>Email is required; one row per address.</li>
              <li>Country: a 2-letter code (IN) or the English name (India).</li>
              <li>Dates: YYYY-MM-DD, for example 1990-04-01.</li>
              <li>Tags: names separated by commas. Yes/no fields: yes or no.</li>
            </ul>
            <Space wrap>
              <Typography.Text type="secondary">Sample file:</Typography.Text>
              <Button
                aria-label="Download sample CSV"
                icon={<DownloadOutlined />}
                onClick={() => sample('CSV')}
              >
                CSV
              </Button>
              <Button
                aria-label="Download sample Excel"
                icon={<DownloadOutlined />}
                onClick={() => sample('XLSX')}
              >
                Excel
              </Button>
            </Space>
          </Flex>
        </Card>
      }
      {canImport && (
        <Card
          title="Imports"
          styles={{ body: { padding: 0 } }}
          extra={
            <Tooltip title="Refresh">
              <Button
                aria-label="Refresh"
                icon={<ReloadOutlined />}
                onClick={reload}
                loading={isRefreshing}
              />
            </Tooltip>
          }
        >
          {error && !data ? (
            <ErrorState error={error} onRetry={reload} />
          ) : (
            <Table<ContactImport>
              rowKey="id"
              dataSource={data ?? []}
              loading={isLoading}
              scroll={{ x: 'max-content' }}
              onRow={(i) => ({
                onClick: () => navigate(`/contacts/imports/${i.id}`),
                style: { cursor: 'pointer' },
              })}
              locale={{
                emptyText: isLoading ? (
                  <div style={{ height: 120 }} />
                ) : (
                  <EmptyState title="No imports yet." />
                ),
              }}
              pagination={{
                current: page + 1,
                pageSize: PAGE_SIZE,
                total: meta?.totalElements ?? 0,
                hideOnSinglePage: true,
                onChange: (p) => setPage(p - 1),
              }}
              columns={[
                {
                  title: 'File',
                  key: 'file',
                  render: (_, i) => (
                    <Typography.Text strong ellipsis style={{ maxWidth: 280 }}>
                      {i.fileName}
                    </Typography.Text>
                  ),
                },
                {
                  title: 'Status',
                  key: 'status',
                  render: (_, i) =>
                    inProgress(i.status) && i.totalRows ? (
                      <Flex vertical gap={2} style={{ width: 160 }}>
                        <StatusBadge status={i.status} />
                        <Progress percent={importPercent(i)} size="small" />
                      </Flex>
                    ) : (
                      <StatusBadge status={i.status} />
                    ),
                },
                {
                  title: 'Rows',
                  key: 'rows',
                  align: 'right',
                  render: (_, i) => (
                    <span className="tabular">{i.totalRows?.toLocaleString() ?? '—'}</span>
                  ),
                },
                {
                  title: 'Added',
                  dataIndex: 'created',
                  align: 'right',
                  render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
                },
                {
                  title: 'Updated',
                  dataIndex: 'updated',
                  align: 'right',
                  render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
                },
                {
                  title: 'Skipped',
                  dataIndex: 'skipped',
                  align: 'right',
                  render: (n: number) => <span className="tabular">{n.toLocaleString()}</span>,
                },
                {
                  title: 'Rejected',
                  dataIndex: 'failed',
                  align: 'right',
                  render: (n: number) => (
                    <Typography.Text type={n > 0 ? 'danger' : undefined} className="tabular">
                      {n.toLocaleString()}
                    </Typography.Text>
                  ),
                },
                { title: 'By', dataIndex: 'ownerName' },
                {
                  title: 'Uploaded',
                  dataIndex: 'createdAt',
                  render: (v: string) => formatDateTime(v),
                },
              ]}
            />
          )}
        </Card>
      )}
    </>
  );
  const exportView = (
    <>
      <Card style={{ marginBottom: 16 }}>
        <Flex justify="space-between" align="center" gap={16} wrap>
          <Typography.Text type="secondary" style={{ maxWidth: 640 }}>
            Download contacts as a CSV or Excel file, with the columns you choose. Export everyone
            here, or the contacts matching your filters from All contacts, or a list or a group from
            its page. Large exports are made in the background and listed below.
          </Typography.Text>
          <Button type="primary" icon={<DownloadOutlined />} onClick={() => setExportingAll(true)}>
            Export all contacts
          </Button>
        </Flex>
      </Card>
      <ExportsCard highlight={params.get('export') ?? undefined} />
    </>
  );

  return (
    <>
      <PageHeader
        title="Import / export"
        subtitle="Add contacts from CSV or Excel files, and download the exports made from the contact list, a list or a group. Large ones run in the background with a notification."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Import / export' }]}
      />
      {canImport && canExport ? (
        <Tabs
          activeKey={tab}
          onChange={(key) => {
            const next = new URLSearchParams(params);
            if (key === 'export') next.set('tab', 'export');
            else next.delete('tab');
            setParams(next, { replace: true });
          }}
          items={[
            {
              key: 'import',
              label: (
                <span>
                  <UploadOutlined aria-hidden /> Import contacts
                </span>
              ),
              children: importView,
            },
            {
              key: 'export',
              label: (
                <span>
                  <DownloadOutlined aria-hidden /> Export contacts
                </span>
              ),
              children: exportView,
            },
          ]}
        />
      ) : canImport ? (
        importView
      ) : (
        canExport && exportView
      )}
      {exportingAll && (
        <ExportDialog
          what="All contacts"
          target={{ filter: { cf: [] } }}
          onClose={() => setExportingAll(false)}
        />
      )}
    </>
  );
}
