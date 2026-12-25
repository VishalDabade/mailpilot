import { DeleteOutlined, DownloadOutlined, EditOutlined, StopOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Col,
  Descriptions,
  Flex,
  Popconfirm,
  Progress,
  Radio,
  Row,
  Select,
  Space,
  Statistic,
  Steps,
  Table,
  Typography,
} from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { downloadBlob } from '@/shared/ui/csv';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS, fieldsApi, groupsApi, listsApi, tagsApi } from './api';
import { RejectedRowsDrawer } from './RejectedRows';
import {
  fileSizeText,
  importPercent,
  importResultText,
  importTargets,
  importsApi,
  inProgress,
  type ContactImport,
  type ImportChoices,
} from './importApi';

const CRUMBS = [
  { label: 'Contacts', to: '/contacts' },
  { label: 'Import / export', to: '/contacts/imports' },
];

/** One import: the matching and settings steps before it starts, then its progress and result. */
export function ImportPage() {
  const { id = '' } = useParams();
  const { data, error, isLoading, reload } = useApiQuery(`import:${id}`, (signal) =>
    importsApi.get(id, signal),
  );

  const running = data ? inProgress(data.status) : false;
  useEffect(() => {
    if (!running) return undefined;
    const timer = window.setInterval(reload, 2000);
    return () => window.clearInterval(timer);
  }, [running, reload]);

  if (error && !data) {
    return (
      <>
        <PageHeader title="Import" breadcrumb={[...CRUMBS, { label: 'Import' }]} />
        <ErrorState error={error} onRetry={reload} />
      </>
    );
  }
  if (isLoading || !data) return <Card loading />;
  return data.status === 'UPLOADED' ? (
    <ImportWizard imp={data} onStarted={reload} />
  ) : (
    <ImportProgress imp={data} onChanged={reload} />
  );
}

// ---- before the start

