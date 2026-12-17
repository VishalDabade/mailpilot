import { DeleteOutlined, SaveOutlined } from '@ant-design/icons';
import { Button, Flex, Popconfirm, Typography, theme } from 'antd';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useToast } from '@/shared/ui/toast';
import { sectionsApi } from './templateApi';

/**
 * "Saved sections" in the Blocks panel: rows saved from emails, shared by everyone. Clicking one adds a
 * copy below the selected row.
 */
export function SavedSections({
  reloadKey,
  canDelete,
  onAdd,
}: {
  /** Changes when a section was saved, to load the list again. */
  reloadKey: number;
  canDelete: boolean;
  onAdd: (mjml: string) => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { data, error, reload } = useApiQuery(`sections:${reloadKey}`, (s) => sectionsApi.list(s));

  const remove = async (id: string, name: string) => {
    try {
      await sectionsApi.remove(id);
      toast.success(`${name} deleted. Emails that use it keep their copy.`);
      reload();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not delete the section.');
    }
  };

  return (
    <section aria-label="Saved sections">
      <Typography.Title level={5} style={{ marginTop: 20, marginBottom: 2 }}>
        Saved sections
      </Typography.Title>
      <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
        Rows saved to reuse. Each email gets its own copy. Save one from the Style panel.
      </Typography.Paragraph>
      {error && !data && (
        <Typography.Text type="danger">Could not load saved sections.</Typography.Text>
      )}
      {data && data.length === 0 && (
        <Flex align="center" gap={6} style={{ color: token.colorTextTertiary, fontSize: 12 }}>
          <SaveOutlined /> None yet.
        </Flex>
      )}
      <Flex vertical gap={6}>
        {(data ?? []).map((s) => (
          <Flex key={s.id} align="center" gap={4}>
            <button
              type="button"
              className="mp-block mp-focus"
              aria-label={`Add section ${s.name}`}
              title={`Saved by ${s.ownerName}`}
              onClick={() => onAdd(s.mjml)}
              style={{
                all: 'unset',
                boxSizing: 'border-box',
                cursor: 'pointer',
                flex: 1,
                minWidth: 0,
                padding: '6px 10px',
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: token.borderRadius,
                background: token.colorBgContainer,
                fontSize: 12,
                color: token.colorText,
                overflow: 'hidden',
                textOverflow: 'ellipsis',
                whiteSpace: 'nowrap',
              }}
            >
              {s.name}
            </button>
            {canDelete && (
              <Popconfirm
                title={`Delete ${s.name}?`}
                description="Emails that use it keep their copy."
                okText="Delete"
                okButtonProps={{ danger: true }}
                onConfirm={() => remove(s.id, s.name)}
              >
                <Button
                  size="small"
                  type="text"
                  icon={<DeleteOutlined />}
                  aria-label={`Delete section ${s.name}`}
                />
              </Popconfirm>
            )}
          </Flex>
        ))}
      </Flex>
    </section>
  );
}
