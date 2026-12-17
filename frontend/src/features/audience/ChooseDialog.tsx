import { Alert, Form, Modal, Select, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';

interface Option {
  id: string;
  name: string;
}

/**
 * Picks one list or group the caller may change, then runs `onChoose` with it: used to add contacts
 * and to move them somewhere else.
 */
export function ChooseDialog<T extends Option>({
  title,
  intro,
  okText,
  label,
  cacheKey,
  load,
  excludeId,
  onClose,
  onChoose,
}: {
  title: string;
  intro?: string;
  okText: string;
  /** "List" or "Group". */
  label: string;
  cacheKey: string;
  load: (signal: AbortSignal) => Promise<{ data: T[] }>;
  /** One not to offer (the one the contacts are moved from). */
  excludeId?: string;
  onClose: () => void;
  /** Does the work; a rejection shows its message in the dialog. */
  onChoose: (chosen: T) => Promise<void>;
}) {
  const options = useApiQuery(cacheKey, load);
  const [chosen, setChosen] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const offered = (options.data ?? []).filter((o) => o.id !== excludeId);

  const submit = async () => {
    const picked = offered.find((o) => o.id === chosen);
    if (!picked || busy) return;
    setBusy(true);
    setError(null);
    try {
      await onChoose(picked);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={title}
      okText={okText}
      okButtonProps={{ loading: busy, disabled: !chosen }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      {intro && <Typography.Paragraph>{intro}</Typography.Paragraph>}
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      {options.error && (
        <Alert type="error" showIcon title={options.error.message} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical">
        <Form.Item label={label} required>
          <Select
            showSearch
            aria-label={label}
            placeholder={`Choose a ${label.toLowerCase()}`}
            optionFilterProp="label"
            loading={options.isLoading}
            value={chosen}
            onChange={setChosen}
            notFoundContent={
              options.isLoading ? undefined : `No ${label.toLowerCase()} you can change`
            }
            options={offered.map((o) => ({ value: o.id, label: o.name, title: o.name }))}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
