/** The Content section of a campaign: choose a design, then edit it in the builder (D-03). */
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  ExclamationCircleOutlined,
  FileAddOutlined,
  LayoutOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import { Alert, Button, Flex, Input, Modal, Spin, Tabs, Typography, theme } from 'antd';
import { useEffect, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { EmptyState } from '@/shared/ui/states';
import { compileMjml, STARTER_DESIGNS } from '@/features/content/starterDesigns';
import { HtmlThumbnail, TemplateThumbnail } from '@/features/content/TemplateThumbnail';
import { templatesApi, type TemplateSummary } from '@/features/content/templateApi';
import type { ContentCheck } from './contentChecks';

/** What the campaign's email starts from. */
export type DesignChoice =
  | { kind: 'template'; template: TemplateSummary }
  | { kind: 'starter'; name: string; mjml: string; html: string }
  | { kind: 'blank' };

/** Pick one of your templates, a starter design, or a blank email; the campaign gets its own copy. */
export function ChooseDesignDialog({
  onChoose,
  onClose,
  title = 'Choose a design',
  blank = true,
}: {
  title?: string;
  /** Offer to start from scratch. */
  blank?: boolean;
  /** Throws to keep the dialog open with the error. */
  onChoose: (choice: DesignChoice) => Promise<void>;
  onClose: () => void;
}) {
  const { token } = theme.useToken();
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const templates = useApiQuery(`campaign:design:templates:${q}`, (s) =>
    templatesApi.list({ page: 0, size: 24, sort: 'updatedAt,desc', q: q || undefined }, s),
  );
  const [starters, setStarters] = useState<Record<string, string | null>>({});
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    for (const d of STARTER_DESIGNS) {
      compileMjml(d.mjml)
        .then((h) => live && setStarters((m) => ({ ...m, [d.id]: h })))
        .catch(() => live && setStarters((m) => ({ ...m, [d.id]: null })));
    }
    return () => {
      live = false;
    };
  }, []);

  const choose = async (key: string, choice: DesignChoice) => {
    setBusy(key);
    setError(null);
    try {
      await onChoose(choice);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The design could not be used.');
      setBusy(null);
    }
  };

  const card = (
    key: string,
    title: string,
    thumb: React.ReactNode,
    onUse: () => void,
    disabled = false,
  ) => (
    <div
      key={key}
      role="listitem"
      style={{
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadiusLG,
        overflow: 'hidden',
        display: 'flex',
        flexDirection: 'column',
      }}
    >
      <Flex justify="center" style={{ background: token.colorFillQuaternary, padding: '12px 0' }}>
        {thumb}
      </Flex>
      <Flex vertical gap={8} style={{ padding: 10, flex: 1 }}>
        <Typography.Text strong ellipsis>
          {title}
        </Typography.Text>
        <Button
          size="small"
          type="primary"
          disabled={disabled || busy !== null}
          loading={busy === key}
          aria-label={`Use ${title}`}
          onClick={onUse}
          style={{ marginTop: 'auto' }}
        >
          Use this design
        </Button>
      </Flex>
    </div>
  );
  const grid = (children: React.ReactNode, label: string) => (
    <div
      role="list"
      aria-label={label}
      style={{
        display: 'grid',
        gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))',
        gap: 12,
        maxHeight: 460,
        overflow: 'auto',
        padding: 2,
      }}
    >
      {children}
    </div>
  );

  return (
    <Modal
      open
      title={title}
      footer={null}
      onCancel={onClose}
      width={860}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
      )}
      <Tabs
        items={[
          {
            key: 'templates',
            label: 'Your templates',
            children: (
              <>
                <Input
                  allowClear
                  prefix={<SearchOutlined />}
                  placeholder="Search templates"
                  aria-label="Search templates"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  style={{ width: 260, marginBottom: 12 }}
                />
                <Spin spinning={templates.isLoading}>
                  {(templates.data ?? []).length === 0 && !templates.isLoading ? (
                    <EmptyState title={q ? 'No templates match.' : 'No templates yet.'} />
                  ) : (
                    grid(
                      (templates.data ?? []).map((t) =>
                        card(
                          t.id,
                          t.name,
                          <TemplateThumbnail
                            template={t}
                            width={120}
                            onOpen={() => void choose(t.id, { kind: 'template', template: t })}
                          />,
                          () => void choose(t.id, { kind: 'template', template: t }),
                        ),
                      ),
                      'Your templates',
                    )
                  )}
                </Spin>
              </>
            ),
          },
          {
            key: 'starters',
            label: 'Starter designs',
            children: grid(
              STARTER_DESIGNS.map((d) =>
                card(
                  d.id,
                  d.name,
                  <HtmlThumbnail
                    html={starters[d.id]}
                    label={`Preview ${d.name}`}
                    width={120}
                    onOpen={() => {}}
                  />,
                  () =>
                    void choose(d.id, {
                      kind: 'starter',
                      name: d.name,
                      mjml: d.mjml,
                      html: starters[d.id] ?? '',
                    }),
                  !starters[d.id],
                ),
              ),
              'Starter designs',
            ),
          },
        ]}
      />
      {blank && (
        <Flex justify="flex-end" gap={8} style={{ marginTop: 12 }}>
          <Button
            icon={<FileAddOutlined />}
            loading={busy === 'blank'}
            disabled={busy !== null}
            onClick={() => void choose('blank', { kind: 'blank' })}
          >
            Start from scratch
          </Button>
        </Flex>
      )}
    </Modal>
  );
}

/** The checks of the campaign's email, each with an icon and words. */
export function ContentChecks({ checks }: { checks: ContentCheck[] }) {
  const { token } = theme.useToken();
  return (
    <Flex vertical gap={6} role="list" aria-label="Email checks">
      {checks.map((c) => (
        <Flex key={c.text} gap={8} align="flex-start" role="listitem">
          {c.level === 'error' ? (
            <CloseCircleOutlined style={{ color: token.colorError, marginTop: 4 }} />
          ) : c.level === 'warning' ? (
            <ExclamationCircleOutlined style={{ color: token.colorWarning, marginTop: 4 }} />
          ) : (
            <CheckCircleOutlined style={{ color: token.colorSuccess, marginTop: 4 }} />
          )}
          <Typography.Text>{c.text}</Typography.Text>
        </Flex>
      ))}
    </Flex>
  );
}

/** The empty state of the Content section. */
export function NoContent({ onChoose, editable }: { onChoose: () => void; editable: boolean }) {
  return editable ? (
    <Button icon={<LayoutOutlined />} onClick={onChoose}>
      Choose a design
    </Button>
  ) : (
    <Typography.Text type="secondary">No email yet.</Typography.Text>
  );
}
