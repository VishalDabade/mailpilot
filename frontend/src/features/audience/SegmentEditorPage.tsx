import {
  Alert,
  Button,
  Card,
  Col,
  Flex,
  Form,
  Input,
  Row,
  Segmented,
  Skeleton,
  Space,
  Statistic,
  Table,
  Typography,
} from 'antd';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { AUDIENCE_PERMS, contactName } from './api';
import {
  countConditions,
  emptyRules,
  isComplete,
  newCondition,
  KIND_HELP,
  KIND_LABELS,
  SEGMENT_MAX_CONDITIONS,
  segmentsApi,
  type RuleGroup,
  type Segment,
  type SegmentContact,
  type SegmentKind,
} from './segmentApi';
import { RuleEditor } from './SegmentRules';
import { useRuleOptions } from './segmentOptions';

/** Create a segment (/segments/new) or change one (/segments/:id/edit), with a live count. */
export function SegmentEditorPage() {
  const { id } = useParams();
  const loaded = useApiQuery(id ? `segment:${id}` : null, (signal) =>
    segmentsApi.get(id ?? '', signal),
  );
  if (id && loaded.error) {
    return (
      <>
        <PageHeader
          title="Edit segment"
          breadcrumb={[{ label: 'Segments', to: '/segments' }, { label: 'Edit' }]}
        />
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      </>
    );
  }
  if (id && !loaded.data) return <Skeleton active paragraph={{ rows: 8 }} />;
  return <Editor segment={loaded.data ?? null} key={loaded.data?.id ?? 'new'} />;
}

