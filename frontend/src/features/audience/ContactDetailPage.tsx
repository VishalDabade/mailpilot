import {
  DeleteOutlined,
  EditOutlined,
  PlusOutlined,
  StopOutlined,
  SwapOutlined,
} from '@ant-design/icons';
import {
  Button,
  Card,
  Col,
  Descriptions,
  Flex,
  Popconfirm,
  Row,
  Select,
  Skeleton,
  Space,
  Table,
  Tabs,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { settingsApi } from '@/features/settings/api';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDate, formatDateTime, humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  addResultText,
  AUDIENCE_PERMS,
  contactName,
  contactsApi,
  customValueText,
  fieldsApi,
  groupAddResultText,
  groupsApi,
  listsApi,
  tagsApi,
  type Contact,
  type GroupRef,
  type ListRef,
  type StatusChange,
} from './api';
import { ChooseDialog } from './ChooseDialog';
import { ContactActivity } from './ContactActivity';
import { ContactFormDialog } from './ContactFormDialog';
import { StatusDialog } from './StatusDialog';
import { SuppressContactDialog } from './SuppressionDialogs';
import { SUPPRESSION_PERMS } from './suppressionApi';

const SOURCES: Record<Contact['source'], string> = {
  MANUAL: 'Added by hand',
  IMPORT: 'Import',
  FORM: 'Sign-up form',
  API: 'API',
};

