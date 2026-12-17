import {
  AimOutlined,
  CopyOutlined,
  DeleteOutlined,
  DownloadOutlined,
  EditOutlined,
  UnorderedListOutlined,
  UserAddOutlined,
} from '@ant-design/icons';
import { Button, Card, Col, Popconfirm, Row, Skeleton, Space, Statistic, Tabs, Tag } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDate } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { ActivityTimeline } from './ActivityTimeline';
import { groupActivityText } from './activityText';
import { AddContactsDialog } from './AddContactsDialog';
import { AddListsDialog } from './AddListsDialog';
import { AudienceOverview } from './AudienceOverview';
import {
  AUDIENCE_PERMS,
  contactCount,
  groupAddResultText,
  groupsApi,
  type ContactGroup,
} from './api';
import { ChooseDialog } from './ChooseDialog';
import { ExportDialog } from './ExportDialog';
import { DuplicateGroupDialog } from './DuplicateGroupDialog';
import { GroupDialog } from './GroupDialog';
import { MemberContacts } from './MemberContacts';

/** One group: its settings and numbers, its contacts (add, from lists, take out, move) and activity. */
export function GroupDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const loaded = useApiQuery(`group:${id}`, (signal) => groupsApi.get(id, signal));
  const [group, setGroup] = useState<ContactGroup | null>(null);
  const [changes, setChanges] = useState(0);
  const [editing, setEditing] = useState(false);
  const [adding, setAdding] = useState(false);
  const [addingLists, setAddingLists] = useState(false);
  const [duplicating, setDuplicating] = useState(false);
  const [moving, setMoving] = useState<string[] | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    if (loaded.data) setGroup(loaded.data);
  }, [loaded.data]);

  const loadActivity = useCallback(
    (before?: string, signal?: AbortSignal) => groupsApi.activity(id, before, signal),
    [id],
  );

  /** After contacts were added, taken out or moved: fresh numbers, members and timeline. */
  const changed = async () => {
    setChanges((n) => n + 1);
    try {
      setGroup((await groupsApi.get(id)).data);
    } catch {
      // the numbers refresh on the next visit
    }
  };

  if (loaded.error && !group) {
    return (
      <>
        <PageHeader
          title="Group"
          breadcrumb={[
            { label: 'Contacts', to: '/contacts' },
            { label: 'Groups', to: '/groups' },
            { label: 'Group' },
          ]}
        />
        <ErrorState error={loaded.error} onRetry={loaded.reload} />
      </>
    );
  }
  if (!group) return <Skeleton active paragraph={{ rows: 8 }} />;

  const canEdit = hasPermission(AUDIENCE_PERMS.groupUpdate);
  const canDelete = hasPermission(AUDIENCE_PERMS.groupDelete);
  const canChangeMembers = canEdit && hasPermission(AUDIENCE_PERMS.contactView);
  const canAddLists = canChangeMembers && hasPermission(AUDIENCE_PERMS.listView);
  const canDuplicate =
    hasPermission(AUDIENCE_PERMS.groupCreate) && hasPermission(AUDIENCE_PERMS.contactView);

  const remove = async () => {
    setDeleting(true);
    try {
      await groupsApi.remove(group.id);
      toast.success(`${group.name} deleted. It can be restored for 30 days.`);
      navigate('/groups');
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the group.');
      setDeleting(false);
    }
  };
  const takeOut = async (ids: string[]) => {
    try {
      const r = await groupsApi.removeContacts(group.id, ids);
      toast.success(`${contactCount(r.data.removed)} taken out of ${group.name}.`);
      await changed();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not take the contacts out.');
    }
  };

  return (
    <>
      <PageHeader
        title={group.name}
        subtitle={group.description ?? undefined}
        breadcrumb={[
          { label: 'Contacts', to: '/contacts' },
          { label: 'Groups', to: '/groups' },
          { label: group.name },
        ]}
        extra={
          <Space wrap>
            {hasPermission(AUDIENCE_PERMS.contactView) && group.status === 'ACTIVE' && (
              <Button
                icon={<AimOutlined />}
                onClick={() => navigate(`/contacts/recipients?group=${group.id}`)}
              >
                Check recipients
              </Button>
            )}
            {hasPermission(AUDIENCE_PERMS.contactExport) && (
              <Button
                icon={<DownloadOutlined />}
                disabled={group.contacts === 0}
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
            {canAddLists && (
              <Button icon={<UnorderedListOutlined />} onClick={() => setAddingLists(true)}>
                Add from lists
              </Button>
            )}
            {canEdit && (
              <Button icon={<EditOutlined />} onClick={() => setEditing(true)}>
                Edit
              </Button>
            )}
            {canDuplicate && (
              <Button icon={<CopyOutlined />} onClick={() => setDuplicating(true)}>
                Duplicate
              </Button>
            )}
            {canDelete && (
              <Popconfirm
                title="Delete this group?"
                description="Its contacts stay. The group can be restored for 30 days."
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

      <Space wrap style={{ marginBottom: 16 }}>
        <StatusBadge status={group.status} />
        <Tag color={group.color === 'default' ? undefined : group.color}>
          {group.category ?? 'No category'}
        </Tag>
      </Space>

      <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Contacts" value={group.contacts} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic title="Subscribed" value={group.subscribed} />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic
              title="Created by"
              value={group.ownerName}
              styles={{ content: { fontSize: 18 } }}
            />
          </Card>
        </Col>
        <Col xs={12} md={6}>
          <Card>
            <Statistic
              title="Created"
              value={formatDate(group.createdAt)}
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
                  of={{ groupId: group.id }}
                  noun="group"
                  version={changes}
                  canChange={canChangeMembers}
                  onAdd={() => setAdding(true)}
                  onTakeOff={takeOut}
                  onMove={setMoving}
                />
              ),
            },
            {
              key: 'overview',
              label: 'Overview',
              children: (
                <AudienceOverview
                  kind="groups"
                  id={group.id}
                  version={changes}
                  inactive={group.status !== 'ACTIVE'}
                />
              ),
            },
            {
              key: 'activity',
              label: 'Activity',
              children: (
                <ActivityTimeline
                  load={loadActivity}
                  describe={groupActivityText}
                  version={group.version * 1000 + changes}
                />
              ),
            },
          ]}
        />
      </Card>

      {editing && (
        <GroupDialog
          group={group}
          onClose={() => setEditing(false)}
          onDone={(g) => {
            setEditing(false);
            setGroup(g);
          }}
        />
      )}
      {duplicating && (
        <DuplicateGroupDialog
          group={group}
          onClose={() => setDuplicating(false)}
          onDone={(copy) => {
            setDuplicating(false);
            navigate(`/groups/${copy.id}`);
          }}
        />
      )}
      {adding && (
        <AddContactsDialog
          title={`Add contacts to ${group.name}`}
          onClose={() => setAdding(false)}
          onAdd={async (ids) => {
            const r = await groupsApi.addContacts(group.id, ids);
            toast.success(groupAddResultText(r.data, group.name));
            setAdding(false);
            await changed();
          }}
        />
      )}
      {addingLists && (
        <AddListsDialog
          group={group}
          onClose={() => setAddingLists(false)}
          onDone={() => {
            setAddingLists(false);
            void changed();
          }}
        />
      )}
      {moving && (
        <ChooseDialog
          title={`Move ${contactCount(moving.length)}`}
          intro={`They are taken out of ${group.name} and put in the group you choose.`}
          okText="Move"
          label="Group"
          cacheKey="audience:groups:editable"
          load={(signal) => groupsApi.all(true, signal)}
          excludeId={group.id}
          onClose={() => setMoving(null)}
          onChoose={async (to) => {
            const r = await groupsApi.moveContacts(group.id, moving, to.id);
            toast.success(`${contactCount(r.data.moved)} moved to ${to.name}.`);
            setMoving(null);
            await changed();
          }}
        />
      )}
      {exporting && (
        <ExportDialog
          what={`Contacts of the group ${group.name}`}
          target={{ filter: { groupId: group.id, cf: [] } }}
          count={group.contacts}
          onClose={() => setExporting(false)}
        />
      )}
    </>
  );
}
