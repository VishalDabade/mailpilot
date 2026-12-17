import { Alert, Form, Modal, Select, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useToast } from '@/shared/ui/toast';
import { groupAddResultText, groupsApi, listsApi, type ContactGroup } from './api';

/** Puts every contact of the chosen lists in a group. */
export function AddListsDialog({
  group,
  onClose,
  onDone,
}: {
  group: ContactGroup;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const lists = useApiQuery('audience:lists:all', (signal) => listsApi.all(false, signal));
  const [chosen, setChosen] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    if (!chosen.length || busy) return;
    setBusy(true);
    setError(null);
    try {
      const r = await groupsApi.addFromLists(group.id, chosen);
      toast.success(groupAddResultText(r.data, group.name));
      onDone();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Add contacts from lists to ${group.name}`}
      okText="Add contacts"
      okButtonProps={{ loading: busy, disabled: !chosen.length }}
      cancelButtonProps={{ disabled: busy }}
      onOk={() => void submit()}
      onCancel={() => !busy && onClose()}
      destroyOnHidden
    >
      <Typography.Paragraph>
        Every contact on the chosen lists that you can see is put in the group; those already in it
        stay as they are.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      {lists.error && (
        <Alert type="error" showIcon title={lists.error.message} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical">
        <Form.Item label="Lists" required>
          <Select
            mode="multiple"
            aria-label="Lists"
            placeholder="Choose lists"
            optionFilterProp="label"
            maxCount={50}
            loading={lists.isLoading}
            value={chosen}
            onChange={setChosen}
            options={(lists.data ?? []).map((l) => ({ value: l.id, label: l.name, title: l.name }))}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
