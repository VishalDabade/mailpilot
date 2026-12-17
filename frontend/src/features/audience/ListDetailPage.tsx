import {
  AimOutlined,
  DeleteOutlined,
  DownloadOutlined,
  EditOutlined,
  UserAddOutlined,
} from '@ant-design/icons';
import { Button, Card, Col, Popconfirm, Row, Skeleton, Space, Statistic, Tabs } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDate } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { ActivityTimeline } from './ActivityTimeline';
import { AudienceOverview } from './AudienceOverview';
import { listActivityText } from './activityText';
import { AddContactsDialog } from './AddContactsDialog';
import { addResultText, AUDIENCE_PERMS, contactCount, listsApi, type ContactList } from './api';
import { ChooseDialog } from './ChooseDialog';
import { ExportDialog } from './ExportDialog';
import { ListDialog } from './ListDialog';
import { MemberContacts } from './MemberContacts';

/** One list: its numbers, its contacts (add, take off, move to another list) and its activity. */
export function ListDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const loaded = useApiQuery(`list:${id}`, (signal) => listsApi.get(id, signal));
  const [list, setList] = useState<ContactList | null>(null);
  const [changes, setChanges] = useState(0);
  const [editing, setEditing] = useState(false);
  const [adding, setAdding] = useState(false);
  const [moving, setMoving] = useState<string[] | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    if (loaded.data) setList(loaded.data);
  }, [loaded.data]);

  const loadActivity = useCallback(
    (before?: string, signal?: AbortSignal) => listsApi.activity(id, before, signal),
    [id],
  );

  /** After contacts were added, taken off or moved: fresh numbers, members and timeline. */
  const changed = async () => {
    setChanges((n) => n + 1);
    try {
      setList((await listsApi.get(id)).data);
    } catch {
      // the numbers refresh on the next visit
    }
  };

  if (loaded.error && !list) {
    return (
      <>
        <PageHeader
          title="List"
          breadcrumb={[
            { label: 'Contacts', to: '/contacts' },
            { label: 'Lists', to: '/lists' },
            { label: 'List' },
          ]}
        />
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      </>
    );
  }
  if (!list) return <Skeleton active paragraph={{ rows: 8 }} />;

  const canEdit = hasPermission(AUDIENCE_PERMS.listUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.listDelete);
  const canChangeMembers = canEdit && hasPermission(AUDIENCE_PERMS.contactView);

  const remove = async () => {
    setDeleting(true);
    try {
      await listsApi.remove(list.id);
      toast.success(`${list.name} deleted. It can be restored for 30 days.`);
      navigate('/lists');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the list.');
      setDeleting(false);
    }
  };
  const takeOff = async (ids: string[]) => {
    try {
      const r = await listsApi.removeContacts(list.id, ids);
      toast.success(`${contactCount(r.data.removed)} taken off ${list.name}.`);
      await changed();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not take the contacts off.');
    }
  };

  return (
    <>
      <PageHeader
        title={list.name}
        subtitle={list.description ?? undefined}
        breadcrumb={[
          { label: 'Contacts', to: '/contacts' },
          { label: 'Lists', to: '/lists' },
          { label: list.name },
        ]}
        extra={
          <Space wrap>
            {hasPermission(AUDIENCE_PERMS.contactView) && (
              <Button
                icon={<AimOutlined />}
                onClick={() => navigate(`/contacts/recipients?list=${list.id}`)}
              >
                Check recipients
              </Button>
            )}
            {hasPermission(AUDIENCE_PERMS.contactExport) && (
              <Button
                icon={<DownloadOutlined />}
                disabled={list.contacts === 0}
                onClick={() => setExporting(true)}
              >
                Export
              </Button>
            )}
            {canChangeMembers && (
              <Button type="primary" icon={<UserAddOutlined />} onClick={() => setAdding(true)}>
                Add contacts
              </Button>
            )}
            {canEdit && (
              <Button icon={<EditOutlined />} onClick={() => setEditing(true)}>
                Edit
              </Button>
            )}
            {canDelete && (
              <Popconfirm
                title="Delete this list?"
                description="Its contacts stay. The list can be restored for 30 days."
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

      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Contacts" value={list.contacts} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Subscribed" value={list.subscribed} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic
              title="Owner"
              value={list.ownerName}
              styles={{ content: { fontSize: 18 } }}
            />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic
              title="Created"
              value={formatDate(list.createdAt)}
              styles={{ content: { fontSize: 18 } }}
            />
          </Card>
        </Col>
      </Row>

      <Card>
        <Tabs
          items={[
            {
              key: 'contacts',
              label: 'Contacts',
              children: (
                <MemberContacts
                  of={{ listId: list.id }}
                  noun="list"
                  version={changes}
                  canChange={canChangeMembers}
                  onAdd={() => setAdding(true)}
                  onTakeOff={takeOff}
                  onMove={setMoving}
                />
              ),
            },
            {
              key: 'overview',
              label: 'Overview',
              children: <AudienceOverview kind="lists" id={list.id} version={changes} />,
            },
            {
              key: 'activity',
              label: 'Activity',
              children: (
                <ActivityTimeline
                  load={loadActivity}
                  describe={listActivityText}
                  version={list.version * 1000 + changes}
                />
              ),
            },
          ]}
        />
      </Card>

      {editing && (
        <ListDialog
          list={list}
          onClose={() => setEditing(false)}
          onDone={(l) => {
            setEditing(false);
            setList(l);
          }}
        />
      )}
      {adding && (
        <AddContactsDialog
          title={`Add contacts to ${list.name}`}
          onClose={() => setAdding(false)}
          onAdd={async (ids) => {
            const r = await listsApi.addContacts(list.id, ids);
            toast.success(addResultText(r.data, list.name));
            setAdding(false);
            await changed();
          }}
        />
      )}
      {moving && (
        <ChooseDialog
          title={`Move ${contactCount(moving.length)}`}
          intro={`They are taken off ${list.name} and put on the list you choose.`}
          okText="Move"
          label="List"
          cacheKey="audience:lists:editable"
          load={(signal) => listsApi.all(true, signal)}
          excludeId={list.id}
          onClose={() => setMoving(null)}
          onChoose={async (to) => {
            const r = await listsApi.moveContacts(list.id, moving, to.id);
            toast.success(`${contactCount(r.data.moved)} moved to ${to.name}.`);
            setMoving(null);
            await changed();
          }}
        />
      )}
      {exporting && (
        <ExportDialog
          what={`Contacts of the list ${list.name}`}
          target={{ filter: { listId: list.id, cf: [] } }}
          count={list.contacts}
          onClose={() => setExporting(false)}
        />
      )}
    </>
  );
}