function ImportWizard({ imp, onStarted }: { imp: ContactImport; onStarted: () => void }) {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const canUpdate = hasPermission(AUDIENCE_PERMS.contactUpdate);
  const canList = hasPermission(AUDIENCE_PERMS.listUpdate);
  const canGroup = hasPermission(AUDIENCE_PERMS.groupUpdate);
  const canTag = hasPermission(AUDIENCE_PERMS.tagView);

  const fields = useApiQuery(
    hasPermission(AUDIENCE_PERMS.fieldView) ? 'audience:fields' : null,
    (signal) => fieldsApi.list(signal),
  );
  const lists = useApiQuery(canList ? 'lists:all:editable' : null, (signal) =>
    listsApi.all(true, signal),
  );
  const groups = useApiQuery(canGroup ? 'groups:all:editable' : null, (signal) =>
    groupsApi.all(true, signal),
  );
  const tags = useApiQuery(canTag ? 'audience:tags' : null, (signal) => tagsApi.list(signal));

  const [step, setStep] = useState(0);
  const [mapping, setMapping] = useState<Record<string, string>>(imp.mapping);
  const [duplicates, setDuplicates] = useState<'SKIP' | 'UPDATE'>('SKIP');
  const [status, setStatus] = useState<'SUBSCRIBED' | 'UNSUBSCRIBED'>('SUBSCRIBED');
  const [consent, setConsent] = useState(false);
  const [listId, setListId] = useState<string>();
  const [groupId, setGroupId] = useState<string>();
  const [tagIds, setTagIds] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const contactForm = useApiQuery('audience:contact-form', (signal) => fieldsApi.form(signal));
  const targets = useMemo(() => importTargets(fields.data ?? []), [fields.data]);
  const used = new Set(Object.values(mapping));
  // Required fields follow the contact form settings (built-in and custom).
  const missingRequired = (contactForm.data ?? []).filter(
    (f) => f.required && !f.locked && !used.has(f.kind === 'CUSTOM' ? `custom:${f.key}` : f.key),
  );
  const emailMapped = used.has('email');

  const choose = (column: number, target?: string) => {
    setMapping((m) => {
      const next = { ...m };
      if (target) next[String(column)] = target;
      else delete next[String(column)];
      return next;
    });
  };

  const start = async () => {
    const choices: ImportChoices = {
      mapping,
      duplicates,
      status,
      consent: status === 'SUBSCRIBED' && consent,
      listId,
      groupId,
      tagIds,
    };
    setBusy(true);
    try {
      await importsApi.start(imp.id, choices);
      toast.success('Import started. You can leave this page; you will get a notification.');
      onStarted();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not start the import.');
    } finally {
      setBusy(false);
    }
  };

  const discard = async () => {
    try {
      await importsApi.discard(imp.id);
      navigate('/contacts/imports');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not discard the import.');
    }
  };

  return (
    <>
      <PageHeader
        title={`Import ${imp.fileName}`}
        subtitle={`${fileSizeText(imp.fileSize)} · ${imp.columns.length} columns`}
        breadcrumb={[...CRUMBS, { label: imp.fileName }]}
        tags={<StatusBadge status={imp.status} />}
        extra={
          <Popconfirm
            title="Discard this upload?"
            description="The file is removed and nothing is imported."
            okText="Discard"
            onConfirm={discard}
          >
            <Button icon={<DeleteOutlined />}>Discard</Button>
          </Popconfirm>
        }
      />
      <Steps
        current={step + 1}
        style={{ marginBottom: 20 }}
        items={[
          { title: 'Upload' },
          { title: 'Match columns' },
          { title: 'Settings' },
          { title: 'Import' },
        ]}
      />
      {step === 0 ? (
        <Card
          title="Match the file's columns to contact fields"
          extra={
            <Typography.Text type="secondary">
              Columns left on “Don’t import” are ignored.
            </Typography.Text>
          }
        >
          {!emailMapped && (
            <Alert
              type="info"
              showIcon
              style={{ marginBottom: 12 }}
              title="Choose the column that holds the email addresses."
            />
          )}
          {missingRequired.length > 0 && (
            <Alert
              type="warning"
              showIcon
              style={{ marginBottom: 12 }}
              title={`Every contact needs ${missingRequired.map((f) => f.label).join(', ')}. Choose the column that holds it.`}
            />
          )}
          <Table
            rowKey="index"
            pagination={false}
            scroll={{ x: 'max-content' }}
            dataSource={imp.columns.map((name, index) => ({ name, index }))}
            columns={[
              {
                title: 'Column in the file',
                dataIndex: 'name',
                render: (name: string) => <Typography.Text strong>{name}</Typography.Text>,
              },
              {
                title: 'First values',
                key: 'sample',
                render: (_, c) => (
                  <Typography.Text type="secondary" ellipsis style={{ maxWidth: 320 }}>
                    {imp.sample
                      .map((row) => row[c.index])
                      .filter((v) => v)
                      .slice(0, 3)
                      .join(' · ') || '—'}
                  </Typography.Text>
                ),
              },
              {
                title: 'Import into',
                key: 'target',
                render: (_, c) => (
                  <Select
                    allowClear
                    showSearch
                    optionFilterProp="label"
                    aria-label={`Import ${c.name} into`}
                    placeholder="Don’t import"
                    value={mapping[String(c.index)]}
                    onChange={(v?: string) => choose(c.index, v)}
                    options={targets.map((t) => ({
                      ...t,
                      title: t.label,
                      disabled: used.has(t.value) && mapping[String(c.index)] !== t.value,
                    }))}
                    style={{ width: 260 }}
                    virtual={false}
                  />
                ),
              },
            ]}
          />
          <Flex justify="flex-end" style={{ marginTop: 16 }}>
            <Button
              type="primary"
              disabled={!emailMapped || missingRequired.length > 0}
              onClick={() => setStep(1)}
            >
              Next
            </Button>
          </Flex>
        </Card>
      ) : (
        <Card title="Settings">
          <Space orientation="vertical" size={20} style={{ width: '100%' }}>
            <div>
              <Typography.Title level={5}>Addresses that are already contacts</Typography.Title>
              <Radio.Group
                value={duplicates}
                onChange={(e) => setDuplicates(e.target.value as 'SKIP' | 'UPDATE')}
              >
                <Space orientation="vertical">
                  <Radio value="SKIP">Skip them: leave those contacts as they are</Radio>
                  <Radio value="UPDATE" disabled={!canUpdate}>
                    Update them: fill in the values from the file (empty cells change nothing)
                  </Radio>
                </Space>
              </Radio.Group>
              <Typography.Paragraph type="secondary" style={{ margin: '4px 0 0' }}>
                An import never changes whether a known contact is subscribed.
              </Typography.Paragraph>
            </div>
            <div>
              <Typography.Title level={5}>New contacts are</Typography.Title>
              <Radio.Group
                value={status}
                onChange={(e) => setStatus(e.target.value as 'SUBSCRIBED' | 'UNSUBSCRIBED')}
              >
                <Space orientation="vertical">
                  <Radio value="SUBSCRIBED">Subscribed</Radio>
                  <Radio value="UNSUBSCRIBED">Unsubscribed</Radio>
                </Space>
              </Radio.Group>
              {status === 'SUBSCRIBED' && (
                <div style={{ marginTop: 8 }}>
                  <Checkbox checked={consent} onChange={(e) => setConsent(e.target.checked)}>
                    Everyone in this file agreed to receive email from us
                  </Checkbox>
                </div>
              )}
            </div>
            <Row gutter={16}>
              {canList && (
                <Col xs={24} md={8}>
                  <Typography.Title level={5}>Add to a list</Typography.Title>
                  <Select
                    allowClear
                    showSearch
                    optionFilterProp="label"
                    aria-label="List"
                    placeholder="No list"
                    value={listId}
                    onChange={(v?: string) => setListId(v)}
                    options={(lists.data ?? []).map((l) => ({
                      value: l.id,
                      label: l.name,
                      title: l.name,
                    }))}
                    style={{ width: '100%' }}
                  />
                </Col>
              )}
              {canGroup && (
                <Col xs={24} md={8}>
                  <Typography.Title level={5}>Add to a group</Typography.Title>
                  <Select
                    allowClear
                    showSearch
                    optionFilterProp="label"
                    aria-label="Group"
                    placeholder="No group"
                    value={groupId}
                    onChange={(v?: string) => setGroupId(v)}
                    options={(groups.data ?? []).map((g) => ({
                      value: g.id,
                      label: g.name,
                      title: g.name,
                    }))}
                    style={{ width: '100%' }}
                  />
                </Col>
              )}
              {canTag && (
                <Col xs={24} md={8}>
                  <Typography.Title level={5}>Tag them</Typography.Title>
                  <Select
                    mode="multiple"
                    allowClear
                    optionFilterProp="label"
                    aria-label="Tags"
                    placeholder="No tags"
                    value={tagIds}
                    maxCount={20}
                    onChange={(v: string[]) => setTagIds(v)}
                    options={(tags.data ?? []).map((t) => ({
                      value: t.id,
                      label: t.name,
                      title: t.name,
                    }))}
                    style={{ width: '100%' }}
                  />
                </Col>
              )}
            </Row>
            <Typography.Text type="secondary">
              Every contact in the file, new or known, goes on the list and group and gets the tags.
            </Typography.Text>
          </Space>
          <Flex justify="space-between" style={{ marginTop: 20 }}>
            <Button onClick={() => setStep(0)}>Back</Button>
            <Button
              type="primary"
              loading={busy}
              disabled={status === 'SUBSCRIBED' && !consent}
              onClick={start}
            >
              Start import
            </Button>
          </Flex>
        </Card>
      )}
    </>
  );
}

