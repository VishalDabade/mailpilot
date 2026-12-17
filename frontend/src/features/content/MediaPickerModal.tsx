import { FolderOutlined, SearchOutlined, UploadOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  Col,
  Empty,
  Flex,
  Input,
  Modal,
  Pagination,
  Row,
  Select,
  Spin,
  Typography,
  Upload,
  theme,
} from 'antd';
import { useMemo, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { useToast } from '@/shared/ui/toast';
import {
  fileProblem,
  formatBytes,
  MEDIA_ACCEPT,
  MEDIA_MAX_FILES,
  MEDIA_PERMS,
  mediaApi,
  type FolderScope,
  type MediaAsset,
} from './mediaApi';
import { folderLabel, treeOrder } from './mediaFolders';

const PAGE_SIZE = 18;

/** Choose an image for the email from the media library, or upload one into the folder in view. */
export function MediaPickerModal({
  onClose,
  onChoose,
}: {
  onClose: () => void;
  onChoose: (a: MediaAsset) => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [scope, setScope] = useState<FolderScope>('all');
  const [search, setSearch] = useState('');
  const q = useDebouncedValue(search.trim());
  const [page, setPage] = useState(0);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const query = {
    page,
    size: PAGE_SIZE,
    sort: 'createdAt,desc' as const,
    q: q || undefined,
    folder: q ? 'all' : scope,
  };
  const list = useApiQuery(`picker:${JSON.stringify(query)}`, (s) => mediaApi.list(query, s));
  const tree = useApiQuery('media-folders', (s) => mediaApi.folders(s));
  const folders = useMemo(() => tree.data?.folders ?? [], [tree.data]);
  const canUpload = hasPermission(MEDIA_PERMS.create);

  const upload = async (files: File[]) => {
    const ok = files.filter((f) => !fileProblem(f)).slice(0, MEDIA_MAX_FILES);
    const bad = files.filter((f) => fileProblem(f));
    if (bad.length) setError(bad.map((f) => `${f.name}: ${fileProblem(f)}`).join('; '));
    if (!ok.length) return;
    setUploading(true);
    try {
      const r = (await mediaApi.upload(ok, scope === 'all' || scope === 'none' ? null : scope))
        .data;
      if (r.rejected.length)
        setError(r.rejected.map((x) => `${x.fileName}: ${x.message}`).join('; '));
      if (r.uploaded.length === 1 && r.uploaded[0]) {
        onChoose(r.uploaded[0]);
        return;
      }
      if (r.uploaded.length) toast.success(`${r.uploaded.length} images uploaded.`);
      list.reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The images could not be uploaded.');
    } finally {
      setUploading(false);
    }
  };

  const items = list.data ?? [];
  return (
    <Modal open width={880} title="Choose an image" footer={null} onCancel={onClose}>
      <Flex gap={12} wrap align="center" style={{ marginBottom: 12 }}>
        <Input
          allowClear
          prefix={<SearchOutlined style={{ color: token.colorTextTertiary }} />}
          placeholder="Search all folders"
          aria-label="Search images"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
          style={{ width: 240 }}
        />
        <Select<FolderScope>
          aria-label="Folder"
          value={scope}
          disabled={Boolean(q)}
          style={{ width: 240 }}
          onChange={(s) => {
            setScope(s);
            setPage(0);
          }}
          options={[
            { value: 'all', label: 'All images' },
            ...treeOrder(folders).map((f) => ({
              value: f.id,
              label: (
                <span style={{ paddingLeft: (f.depth - 1) * 12 }}>
                  <FolderOutlined /> {f.name}
                </span>
              ),
            })),
            { value: 'none', label: 'Not in a folder' },
          ]}
        />
        <div style={{ flex: 1 }} />
        {canUpload && (
          <Upload
            accept={MEDIA_ACCEPT}
            multiple
            showUploadList={false}
            beforeUpload={(_f, all) => {
              if (_f === all[all.length - 1]) void upload(all);
              return false;
            }}
          >
            <Button icon={<UploadOutlined />} loading={uploading}>
              Upload
            </Button>
          </Upload>
        )}
      </Flex>
      {error && (
        <Alert
          type="warning"
          showIcon
          closable={{ onClose: () => setError(null) }}
          title={error}
          style={{ marginBottom: 12 }}
        />
      )}
      {list.isLoading ? (
        <Flex justify="center" style={{ padding: 48 }}>
          <Spin />
        </Flex>
      ) : items.length === 0 ? (
        <Empty description={q ? 'No images match.' : 'No images here yet.'} />
      ) : (
        <Row gutter={[12, 12]} role="list" aria-label="Images to choose from">
          {items.map((a) => (
            <Col key={a.id} xs={12} sm={8} md={6} lg={4} role="listitem">
              <button
                type="button"
                onClick={() => onChoose(a)}
                aria-label={`Choose ${a.name}`}
                style={{
                  all: 'unset',
                  cursor: 'pointer',
                  display: 'block',
                  width: '100%',
                  border: `1px solid ${token.colorBorderSecondary}`,
                  borderRadius: token.borderRadius,
                  overflow: 'hidden',
                }}
              >
                <div
                  style={{
                    aspectRatio: '4 / 3',
                    background: token.colorFillQuaternary,
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                  }}
                >
                  <img
                    src={a.thumbUrl}
                    alt={a.altText ?? ''}
                    loading="lazy"
                    style={{ maxWidth: '100%', maxHeight: '100%', objectFit: 'contain' }}
                  />
                </div>
                <div style={{ padding: '4px 8px' }}>
                  <Typography.Text ellipsis style={{ display: 'block', fontSize: 12 }}>
                    {a.name}
                  </Typography.Text>
                  <Typography.Text type="secondary" className="tabular" style={{ fontSize: 11 }}>
                    {q
                      ? folderLabel(folders, a.folderId)
                      : `${a.width}×${a.height} · ${formatBytes(a.sizeBytes)}`}
                  </Typography.Text>
                </div>
              </button>
            </Col>
          ))}
        </Row>
      )}
      {(list.meta?.totalElements ?? 0) > PAGE_SIZE && (
        <Flex justify="flex-end" style={{ marginTop: 12 }}>
          <Pagination
            size="small"
            current={page + 1}
            pageSize={PAGE_SIZE}
            total={list.meta?.totalElements ?? 0}
            showSizeChanger={false}
            onChange={(p) => setPage(p - 1)}
          />
        </Flex>
      )}
    </Modal>
  );
}
