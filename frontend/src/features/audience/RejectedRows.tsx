/**
 * The rejected rows of an import, each with its problem and its values to correct; the corrected rows go
 * into a new import (a CSV file made here), whose columns are matched to the same fields.
 */
import { UploadOutlined } from '@ant-design/icons';
import { Alert, Button, Drawer, Flex, Input, Table, Typography } from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useToast } from '@/shared/ui/toast';
import type { CustomField } from './api';
import { importsApi, importTargets, type RejectedRow } from './importApi';

/** A column heading the import recognises for each field (custom fields by their label). */
function heading(target: string, fields: CustomField[]): string {
  if (target === 'tags') return 'Tags';
  if (target.startsWith('custom:')) {
    const key = target.slice('custom:'.length);
    return fields.find((f) => f.key === key)?.label ?? key;
  }
  return importTargets([]).find((t) => t.value === target)?.label ?? target;
}

function csvCell(v: string): string {
  return /[",\r\n;]/.test(v) ? `"${v.replace(/"/g, '""')}"` : v;
}

/** The corrected rows as a CSV file: one column per field, in the order of the import's fields. */
function correctedCsv(
  columns: string[],
  rows: Record<string, string>[],
  fields: CustomField[],
): string {
  const lines = [columns.map((c) => csvCell(heading(c, fields))).join(',')];
  for (const r of rows) lines.push(columns.map((c) => csvCell(r[c] ?? '')).join(','));
  return `${lines.join('\r\n')}\r\n`;
}

export function RejectedRowsDrawer({
  importId,
  fileName,
  fields,
  onClose,
}: {
  importId: string;
  fileName: string;
  fields: CustomField[];
  onClose: () => void;
}) {
  const toast = useToast();
  const navigate = useNavigate();
  const list = useApiQuery(`import:${importId}:rejected`, (s) => importsApi.rejected(importId, s));
  const [edits, setEdits] = useState<Record<number, Record<string, string>>>({});
  const [chosen, setChosen] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);

  const rows: RejectedRow[] = useMemo(() => list.data ?? [], [list.data]);
  const fixable = rows.filter((r) => Object.keys(r.values).length > 0);
  // every row that can be corrected is chosen at first
  useEffect(
    () =>
      setChosen(
        (list.data ?? []).filter((r) => Object.keys(r.values).length > 0).map((r) => r.row),
      ),
    [list.data],
  );
  // the fields any row has, in the import's own order (email first)
  const order = importTargets(fields).map((t) => t.value);
  const columns = order.filter((t) => t === 'email' || rows.some((r) => r.values[t] !== undefined));
  const extra = [...new Set(rows.flatMap((r) => Object.keys(r.values)))].filter(
    (t) => !columns.includes(t),
  );
  const all = [...columns, ...extra];
  const valueOf = (r: RejectedRow, t: string) => edits[r.row]?.[t] ?? r.values[t] ?? '';
  const edit = (r: RejectedRow, t: string, v: string) =>
    setEdits((e) => ({ ...e, [r.row]: { ...(e[r.row] ?? {}), [t]: v } }));

  const importAgain = async () => {
    setBusy(true);
    try {
      const picked = fixable.filter((r) => chosen.includes(r.row));
      const csv = correctedCsv(
        all,
        picked.map((r) => Object.fromEntries(all.map((t) => [t, valueOf(r, t)]))),
        fields,
      );
      const base = fileName.replace(/\.[A-Za-z0-9]+$/, '');
      const file = new File([`\uFEFF${csv}`], `${base} - corrected.csv`, { type: 'text/csv' });
      const r = await importsApi.upload(file);
      toast.success('Corrected rows uploaded: check the columns and start the import.');
      onClose();
      navigate(`/contacts/imports/${encodeURIComponent(r.data.id)}`);
    } catch (err) {
      toast.error(
        err instanceof ApiError ? err.message : 'The corrected rows could not be uploaded.',
      );
      setBusy(false);
    }
  };

  return (
    <Drawer
      open
      size="large"
      title="Correct the rejected rows"
      onClose={onClose}
      extra={
        <Button
          type="primary"
          icon={<UploadOutlined />}
          disabled={chosen.length === 0}
          loading={busy}
          onClick={() => void importAgain()}
        >
          Import corrected rows ({chosen.length})
        </Button>
      }
    >
      <Flex vertical gap={12}>
        <Typography.Text type="secondary">
          Each row says why it was rejected. Correct the values (most often the email address), then
          import the chosen rows again: they become a new import of their own, where you check the
          columns and choose the list, group and tags as before.
        </Typography.Text>
        {rows.length > fixable.length && (
          <Alert
            type="info"
            showIcon
            title="Some rows cannot be corrected here"
            description="Their values were not kept (the import was made before this was possible). Download the rejected rows and correct them in the file instead."
          />
        )}
        <Table<RejectedRow>
          rowKey="row"
          size="small"
          loading={list.isLoading}
          dataSource={rows}
          pagination={false}
          scroll={{ x: 'max-content' }}
          rowSelection={{
            selectedRowKeys: chosen,
            onChange: (keys) => setChosen(keys as number[]),
            getCheckboxProps: (r) => ({
              disabled: Object.keys(r.values).length === 0,
              'aria-label': `Import row ${r.row} again`,
            }),
          }}
          columns={[
            { title: 'Row', dataIndex: 'row', width: 64, fixed: 'left' },
            {
              title: 'Why it was rejected',
              dataIndex: 'problem',
              width: 240,
              render: (v: string) => <Typography.Text type="danger">{v}</Typography.Text>,
            },
            ...all.map((t) => ({
              title: heading(t, fields),
              key: t,
              width: t === 'email' ? 240 : 160,
              render: (_: unknown, r: RejectedRow) =>
                Object.keys(r.values).length === 0 ? (
                  <Typography.Text type="secondary">
                    {t === 'email' ? r.email : '—'}
                  </Typography.Text>
                ) : (
                  <Input
                    size="small"
                    aria-label={`${heading(t, fields)}, row ${r.row}`}
                    value={valueOf(r, t)}
                    onChange={(e) => edit(r, t, e.target.value)}
                  />
                ),
            })),
          ]}
        />
      </Flex>
    </Drawer>
  );
}