/** One contact: attributes, custom values, tags, lists, groups, status with its history, and activity. */
export function ContactDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const loaded = useApiQuery(`contact:${id}`, (signal) => contactsApi.get(id, signal));
  const [contact, setContact] = useState<Contact | null>(null);
  const fields = useApiQuery('audience:fields', (signal) => fieldsApi.list(signal));
  const tags = useApiQuery('audience:tags', (signal) => tagsApi.list(signal));
  const options = useApiQuery('settings:options', (signal) => settingsApi.options(signal));
  const history = useApiQuery(
    contact ? `contact:${id}:status:${contact.version}` : null,
    (signal) => contactsApi.statusHistory(id, signal),
  );
  const [editing, setEditing] = useState(false);
  const [changingStatus, setChangingStatus] = useState(false);
  const [suppressing, setSuppressing] = useState(false);
  const [tagIds, setTagIds] = useState<string[]>([]);
  const [savingTags, setSavingTags] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [choosing, setChoosing] = useState<'list' | 'group' | null>(null);
  /** Counts list and group changes, which do not change the contact's version, so the timeline reloads. */
  const [listChanges, setListChanges] = useState(0);

  useEffect(() => {
    if (loaded.data) setContact(loaded.data);
  }, [loaded.data]);
  useEffect(() => {
    if (contact) setTagIds(contact.tags.map((t) => t.id));
  }, [contact]);

  const countryName = useMemo(() => {
    const names = new Map((options.data?.countries ?? []).map((c) => [c.value, c.label]));
    return (code: string | null) => (code ? (names.get(code) ?? code) : '—');
  }, [options.data]);

  const canEdit = hasPermission(AUDIENCE_PERMS.contactUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.contactDelete);
  const canSuppress = hasPermission(SUPPRESSION_PERMS.create);
  const seesLists = hasPermission(AUDIENCE_PERMS.listView);
  const seesGroups = hasPermission(AUDIENCE_PERMS.groupView);
  const canChangeGroups = hasPermission(AUDIENCE_PERMS.groupUpdate);
  const canChangeLists = hasPermission(AUDIENCE_PERMS.listUpdate);

  if (loaded.error && !contact) {
    return (
      <>
        <PageHeader
          title="Contact"
          breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Contact' }]}
        />
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      </>
    );
  }
  if (!contact) return <Skeleton active paragraph={{ rows: 8 }} />;

  const tagsChanged =
    tagIds.length !== contact.tags.length ||
    tagIds.some((t) => !contact.tags.some((c) => c.id === t));
  const saveTags = async () => {
    setSavingTags(true);
    try {
      setContact((await contactsApi.setTags(contact.id, tagIds)).data);
      toast.success('Tags saved.');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not save the tags.');
    } finally {
      setSavingTags(false);
    }
  };
  const remove = async () => {
    setDeleting(true);
    try {
      await contactsApi.remove(contact.id);
      toast.success('Contact deleted. It can be restored for 30 days.');
      navigate('/contacts');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the contact.');
      setDeleting(false);
    }
  };
  const listsChanged = async () => {
    setListChanges((n) => n + 1);
    try {
      setContact((await contactsApi.get(contact.id)).data);
    } catch {
      // the lists refresh on the next visit
    }
  };
  const takeOffList = async (l: ListRef) => {
    try {
      await listsApi.removeContacts(l.id, [contact.id]);
      toast.success(`Taken off ${l.name}.`);
      await listsChanged();
    } catch (err) {
      toast.error(
        err instanceof ApiError ? err.message : 'Could not take the contact off the list.',
      );
    }
  };
  const takeOutOfGroup = async (g: GroupRef) => {
    try {
      await groupsApi.removeContacts(g.id, [contact.id]);
      toast.success(`Taken out of ${g.name}.`);
      await listsChanged();
    } catch (err) {
      toast.error(
        err instanceof ApiError ? err.message : 'Could not take the contact out of the group.',
      );
    }
  };
  const settable = contact.status === 'SUBSCRIBED' || contact.status === 'UNSUBSCRIBED';
  const suppressed = ['BOUNCED', 'COMPLAINED', 'SUPPRESSED'].includes(contact.status);

  return (
    <>
      <PageHeader
        title={contactName(contact)}
        subtitle={contact.firstName || contact.lastName ? contact.email : undefined}
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: contactName(contact) }]}
        extra={
          <Space wrap>
            {canEdit &&
              (settable ? (
                <Button icon={<SwapOutlined />} onClick={() => setChangingStatus(true)}>
                  {contact.status === 'SUBSCRIBED' ? 'Unsubscribe' : 'Subscribe'}
                </Button>
              ) : (
                <Tooltip title="MailPilot sets this status; it cannot be changed by hand.">
                  <Button icon={<SwapOutlined />} disabled>
                    Change status
                  </Button>
                </Tooltip>
              ))}
            {canEdit && (
              <Button
                icon={<EditOutlined />}
                onClick={() => setEditing(true)}
                disabled={!fields.data}
              >
                Edit
              </Button>
            )}
            {canSuppress && (
              <Tooltip
                title={
                  suppressed
                    ? 'This address already gets no email'
                    : 'Put this address on the suppression list'
                }
              >
                <Button
                  icon={<StopOutlined />}
                  disabled={suppressed}
                  onClick={() => setSuppressing(true)}
                >
                  Suppress
                </Button>
              </Tooltip>
            )}
            {canDelete && (
              <Popconfirm
                title="Delete this contact?"
                description="It can be restored for 30 days, then it is removed for good."
                okText="Delete"
                okButtonProps={{ danger: true }}
                onConfirm={() => void remove()}
              >
                <Button danger icon={<DeleteOutlined />} loading={deleting}>
                  Delete
                </Button>
              </Popconfirm>
            )}
          </Space>
        }
      />

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={10}>
          <Card title="Details">
            <Descriptions column={1} size="small">
              <Descriptions.Item label="Status">
                <Space>
                  <StatusBadge status={contact.status} />
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    since {formatDate(contact.statusChangedAt)}
                  </Typography.Text>
                </Space>
              </Descriptions.Item>
              <Descriptions.Item label="Email">{contact.email}</Descriptions.Item>
              <Descriptions.Item label="Name">
                {[contact.firstName, contact.lastName].filter(Boolean).join(' ') || '—'}
              </Descriptions.Item>
              <Descriptions.Item label="Phone">{contact.phone ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="Company">{contact.company ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="Job title">{contact.jobTitle ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="Country">{countryName(contact.country)}</Descriptions.Item>
              <Descriptions.Item label="State">{contact.state ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="City">{contact.city ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="Date of birth">
                {contact.dateOfBirth ? formatDate(contact.dateOfBirth) : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="Source">{SOURCES[contact.source]}</Descriptions.Item>
              <Descriptions.Item label="Consent">
                {contact.consentAt ? formatDateTime(contact.consentAt) : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="Owner">{contact.ownerName}</Descriptions.Item>
              <Descriptions.Item label="Added">
                {formatDateTime(contact.createdAt)}
              </Descriptions.Item>
              <Descriptions.Item label="Last updated">
                {formatDateTime(contact.updatedAt)}
              </Descriptions.Item>
            </Descriptions>
          </Card>

          <Card title="Tags" style={{ marginTop: 16 }}>
            <Flex vertical gap={8}>
              <Select
                mode="multiple"
                aria-label="Tags"
                placeholder="No tags"
                disabled={!canEdit}
                value={tagIds}
                onChange={setTagIds}
                optionFilterProp="label"
                loading={tags.isLoading}
                options={(tags.data ?? []).map((t) => ({
                  value: t.id,
                  label: t.name,
                  title: t.name,
                }))}
              />
              {canEdit && tagsChanged && (
                <Flex gap={8} justify="flex-end">
                  <Button onClick={() => setTagIds(contact.tags.map((t) => t.id))}>Undo</Button>
                  <Button type="primary" loading={savingTags} onClick={() => void saveTags()}>
                    Save tags
                  </Button>
                </Flex>
              )}
            </Flex>
          </Card>

          {seesLists && (
            <Card
              title="Lists"
              style={{ marginTop: 16 }}
              extra={
                canChangeLists && (
                  <Button size="small" icon={<PlusOutlined />} onClick={() => setChoosing('list')}>
                    Add to list
                  </Button>
                )
              }
            >
              {contact.lists.length ? (
                <Flex gap={8} wrap aria-label="Lists of this contact">
                  {contact.lists.map((l) => (
                    <Tag
                      key={l.id}
                      closable={canChangeLists}
                      closeIcon={<span aria-label={`Take off ${l.name}`}>×</span>}
                      onClose={(e) => {
                        e.preventDefault();
                        void takeOffList(l);
                      }}
                      style={{ marginInlineEnd: 0 }}
                    >
                      <Link to={`/lists/${l.id}`} title={`Added ${formatDate(l.addedAt)}`}>
                        {l.name}
                      </Link>
                    </Tag>
                  ))}
                </Flex>
              ) : (
                <Typography.Text type="secondary">Not on any list.</Typography.Text>
              )}
            </Card>
          )}

          {seesGroups && (
            <Card
              title="Groups"
              style={{ marginTop: 16 }}
              extra={
                canChangeGroups && (
                  <Button size="small" icon={<PlusOutlined />} onClick={() => setChoosing('group')}>
                    Add to group
                  </Button>
                )
              }
            >
              {contact.groups.length ? (
                <Flex gap={8} wrap aria-label="Groups of this contact">
                  {contact.groups.map((g) => (
                    <Tag
                      key={g.id}
                      color={g.color === 'default' ? undefined : g.color}
                      closable={canChangeGroups}
                      closeIcon={<span aria-label={`Take out of ${g.name}`}>×</span>}
                      onClose={(e) => {
                        e.preventDefault();
                        void takeOutOfGroup(g);
                      }}
                      style={{ marginInlineEnd: 0 }}
                    >
                      <Link to={`/groups/${g.id}`} title={`Added ${formatDate(g.addedAt)}`}>
                        {g.name}
                      </Link>
                    </Tag>
                  ))}
                </Flex>
              ) : (
                <Typography.Text type="secondary">Not in any group.</Typography.Text>
              )}
            </Card>
          )}

          {(fields.data?.length ?? 0) > 0 && (
            <Card title="Custom fields" style={{ marginTop: 16 }}>
              <Descriptions column={1} size="small">
                {(fields.data ?? []).map((f) => (
                  <Descriptions.Item key={f.id} label={f.label}>
                    {customValueText(f, contact.custom[f.key])}
                  </Descriptions.Item>
                ))}
              </Descriptions>
            </Card>
          )}
        </Col>
        <Col xs={24} lg={14}>
          <Card>
            <Tabs
              items={[
                {
                  key: 'activity',
                  label: 'Activity',
                  children: (
                    <ContactActivity
                      contactId={contact.id}
                      fields={fields.data ?? []}
                      version={contact.version * 1000 + listChanges}
                    />
                  ),
                },
                {
                  key: 'status',
                  label: 'Status history',
                  children: (
                    <Table<StatusChange>
                      rowKey="id"
                      size="small"
                      pagination={false}
                      loading={history.isLoading}
                      dataSource={history.data ?? []}
                      scroll={{ x: 'max-content' }}
                      columns={[
                        {
                          title: 'When',
                          dataIndex: 'changedAt',
                          key: 'changedAt',
                          render: (iso: string) => (
                            <span className="tabular">{formatDateTime(iso)}</span>
                          ),
                        },
                        {
                          title: 'Change',
                          key: 'change',
                          render: (_: unknown, s) =>
                            s.fromStatus
                              ? `${humanize(s.fromStatus)} → ${humanize(s.toStatus)}`
                              : humanize(s.toStatus),
                        },
                        { title: 'Reason', dataIndex: 'reason', key: 'reason' },
                        { title: 'By', dataIndex: 'changedByName', key: 'by' },
                      ]}
                    />
                  ),
                },
              ]}
            />
          </Card>
        </Col>
      </Row>

      {editing && fields.data && (
        <ContactFormDialog
          contact={contact}
          fields={fields.data}
          countries={options.data?.countries ?? []}
          tags={[]}
          onClose={() => setEditing(false)}
          onDone={(c) => {
            setEditing(false);
            setContact(c);
          }}
        />
      )}
      {choosing === 'list' && (
        <ChooseDialog
          title="Add to a list"
          okText="Add to list"
          label="List"
          cacheKey="audience:lists:editable"
          load={(signal) => listsApi.all(true, signal)}
          onClose={() => setChoosing(null)}
          onChoose={async (list) => {
            const r = await listsApi.addContacts(list.id, [contact.id]);
            toast.success(addResultText(r.data, list.name));
            setChoosing(null);
            await listsChanged();
          }}
        />
      )}
      {choosing === 'group' && (
        <ChooseDialog
          title="Add to a group"
          okText="Add to group"
          label="Group"
          cacheKey="audience:groups:editable"
          load={(signal) => groupsApi.all(true, signal)}
          onClose={() => setChoosing(null)}
          onChoose={async (group) => {
            const r = await groupsApi.addContacts(group.id, [contact.id]);
            toast.success(groupAddResultText(r.data, group.name));
            setChoosing(null);
            await listsChanged();
          }}
        />
      )}
      {suppressing && (
        <SuppressContactDialog
          contactId={contact.id}
          email={contact.email}
          onClose={() => setSuppressing(false)}
          onDone={() => {
            setSuppressing(false);
            void contactsApi.get(contact.id).then((r) => setContact(r.data));
          }}
        />
      )}
      {changingStatus && (
        <StatusDialog
          contact={contact}
          onClose={() => setChangingStatus(false)}
          onDone={(c) => {
            setChangingStatus(false);
            setContact(c);
          }}
        />
      )}
    </>
  );
}
