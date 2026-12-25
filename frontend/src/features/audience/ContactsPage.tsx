import { tagColor } from '@/shared/ui/tones';
import {
  ClearOutlined,
  DeleteOutlined,
  DownOutlined,
  UpOutlined,
  DownloadOutlined,
  FilterOutlined,
  HistoryOutlined,
  PlusOutlined,
  ReloadOutlined,
  SearchOutlined,
  SettingOutlined,
  TagsOutlined,
  TeamOutlined,
  UnorderedListOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import {
  Badge,
  Button,
  Card,
  Checkbox,
  Dropdown,
  Flex,
  Input,
  Select,
  Space,
  Table,
  Tag,
  Tooltip,
  Typography,
  theme,
  type TableColumnsType,
  type TablePaginationConfig,
} from 'antd';
import type { SorterResult, SortOrder } from 'antd/es/table/interface';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { settingsApi } from '@/features/settings/api';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { formatDate, formatDateTime, humanize } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { EmptyState, ErrorState } from '@/shared/ui/states';
import { OwnerPill, PersonCell } from '@/shared/ui/PersonCell';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import {
  addResultText,
  AUDIENCE_PERMS,
  contactFilterParams,
  CONTACT_STATUSES,
  contactCount,
  contactName,
  contactsApi,
  customConditionText,
  customValueText,
  fieldsApi,
  groupAddResultText,
  groupsApi,
  listsApi,
  MAX_CONTACTS_AT_ONCE,
  type ContactRow,
  type ContactSort,
} from './api';
import { BulkActionDialog } from './BulkActionDialog';
import { SUPPRESSION_PERMS } from './suppressionApi';
import { BULK_ACTIONS, BULK_MAX, type BulkActionType } from './bulkApi';
import { ChooseDialog } from './ChooseDialog';
import { ExportDialog } from './ExportDialog';
import { ContactFormDialog } from './ContactFormDialog';
import { PAGE_SIZES, readContactQuery } from './contactQuery';
import { CustomConditionDialog } from './CustomConditionDialog';

const COLUMNS_KEY = 'mailpilot.contacts.columns';

/** Columns a person can show or hide; "contact" and "status" are always shown. */
const OPTIONAL = [
  { key: 'tags', label: 'Tags' },
  { key: 'company', label: 'Company' },
  { key: 'jobTitle', label: 'Job title' },
  { key: 'phone', label: 'Phone' },
  { key: 'country', label: 'Country' },
  { key: 'state', label: 'State' },
  { key: 'city', label: 'City' },
  { key: 'owner', label: 'Owner' },
  { key: 'createdAt', label: 'Added' },
  { key: 'updatedAt', label: 'Last updated' },
];
const DEFAULT_COLUMNS = ['tags', 'company', 'country', 'createdAt'];

function readColumns(): string[] {
  try {
    const saved = JSON.parse(localStorage.getItem(COLUMNS_KEY) ?? 'null') as unknown;
    return Array.isArray(saved)
      ? saved.filter((c): c is string => typeof c === 'string')
      : DEFAULT_COLUMNS;
  } catch {
    return DEFAULT_COLUMNS;
  }
}

/** All contacts: search, filters (also on custom fields), sorting, chosen columns, add, put on a list. */
export function ContactsPage() {
  const { hasPermission } = useAuth();
  const { token } = theme.useToken();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const query = readContactQuery(params);
  const [search, setSearch] = useState(query.q ?? '');
  const debouncedSearch = useDebouncedValue(search.trim());
  const [adding, setAdding] = useState(false);
  const [addingCondition, setAddingCondition] = useState(false);
  // open at first when one of the advanced filters is set (from a link or a page reload)
  const [advanced, setAdvanced] = useState(
    () => !!(query.tagId || query.groupId || query.country || query.ownerId || query.cf.length),
  );
  const [shown, setShown] = useState<string[]>(readColumns);
  const [selected, setSelected] = useState<string[]>([]);
  const [choosing, setChoosing] = useState<'list' | 'group' | null>(null);
  const [exporting, setExporting] = useState<'filtered' | 'chosen' | null>(null);
  /** Every contact the filters find is chosen, not only the ticked rows: for these filters only. */
  const [allFor, setAllFor] = useState<string | null>(null);
  const [bulkAction, setBulkAction] = useState<BulkActionType | null>(null);
  const toast = useToast();

  useEffect(() => {
    try {
      localStorage.setItem(COLUMNS_KEY, JSON.stringify(shown));
    } catch {
      // remembered columns are a convenience only
    }
  }, [shown]);

  const update = (changes: Record<string, string | number | undefined>, resetPage = true) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) {
      if (v === undefined || v === '') next.delete(k);
      else next.set(k, String(v));
    }
    if (resetPage) next.delete('page');
    setParams(next, { replace: true });
  };
  const setConditions = (cf: string[]) => {
    const next = new URLSearchParams(params);
    next.delete('cf');
    cf.forEach((c) => next.append('cf', c));
    next.delete('page');
    setParams(next, { replace: true });
  };

  useEffect(() => {
    if (debouncedSearch !== (query.q ?? '')) update({ q: debouncedSearch || undefined });
    // run for a new debounced search text only; `update` and `query` are new on every render
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedSearch]);

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    JSON.stringify(query),
    (signal) => contactsApi.list(query, signal),
  );
  const fields = useApiQuery('audience:fields', (signal) => fieldsApi.list(signal));
  const filters = useApiQuery('audience:contact-filters', (signal) => contactsApi.filters(signal));
  const options = useApiQuery('settings:options', (signal) => settingsApi.options(signal));
  const seesLists = hasPermission(AUDIENCE_PERMS.listView);
  const lists = useApiQuery(seesLists ? 'audience:lists:all' : null, (signal) =>
    listsApi.all(false, signal),
  );
  const seesGroups = hasPermission(AUDIENCE_PERMS.groupView);
  const groups = useApiQuery(seesGroups ? 'audience:groups:all' : null, (signal) =>
    groupsApi.all(false, signal),
  );
  const countryName = useMemo(() => {
    const names = new Map((options.data?.countries ?? []).map((c) => [c.value, c.label]));
    return (code: string | null) => (code ? (names.get(code) ?? code) : '—');
  }, [options.data]);

  const order = (column: ContactSort): SortOrder =>
    query.sort === column ? (query.direction === 'asc' ? 'ascend' : 'descend') : null;
  const sortable = (key: ContactSort) => ({ sorter: true, sortOrder: order(key) });

  const customColumns: TableColumnsType<ContactRow> = (fields.data ?? [])
    .filter((f) => shown.includes(`custom:${f.key}`))
    .map((f) => ({
      title: f.label,
      key: `custom:${f.key}`,
      render: (_: unknown, c) => customValueText(f, c.custom[f.key]),
    }));

  const allColumns: TableColumnsType<ContactRow> = [
    {
      title: 'Contact',
      key: 'email',
      ...sortable('email'),
      render: (_: unknown, c) => (
        <PersonCell name={contactName(c)} detail={c.email} to={`/contacts/${c.id}`} />
      ),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      ...sortable('status'),
      width: 150,
      render: (status: string) => <StatusBadge status={status} />,
    },
    {
      title: 'Tags',
      key: 'tags',
      render: (_: unknown, c) => (
        <Flex gap={4} wrap>
          {c.tags.map((t) => (
            <Tag key={t.id} color={tagColor(t.color)} style={{ marginInlineEnd: 0 }}>
              {t.name}
            </Tag>
          ))}
        </Flex>
      ),
    },
    { title: 'Company', dataIndex: 'company', key: 'company', ...sortable('company') },
    { title: 'Job title', dataIndex: 'jobTitle', key: 'jobTitle', ...sortable('jobTitle') },
    { title: 'Phone', dataIndex: 'phone', key: 'phone' },
    {
      title: 'Country',
      dataIndex: 'country',
      key: 'country',
      ...sortable('country'),
      render: (code: string | null) => countryName(code),
    },
    { title: 'State', dataIndex: 'state', key: 'state', ...sortable('state') },
    { title: 'City', dataIndex: 'city', key: 'city', ...sortable('city') },
    {
      title: 'Owner',
      dataIndex: 'ownerName',
      key: 'owner',
      render: (name: string | null) => <OwnerPill name={name} />,
    },
    {
      title: 'Added',
      dataIndex: 'createdAt',
      key: 'createdAt',
      ...sortable('createdAt'),
      render: (iso: string) => (
        <Tooltip title={formatDateTime(iso)}>
          <span className="tabular">{formatDate(iso)}</span>
        </Tooltip>
      ),
    },
    {
      title: 'Last updated',
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      ...sortable('updatedAt'),
      render: (iso: string) => (
        <Tooltip title={formatDateTime(iso)}>
          <span className="tabular">{formatDate(iso)}</span>
        </Tooltip>
      ),
    },
  ];
  const columns = [
    ...allColumns.filter(
      (c) => ['email', 'status'].includes(String(c.key)) || shown.includes(String(c.key)),
    ),
    ...customColumns,
  ];

  const onTableChange = (
    pagination: TablePaginationConfig,
    _filters: unknown,
    sorter: SorterResult<ContactRow> | SorterResult<ContactRow>[],
  ) => {
    const s = Array.isArray(sorter) ? sorter[0] : sorter;
    const sortField = s?.order ? (s.columnKey as ContactSort) : undefined;
    const direction = s?.order === 'descend' ? 'desc' : 'asc';
    const size = pagination.pageSize ?? query.size;
    const sortChanged =
      (sortField ?? 'createdAt') !== query.sort ||
      (sortField ? direction : 'desc') !== query.direction;
    const page = size !== query.size || sortChanged ? 1 : (pagination.current ?? 1);
    update(
      {
        page: page > 1 ? page : undefined,
        size: size === 20 ? undefined : size,
        sort: sortField,
        dir: sortField ? direction : undefined,
      },
      false,
    );
  };

  const filtered = Boolean(
    query.q ||
      query.status ||
      query.tagId ||
      query.listId ||
      query.groupId ||
      query.country ||
      query.ownerId ||
      query.cf.length,
  );
  const clearFilters = () => {
    setSearch('');
    const next = new URLSearchParams(params);
    ['q', 'status', 'tag', 'list', 'group', 'country', 'owner', 'cf', 'page'].forEach((k) =>
      next.delete(k),
    );
    setParams(next, { replace: true });
  };
  // the less used filters, folded under "Advanced filters"; shown while one of them is set
  const advancedActive =
    [query.tagId, query.groupId, query.country, query.ownerId].filter(Boolean).length +
    query.cf.length;
  const advancedOpen = advanced;
  const total = meta?.totalElements ?? 0;
  const canAdd = hasPermission(AUDIENCE_PERMS.contactCreate);
  const canPutOnList = hasPermission(AUDIENCE_PERMS.listUpdate);
  const canPutInGroup = hasPermission(AUDIENCE_PERMS.groupUpdate);
  const canExport = hasPermission(AUDIENCE_PERMS.contactExport);
  const canBulk = hasPermission(AUDIENCE_PERMS.contactBulk);
  const canChoose = canPutOnList || canPutInGroup || canExport || canBulk;
  const bulkChoices = BULK_ACTIONS.filter((a) => {
    if (a.value === 'OWNER') return hasPermission(AUDIENCE_PERMS.contactAssign);
    if (a.value === 'DELETE') return hasPermission(AUDIENCE_PERMS.contactDelete);
    if (a.value === 'SUPPRESS') return hasPermission(SUPPRESSION_PERMS.create);
    if (a.group === 'Lists') return canPutOnList;
    if (a.group === 'Groups') return canPutInGroup;
    return true;
  });
  const filterKey = JSON.stringify(contactFilterParams(query));
  const allMatching = allFor === filterKey;
  const setAllMatching = (on: boolean) => setAllFor(on ? filterKey : null);
  const chosenCount = allMatching ? total : selected.length;
  const clearChoice = () => {
    setSelected([]);
    setAllMatching(false);
  };
  const pageRows = Math.min((data ?? []).length, query.size);
  const columnChoices = [
    ...OPTIONAL,
    ...(fields.data ?? []).map((f) => ({ key: `custom:${f.key}`, label: f.label })),
  ];

  return (
    <>
      <PageHeader
        title="All contacts"
        subtitle="Everyone you can send email to, with their status, tags and custom fields."
        breadcrumb={[{ label: 'Contacts' }, { label: 'All contacts' }]}
        extra={
          <Space wrap>
            {(hasPermission(AUDIENCE_PERMS.fieldView) || hasPermission(AUDIENCE_PERMS.tagView)) && (
              <Button icon={<TagsOutlined />} onClick={() => navigate('/contacts/fields')}>
                Fields & tags
              </Button>
            )}
            {canExport && (
              <Button
                icon={<DownloadOutlined />}
                onClick={() => setExporting('filtered')}
                disabled={!meta || total === 0}
              >
                Export
              </Button>
            )}
            {hasPermission(AUDIENCE_PERMS.contactImport) && (
              <Button icon={<UploadOutlined />} onClick={() => navigate('/contacts/imports')}>
                Import
              </Button>
            )}
            {canBulk && (
              <Button icon={<HistoryOutlined />} onClick={() => navigate('/contacts/bulk')}>
                Bulk actions
              </Button>
            )}
            {hasPermission(AUDIENCE_PERMS.contactDelete) && (
              <Button icon={<DeleteOutlined />} onClick={() => navigate('/contacts/deleted')}>
                Deleted
              </Button>
            )}
            {canAdd && (
              <Button
                type="primary"
                icon={<PlusOutlined />}
                onClick={() => setAdding(true)}
                disabled={!fields.data}
              >
                Add contact
              </Button>
            )}
          </Space>
        }
      />

      <Card styles={{ body: { padding: 0 } }}>
        <Flex
          gap={12}
          wrap
          align="center"
          role="search"
          style={{ padding: 16, borderBottom: `1px solid ${token.colorBorderSecondary}` }}
        >
          <Input
            allowClear
            prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
            placeholder="Search by email, name or company"
            aria-label="Search contacts"
            value={search}
            maxLength={100}
            onChange={(e) => setSearch(e.target.value)}
            style={{ width: 280, maxWidth: '100%' }}
          />
          <Select
            allowClear
            aria-label="Status"
            placeholder="All statuses"
            value={query.status}
            onChange={(v?: string) => update({ status: v })}
            options={CONTACT_STATUSES.map((s) => ({
              value: s,
              label: humanize(s),
              title: humanize(s),
            }))}
            style={{ width: 160 }}
          />
          {seesLists && (
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              aria-label="List"
              placeholder="All lists"
              value={query.listId}
              onChange={(v?: string) => update({ list: v })}
              options={(lists.data ?? []).map((l) => ({
                value: l.id,
                label: l.name,
                title: l.name,
              }))}
              style={{ width: 170 }}
            />
          )}
          <Badge count={advancedActive} size="small" offset={[-4, 4]}>
            <Button
              icon={<FilterOutlined />}
              aria-expanded={advancedOpen}
              aria-controls="contact-advanced-filters"
              onClick={() => setAdvanced((v) => !v)}
            >
              Advanced filters {advancedOpen ? <UpOutlined /> : <DownOutlined />}
            </Button>
          </Badge>
          {filtered && (
            <Button icon={<ClearOutlined />} onClick={clearFilters}>
              Clear all filters
            </Button>
          )}
          <div style={{ flex: 1 }} />
          <Space size={12}>
            {canChoose && (selected.length > 0 || allMatching) && (
              <Space size={8} wrap>
                <Typography.Text
                  aria-live="polite"
                  style={{ color: token.colorPrimary, fontWeight: 500 }}
                >
                  {allMatching
                    ? `All ${total.toLocaleString()} matching contacts chosen`
                    : `${selected.length.toLocaleString()} chosen`}
                </Typography.Text>
                {canBulk &&
                  !allMatching &&
                  selected.length >= pageRows &&
                  total > selected.length &&
                  total <= BULK_MAX && (
                    <Button type="link" onClick={() => setAllMatching(true)}>
                      Choose all {total.toLocaleString()} that match
                    </Button>
                  )}
                {canBulk && (
                  <Dropdown
                    trigger={['click']}
                    menu={{
                      items: bulkChoices.map((a, i) => ({
                        key: a.value,
                        label: a.label,
                        danger: a.value === 'DELETE' || a.value === 'SUPPRESS',
                        ...(i > 0 && bulkChoices[i - 1]?.group !== a.group
                          ? { style: { borderTop: '1px solid rgba(5,5,5,0.06)' } }
                          : {}),
                      })),
                      onClick: ({ key }) => setBulkAction(key as BulkActionType),
                    }}
                  >
                    <Button type="primary">
                      Bulk actions <DownOutlined />
                    </Button>
                  </Dropdown>
                )}
                {!allMatching && canPutOnList && (
                  <Button icon={<UnorderedListOutlined />} onClick={() => setChoosing('list')}>
                    Add to list
                  </Button>
                )}
                {!allMatching && canPutInGroup && (
                  <Button icon={<TeamOutlined />} onClick={() => setChoosing('group')}>
                    Add to group
                  </Button>
                )}
                {canExport && (
                  <Button
                    icon={<DownloadOutlined />}
                    onClick={() => setExporting(allMatching ? 'filtered' : 'chosen')}
                  >
                    Export
                  </Button>
                )}
                <Button type="link" onClick={clearChoice}>
                  Clear
                </Button>
              </Space>
            )}
            {meta && (
              <Typography.Text type="secondary" className="tabular" aria-live="polite">
                {total.toLocaleString()} {total === 1 ? 'contact' : 'contacts'}
              </Typography.Text>
            )}
            <Dropdown
              trigger={['click']}
              placement="bottomRight"
              popupRender={() => (
                <Card size="small" title="Columns" style={{ width: 220 }}>
                  <Checkbox.Group
                    value={shown}
                    onChange={(v) => setShown(v as string[])}
                    style={{ display: 'flex', flexDirection: 'column', gap: 6 }}
                    options={columnChoices.map((c) => ({ value: c.key, label: c.label }))}
                  />
                </Card>
              )}
            >
              <Button aria-label="Choose columns" icon={<SettingOutlined />} />
            </Dropdown>
            <Tooltip title="Refresh">
              <Button
                aria-label="Refresh"
                icon={<ReloadOutlined />}
                onClick={reload}
                loading={isRefreshing}
              />
            </Tooltip>
          </Space>
        </Flex>

        {advancedOpen && (
          <Flex
            id="contact-advanced-filters"
            gap={12}
            wrap
            align="center"
            role="group"
            aria-label="Advanced filters"
            style={{
              padding: '12px 16px',
              borderBottom: `1px solid ${token.colorBorderSecondary}`,
              background: token.colorFillQuaternary,
            }}
          >
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              aria-label="Tag"
              placeholder="All tags"
              value={query.tagId}
              onChange={(v?: string) => update({ tag: v })}
              options={(filters.data?.tags ?? []).map((t) => ({
                value: t.id,
                label: t.name,
                title: t.name,
              }))}
              style={{ width: 160 }}
            />
            {seesGroups && (
              <Select
                allowClear
                showSearch
                optionFilterProp="label"
                aria-label="Group"
                placeholder="All groups"
                value={query.groupId}
                onChange={(v?: string) => update({ group: v })}
                options={(groups.data ?? []).map((g) => ({
                  value: g.id,
                  label: g.name,
                  title: g.name,
                }))}
                style={{ width: 170 }}
              />
            )}
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              aria-label="Country"
              placeholder="All countries"
              value={query.country}
              onChange={(v?: string) => update({ country: v })}
              options={(filters.data?.countries ?? []).map((c) => ({
                value: c,
                label: countryName(c),
                title: countryName(c),
              }))}
              style={{ width: 170 }}
            />
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              aria-label="Owner"
              placeholder="All owners"
              value={query.ownerId}
              onChange={(v?: string) => update({ owner: v })}
              options={(filters.data?.owners ?? []).map((o) => ({
                value: o.id,
                label: o.name,
                title: o.name,
              }))}
              style={{ width: 170 }}
            />
            <Button
              icon={<FilterOutlined />}
              onClick={() => setAddingCondition(true)}
              disabled={!fields.data?.length}
            >
              Custom field filter
            </Button>
          </Flex>
        )}

        {query.cf.length > 0 && (
          <Flex gap={8} wrap style={{ padding: '12px 16px 0' }} aria-label="Custom field filters">
            {query.cf.map((c) => (
              <Tag
                key={c}
                closable
                closeIcon={
                  <span aria-label={`Remove filter ${customConditionText(c, fields.data ?? [])}`}>
                    ×
                  </span>
                }
                onClose={() => setConditions(query.cf.filter((x) => x !== c))}
              >
                {customConditionText(c, fields.data ?? [])}
              </Tag>
            ))}
          </Flex>
        )}

        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <>
            {error && <ErrorState error={error} onRetry={reload} compact />}
            <Table<ContactRow>
              rowKey="id"
              columns={columns}
              dataSource={(data ?? []).slice(0, query.size)}
              loading={isLoading || isRefreshing}
              onChange={onTableChange}
              rowSelection={
                canChoose
                  ? {
                      selectedRowKeys: selected,
                      preserveSelectedRowKeys: true,
                      onChange: (keys) => {
                        setAllMatching(false);
                        setSelected(keys.map(String).slice(0, MAX_CONTACTS_AT_ONCE));
                      },
                    }
                  : undefined
              }
              showSorterTooltip={{ target: 'sorter-icon' }}
              scroll={{ x: 'max-content' }}
              onRow={(c) => ({
                onClick: (e) => {
                  if ((e.target as HTMLElement).closest('a,button')) return;
                  navigate(`/contacts/${c.id}`);
                },
                style: { cursor: 'pointer' },
              })}
              locale={{
                emptyText: isLoading ? (
                  <div style={{ height: 160 }} />
                ) : (
                  <EmptyState
                    title={filtered ? 'No contacts match these filters.' : 'No contacts yet.'}
                  >
                    {filtered ? (
                      <Button onClick={clearFilters}>Clear filters</Button>
                    ) : (
                      canAdd && (
                        <Button
                          type="primary"
                          onClick={() => setAdding(true)}
                          disabled={!fields.data}
                        >
                          Add the first contact
                        </Button>
                      )
                    )}
                  </EmptyState>
                ),
              }}
              pagination={{
                current: query.page + 1,
                pageSize: query.size,
                total,
                showSizeChanger: true,
                pageSizeOptions: PAGE_SIZES,
                showQuickJumper: (meta?.totalPages ?? 0) > 5,
                showTotal: (all, [from, to]) =>
                  `${from.toLocaleString()}–${to.toLocaleString()} of ${all.toLocaleString()} contacts`,
                locale: { items_per_page: '/ page' },
                placement: ['bottomEnd'],
                style: { padding: '0 16px' },
              }}
            />
          </>
        )}
      </Card>

      {adding && fields.data && (
        <ContactFormDialog
          fields={fields.data}
          countries={options.data?.countries ?? []}
          tags={filters.data?.tags ?? []}
          onClose={() => setAdding(false)}
          onDone={(c) => {
            setAdding(false);
            navigate(`/contacts/${c.id}`);
          }}
        />
      )}
      {choosing === 'list' && (
        <ChooseDialog
          title={`Add ${contactCount(selected.length)} to a list`}
          okText="Add to list"
          label="List"
          cacheKey="audience:lists:editable"
          load={(signal) => listsApi.all(true, signal)}
          onClose={() => setChoosing(null)}
          onChoose={async (list) => {
            const r = await listsApi.addContacts(list.id, selected);
            toast.success(addResultText(r.data, list.name));
            setChoosing(null);
            setSelected([]);
          }}
        />
      )}
      {choosing === 'group' && (
        <ChooseDialog
          title={`Add ${contactCount(selected.length)} to a group`}
          okText="Add to group"
          label="Group"
          cacheKey="audience:groups:editable"
          load={(signal) => groupsApi.all(true, signal)}
          onClose={() => setChoosing(null)}
          onChoose={async (group) => {
            const r = await groupsApi.addContacts(group.id, selected);
            toast.success(groupAddResultText(r.data, group.name));
            setChoosing(null);
            setSelected([]);
          }}
        />
      )}
      {exporting && (
        <ExportDialog
          what={
            exporting === 'chosen'
              ? `${contactCount(selected.length)} chosen`
              : filtered
                ? 'The contacts matching the filters'
                : 'All contacts'
          }
          target={exporting === 'chosen' ? { contactIds: selected } : { filter: query }}
          count={exporting === 'chosen' ? selected.length : total}
          onClose={() => setExporting(null)}
        />
      )}
      {bulkAction && (
        <BulkActionDialog
          action={bulkAction}
          target={allMatching ? { filter: query } : { contactIds: selected }}
          count={chosenCount}
          what={
            allMatching
              ? filtered
                ? 'Every contact matching the filters'
                : 'All contacts'
              : `${contactCount(selected.length)} chosen`
          }
          fields={fields.data ?? []}
          tags={filters.data?.tags ?? []}
          countries={options.data?.countries ?? []}
          owners={filters.data?.owners ?? []}
          listId={query.listId}
          groupId={query.groupId}
          onClose={() => setBulkAction(null)}
          onDone={() => {
            setBulkAction(null);
            clearChoice();
            reload();
          }}
        />
      )}
      {addingCondition && fields.data && (
        <CustomConditionDialog
          fields={fields.data}
          onClose={() => setAddingCondition(false)}
          onAdd={(condition) => {
            setAddingCondition(false);
            if (!query.cf.includes(condition)) setConditions([...query.cf, condition]);
          }}
        />
      )}
    </>
  );
}