// ---- after the start

function ImportProgress({ imp, onChanged }: { imp: ContactImport; onChanged: () => void }) {
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [busy, setBusy] = useState(false);
  const [correcting, setCorrecting] = useState(false);
  const fields = useApiQuery(
    imp.failed > 0 && hasPermission(AUDIENCE_PERMS.fieldView) ? 'audience:fields' : null,
    (signal) => fieldsApi.list(signal),
  );
  const running = inProgress(imp.status);

  const cancel = async () => {
    setBusy(true);
    try {
      await importsApi.cancel(imp.id);
      onChanged();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not stop the import.');
    } finally {
      setBusy(false);
    }
  };

  const download = async () => {
    try {
      const blob = await importsApi.errors(imp.id);
      downloadBlob(`${imp.fileName.replace(/\.[A-Za-z0-9]+$/, '')} - rejected rows.csv`, blob);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not download the rejected rows.');
    }
  };

  const tally = (label: string, value: number, danger = false) => (
    <Col xs={12} md={6}>
      <Statistic
        title={label}
        value={value}
        styles={danger && value > 0 ? { content: { color: 'var(--ant-color-error)' } } : undefined}
      />
    </Col>
  );

  return (
    <>
      <PageHeader
        title={`Import ${imp.fileName}`}
        subtitle={
          running ? 'Running in the background. You can leave this page.' : importResultText(imp)
        }
        breadcrumb={[...CRUMBS, { label: imp.fileName }]}
        tags={<StatusBadge status={imp.status} />}
        extra={
          <Space wrap>
            {imp.failed > 0 && !running && (
              <Button type="primary" icon={<EditOutlined />} onClick={() => setCorrecting(true)}>
                Correct rejected rows
              </Button>
            )}
            {imp.failed > 0 && (
              <Button icon={<DownloadOutlined />} onClick={download}>
                Download rejected rows
              </Button>
            )}
            {running && !imp.cancelRequested && (
              <Popconfirm
                title="Stop this import?"
                description="Contacts already imported stay."
                okText="Stop import"
                onConfirm={cancel}
              >
                <Button danger icon={<StopOutlined />} loading={busy}>
                  Stop import
                </Button>
              </Popconfirm>
            )}
          </Space>
        }
      />
      {imp.status === 'FAILED' && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          title="The import could not be completed"
          description={imp.message}
        />
      )}
      {imp.cancelRequested && running && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="Stopping after the rows being imported now…"
        />
      )}
      <Card style={{ marginBottom: 16 }}>
        <Progress
          percent={importPercent(imp)}
          status={imp.status === 'FAILED' ? 'exception' : running ? 'active' : undefined}
          aria-label="Progress"
        />
        <Typography.Text type="secondary" className="tabular">
          {imp.totalRows === null
            ? imp.status === 'QUEUED'
              ? 'Waiting to start…'
              : 'Counting rows…'
            : `${imp.processedRows.toLocaleString()} of ${imp.totalRows.toLocaleString()} rows`}
        </Typography.Text>
        <Row gutter={16} style={{ marginTop: 16 }}>
          {tally('Added', imp.created)}
          {tally('Updated', imp.updated)}
          {tally('Skipped', imp.skipped)}
          {tally('Rejected', imp.failed, true)}
        </Row>
        {(imp.skipped > 0 || imp.failed > 0) && !running && (
          <Typography.Paragraph type="secondary" style={{ margin: '12px 0 0', fontSize: 13 }}>
            {imp.skipped > 0 &&
              'Skipped rows are addresses already in your contacts (you chose to leave known addresses as they are) or repeated in the file: nothing is wrong with them. '}
            {imp.failed > 0 &&
              'Rejected rows have a problem, such as an invalid email address: see why and correct them with Correct rejected rows.'}
          </Typography.Paragraph>
        )}
      </Card>
      {correcting && (
        <RejectedRowsDrawer
          importId={imp.id}
          fileName={imp.fileName}
          fields={fields.data ?? []}
          onClose={() => setCorrecting(false)}
        />
      )}
      <Card title="Details">
        <Descriptions
          column={{ xs: 1, md: 2 }}
          items={[
            {
              key: 'file',
              label: 'File',
              children: `${imp.fileName} (${fileSizeText(imp.fileSize)})`,
            },
            { key: 'by', label: 'Started by', children: imp.ownerName },
            {
              key: 'known',
              label: 'Known addresses',
              children: imp.duplicates === 'UPDATE' ? 'Updated' : 'Skipped',
            },
            {
              key: 'new',
              label: 'New contacts',
              children: imp.contactStatus === 'SUBSCRIBED' ? 'Subscribed' : 'Unsubscribed',
            },
            { key: 'list', label: 'List', children: imp.list?.name ?? '—' },
            { key: 'group', label: 'Group', children: imp.group?.name ?? '—' },
            { key: 'started', label: 'Started', children: formatDateTime(imp.startedAt) || '—' },
            { key: 'finished', label: 'Ended', children: formatDateTime(imp.finishedAt) || '—' },
          ]}
        />
      </Card>
    </>
  );
}
