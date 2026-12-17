import { Col, Form, Row, Select, Typography } from 'antd';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { AUDIENCE_PERMS, groupsApi, listsApi } from './api';
import { RECIPIENT_MAX_CHOSEN, type RecipientSelection } from './recipientApi';
import { KIND_LABELS, SEGMENT_PERMS, segmentsApi } from './segmentApi';

type Key = keyof RecipientSelection;
type Option = { value: string; label: string; title: string; disabled?: boolean };

/**
 * Choose who receives: lists, groups and segments to send to, and ones to leave out. Campaigns use
 * the same picker. Inactive groups cannot be sent to (they can be left out).
 */
export function RecipientPicker({
  value,
  onChange,
}: {
  value: RecipientSelection;
  onChange: (next: RecipientSelection) => void;
}) {
  const { hasPermission } = useAuth();
  const canLists = hasPermission(AUDIENCE_PERMS.listView);
  const canGroups = hasPermission(AUDIENCE_PERMS.groupView);
  const lists = useApiQuery(canLists ? 'recipients:lists' : null, (signal) =>
    listsApi.all(false, signal),
  );
  const groups = useApiQuery(canGroups ? 'recipients:groups' : null, (signal) =>
    groupsApi.all(false, signal),
  );
  const canSegments = hasPermission(SEGMENT_PERMS.view);
  const segments = useApiQuery(canSegments ? 'recipients:segments' : null, (signal) =>
    segmentsApi.all(signal),
  );

  const set = (key: Key, ids: string[]) =>
    onChange({ ...value, [key]: ids.slice(0, RECIPIENT_MAX_CHOSEN) });
  const listOptions = (taken: string[]): Option[] =>
    (lists.data ?? [])
      .filter((l) => !taken.includes(l.id))
      .map((l) => ({ value: l.id, label: l.name, title: l.name }));
  const groupOptions = (taken: string[], sending: boolean): Option[] =>
    (groups.data ?? [])
      .filter((g) => !taken.includes(g.id))
      .map((g) => {
        const inactive = g.status !== 'ACTIVE';
        return {
          value: g.id,
          label: inactive ? `${g.name} (inactive)` : g.name,
          title: g.name,
          disabled: sending && inactive && !value.groups.includes(g.id),
        };
      });

  const segmentOptions = (taken: string[]): Option[] =>
    (segments.data ?? [])
      .filter((g) => !taken.includes(g.id))
      .map((g) => ({
        value: g.id,
        label: `${g.name} (${KIND_LABELS[g.kind].toLowerCase()})`,
        title: g.name,
      }));

  const select = (key: Key, label: string, options: Option[], busy: boolean) => (
    <Form.Item label={label} style={{ marginBottom: 12 }}>
      <Select
        mode="multiple"
        aria-label={label}
        placeholder="Choose"
        allowClear
        virtual={false}
        loading={busy}
        optionFilterProp="title"
        value={value[key]}
        options={options}
        onChange={(ids: string[]) => set(key, ids)}
        maxCount={RECIPIENT_MAX_CHOSEN}
      />
    </Form.Item>
  );

  return (
    <Form layout="vertical" component="div">
      <Row gutter={24}>
        <Col xs={24} lg={12}>
          <Typography.Title level={5} style={{ marginTop: 0 }}>
            Send to
          </Typography.Title>
          {canLists &&
            select('lists', 'Lists to send to', listOptions(value.excludeLists), lists.isLoading)}
          {canGroups &&
            select(
              'groups',
              'Groups to send to',
              groupOptions(value.excludeGroups, true),
              groups.isLoading,
            )}
          {canSegments &&
            select(
              'segments',
              'Segments to send to',
              segmentOptions(value.excludeSegments),
              segments.isLoading,
            )}
        </Col>
        <Col xs={24} lg={12}>
          <Typography.Title level={5} style={{ marginTop: 0 }}>
            Leave out
          </Typography.Title>
          {canLists &&
            select('excludeLists', 'Lists to leave out', listOptions(value.lists), lists.isLoading)}
          {canGroups &&
            select(
              'excludeGroups',
              'Groups to leave out',
              groupOptions(value.groups, false),
              groups.isLoading,
            )}
          {canSegments &&
            select(
              'excludeSegments',
              'Segments to leave out',
              segmentOptions(value.segments),
              segments.isLoading,
            )}
          <Typography.Paragraph type="secondary" style={{ fontSize: 13, marginBottom: 0 }}>
            Contacts in these never receive, even when they are also in one you send to.
          </Typography.Paragraph>
        </Col>
      </Row>
    </Form>
  );
}
