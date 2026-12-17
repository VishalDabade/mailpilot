import { Alert, Button, Checkbox, Flex, Modal, Radio, Space, Typography } from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { downloadBlob } from '@/shared/ui/csv';
import { useToast } from '@/shared/ui/toast';
import {
  DEFAULT_EXPORT_COLUMNS,
  EXPORT_AT_ONCE,
  exportsApi,
  type ExportFormat,
  type ExportTarget,
} from './exportApi';

interface Props {
  /** What is exported, e.g. "12 chosen contacts" or "Contacts of the list Leads". */
  what: string;
  target: ExportTarget;
  /** How many contacts that is, when known: decides whether the file comes at once. */
  count?: number;
  onClose: () => void;
}

/** Choose the format and columns, then download the file (or get it later for large exports). */
export function ExportDialog({ what, target, count, onClose }: Props) {
  const toast = useToast();
  const navigate = useNavigate();
  const columns = useApiQuery('audience:export-columns', (signal) => exportsApi.columns(signal));
  const [format, setFormat] = useState<ExportFormat>('CSV');
  const [chosen, setChosen] = useState<string[]>(DEFAULT_EXPORT_COLUMNS);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();

  const all = (columns.data ?? []).map((c) => c.key);
  // Keep the order of the picker, whatever order the boxes were ticked in.
  const ordered = all.filter((k) => chosen.includes(k));
  const large = count !== undefined && count > EXPORT_AT_ONCE;

  const submit = async () => {
    setBusy(true);
    setError(undefined);
    try {
      const { data } = await exportsApi.create(target, format, ordered);
      if (data.status === 'DONE') {
        downloadBlob(data.fileName, await exportsApi.file(data.id));
        toast.success(`${data.writtenRows.toLocaleString()} contacts exported.`);
      } else {
        toast.success(
          'Export started. You will get a notification when the file is ready to download.',
        );
      }
      onClose();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not export the contacts.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Export contacts"
      onCancel={onClose}
      width={620}
      footer={
        <Flex justify="space-between" align="center">
          <Button type="link" onClick={() => navigate('/contacts/imports')} style={{ padding: 0 }}>
            Past exports
          </Button>
          <Space>
            <Button onClick={onClose}>Cancel</Button>
            <Button type="primary" loading={busy} disabled={ordered.length === 0} onClick={submit}>
              Export
            </Button>
          </Space>
        </Flex>
      }
    >
      <Space orientation="vertical" size={16} style={{ width: '100%' }}>
        <Typography.Text>
          {what}
          {count !== undefined && ` · ${count.toLocaleString()} contacts`}
        </Typography.Text>
        {error && <Alert type="error" showIcon title={error} role="alert" />}
        <div>
          <Typography.Title level={5}>Format</Typography.Title>
          <Radio.Group value={format} onChange={(e) => setFormat(e.target.value as ExportFormat)}>
            <Radio value="CSV">CSV (opens in Excel and Google Sheets)</Radio>
            <Radio value="XLSX">Excel (.xlsx)</Radio>
          </Radio.Group>
        </div>
        <div>
          <Flex justify="space-between" align="baseline">
            <Typography.Title level={5}>Columns</Typography.Title>
            <Space size={4}>
              <Button type="link" size="small" onClick={() => setChosen(all)}>
                All
              </Button>
              <Button type="link" size="small" onClick={() => setChosen([])}>
                None
              </Button>
            </Space>
          </Flex>
          <Checkbox.Group
            value={chosen}
            onChange={(v) => setChosen(v as string[])}
            style={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: 8 }}
            options={(columns.data ?? []).map((c) => ({ value: c.key, label: c.label }))}
          />
        </div>
        {large && (
          <Alert
            type="info"
            showIcon
            title="More than 1,000 contacts: the file is made in the background. You get a notification when it is ready, and it can be downloaded for 7 days."
          />
        )}
      </Space>
    </Modal>
  );
}