function Editor({ segment }: { segment: Segment | null }) {
  const navigate = useNavigate();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const fields = useApiQuery('segments:fields', (signal) => segmentsApi.fields(signal));
  const options = useRuleOptions(fields.data);
  const [name, setName] = useState(segment?.name ?? '');
  const [description, setDescription] = useState(segment?.description ?? '');
  const [kind, setKind] = useState<SegmentKind>(segment?.kind ?? 'DYNAMIC');
  const [rules, setRules] = useState<RuleGroup>(segment?.definition ?? emptyRules());
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [nameError, setNameError] = useState<string | null>(null);

  // a new segment starts with one condition, once the fields are known
  useEffect(() => {
    const first = fields.data?.[0];
    if (!segment && first && rules.conditions.length === 0) {
      setRules({ match: 'ALL', conditions: [newCondition(first)] });
    }
    // only when the fields arrive: later rule changes must not add the starting condition again
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [fields.data]);

  const conditions = countConditions(rules);
  const ready = conditions > 0 && isComplete(rules);
  const json = useDebouncedValue(ready ? JSON.stringify(rules) : '', 400);
  const preview = useApiQuery(json ? `segments:preview:${json}` : null, (signal) =>
    segmentsApi.preview(JSON.parse(json) as RuleGroup, signal),
  );

  const save = async () => {
    setSaveError(null);
    setNameError(null);
    if (!name.trim()) {
      setNameError('Give the segment a name');
      return;
    }
    setSaving(true);
    const input = {
      name: name.trim(),
      description: description.trim() || null,
      kind,
      definition: rules,
    };
    try {
      const saved = segment
        ? (await segmentsApi.update(segment.id, segment.version, input)).data
        : (await segmentsApi.create(input)).data;
      toast.success(segment ? `${saved.name} saved.` : `${saved.name} created.`);
      navigate(`/segments/${saved.id}`);
    } catch (err) {
      const message = err instanceof ApiError ? err.message : 'Could not save the segment.';
      if (err instanceof ApiError && err.code === 'SEGMENT_NAME_TAKEN') setNameError(message);
      else setSaveError(message);
      setSaving(false);
    }
  };

  const title = segment ? `Edit ${segment.name}` : 'New segment';
  const back = segment ? `/segments/${segment.id}` : '/segments';
  const count = preview.data?.count;

  return (
    <>
      <PageHeader
        title={title}
        subtitle="Pick contacts by rules on their details, custom fields, dates, location and membership."
        breadcrumb={[
          { label: 'Contacts', to: '/contacts' },
          { label: 'Segments', to: '/segments' },
          ...(segment ? [{ label: segment.name, to: back }] : []),
          { label: segment ? 'Edit' : 'New' },
        ]}
      />
      <Row gutter={[16, 16]}>
        <Col xs={24} xl={16}>
          <Card style={{ marginBottom: 16 }}>
            <Form layout="vertical" component="div">
              <Row gutter={16}>
                <Col xs={24} md={12}>
                  <Form.Item
                    label="Name"
                    htmlFor="segment-name"
                    required
                    validateStatus={nameError ? 'error' : undefined}
                    help={nameError ?? undefined}
                  >
                    <Input
                      id="segment-name"
                      value={name}
                      maxLength={100}
                      onChange={(e) => setName(e.target.value)}
                    />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Type" help={KIND_HELP[kind]}>
                    <Segmented<SegmentKind>
                      aria-label="Type"
                      value={kind}
                      options={(['DYNAMIC', 'STATIC'] as SegmentKind[]).map((k) => ({
                        value: k,
                        label: KIND_LABELS[k],
                      }))}
                      onChange={setKind}
                    />
                  </Form.Item>
                </Col>
              </Row>
              <Form.Item
                label="Description"
                htmlFor="segment-description"
                style={{ marginBottom: 0 }}
              >
                <Input.TextArea
                  id="segment-description"
                  value={description}
                  maxLength={500}
                  autoSize={{ minRows: 1, maxRows: 4 }}
                  onChange={(e) => setDescription(e.target.value)}
                />
              </Form.Item>
            </Form>
          </Card>
          <Card
            title="Conditions"
            extra={
              <Typography.Text type="secondary" className="tabular">
                {conditions} of {SEGMENT_MAX_CONDITIONS}
              </Typography.Text>
            }
          >
            {fields.error ? (
              <ErrorState error={fields.error} onRetry={fields.reload} />
            ) : !fields.data ? (
              <Skeleton active />
            ) : (
              <RuleEditor value={rules} onChange={setRules} options={options} />
            )}
            {segment?.problems.map((p) => (
              <Alert key={p} type="warning" showIcon title={p} style={{ marginTop: 12 }} />
            ))}
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <Card title="Who matches" style={{ position: 'sticky', top: 16 }}>
            {!ready ? (
              <Typography.Text type="secondary">
                {conditions === 0
                  ? 'Add a condition to see who matches.'
                  : 'Fill in every condition to see who matches.'}
              </Typography.Text>
            ) : preview.error ? (
              <Alert type="error" showIcon role="alert" title={preview.error.message} />
            ) : !count ? (
              <Skeleton active paragraph={{ rows: 3 }} />
            ) : (
              <Flex vertical gap={12} aria-live="polite">
                <Row gutter={16}>
                  <Col span={12}>
                    <Statistic title="Contacts" value={count.matching} />
                  </Col>
                  <Col span={12}>
                    <Statistic title="Can receive email" value={count.eligible} />
                  </Col>
                </Row>
                <Flex gap={6} wrap>
                  {Object.entries(count.byStatus)
                    .filter(([st, n]) => n > 0 && st !== 'SUBSCRIBED')
                    .map(([st, n]) => (
                      <Typography.Text key={st} type="secondary" style={{ fontSize: 13 }}>
                        {humanize(st)}: <span className="tabular">{n.toLocaleString()}</span>
                      </Typography.Text>
                    ))}
                </Flex>
                {hasPermission(AUDIENCE_PERMS.contactView) && (
                  <Table<SegmentContact>
                    size="small"
                    rowKey="id"
                    pagination={false}
                    dataSource={preview.data?.contacts ?? []}
                    loading={preview.isRefreshing}
                    locale={{ emptyText: 'No contacts match.' }}
                    columns={[
                      {
                        title: 'Contact',
                        key: 'contact',
                        render: (_, c) => (
                          <Flex vertical style={{ minWidth: 0 }}>
                            <Link to={`/contacts/${c.id}`}>{c.email}</Link>
                            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                              {contactName({ ...c, email: '' }) || ' '}
                            </Typography.Text>
                          </Flex>
                        ),
                      },
                      {
                        title: 'Status',
                        dataIndex: 'status',
                        render: (s: string) => <StatusBadge status={s} />,
                      },
                    ]}
                  />
                )}
                {count.matching > (preview.data?.contacts.length ?? 0) && (
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    Showing the first {preview.data?.contacts.length ?? 0}, by email.
                  </Typography.Text>
                )}
              </Flex>
            )}
          </Card>
        </Col>
      </Row>
      {saveError && (
        <Alert type="error" showIcon role="alert" title={saveError} style={{ marginTop: 16 }} />
      )}
      <Flex justify="end" style={{ marginTop: 16 }}>
        <Space>
          <Button onClick={() => navigate(back)}>Cancel</Button>
          <Button
            type="primary"
            loading={saving}
            disabled={conditions === 0}
            onClick={() => void save()}
          >
            {segment ? 'Save' : 'Create segment'}
          </Button>
        </Space>
      </Flex>
    </>
  );
}
