import {
  CopyOutlined,
  DeleteOutlined,
  DownloadOutlined,
  FolderOutlined,
  InboxOutlined,
  PushpinFilled,
  PushpinOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Descriptions,
  Drawer,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Space,
  Typography,
  Upload,
  theme,
} from 'antd';
import { useState } from 'react';
import { copyText } from '@/shared/copyText';
import { ApiError } from '@/shared/api/client';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { useToast } from '@/shared/ui/toast';
import {
  fileProblem,
  formatBytes,
  MEDIA_ACCEPT,
  MEDIA_MAX_FILES,
  MEDIA_MIN_WIDTH,
  MEDIA_PERMS,
  mediaApi,
  downloadUrl,
  typeLabel,
  type MediaAsset,
  type RejectedFile,
} from './mediaApi';

/** Pick or drop up to 20 images and upload them; files that are not taken are listed with the reason. */
export function UploadDialog({
  folderId,
  folderName,
  onClose,
  onDone,
}: {
  folderId?: string | null;
  folderName?: string | null;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [files, setFiles] = useState<File[]>([]);
  const [picked, setPicked] = useState<RejectedFile[]>([]);
  const [rejected, setRejected] = useState<RejectedFile[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const add = (f: File) => {
    const problem = fileProblem(f);
    if (problem) {
      setPicked((p) => [...p, { fileName: f.name, code: 'CHECK', message: problem }]);
    } else {
      setFiles((now) => (now.length >= MEDIA_MAX_FILES ? now : [...now, f]));
    }
  };

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = (await mediaApi.upload(files, folderId)).data;
      const n = r.uploaded.length;
      if (n > 0) toast.success(`${n} ${n === 1 ? 'image' : 'images'} uploaded.`);
      if (r.rejected.length === 0) {
        onDone();
        return;
      }
      setRejected(r.rejected);
      setFiles([]);
      if (n > 0) onDone();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The images could not be uploaded.');
    } finally {
      setBusy(false);
    }
  };

  const problems = [...picked, ...rejected];
  return (
    <Modal
      open
      title={folderName ? `Upload images to ${folderName}` : 'Upload images'}
      okText={files.length > 1 ? `Upload ${files.length} images` : 'Upload'}
      okButtonProps={{ disabled: files.length === 0, loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      cancelText={rejected.length ? 'Close' : 'Cancel'}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Upload.Dragger
        accept={MEDIA_ACCEPT}
        multiple
        showUploadList={false}
        beforeUpload={(f) => {
          add(f);
          return false;
        }}
      >
        <p className="ant-upload-drag-icon">
          <InboxOutlined />
        </p>
        <p className="ant-upload-text">Click or drop images here</p>
        <p className="ant-upload-hint">
          JPG, PNG, GIF or WebP, up to 10 MB each, {MEDIA_MAX_FILES} at a time. Some email programs
          (Outlook on Windows) do not show WebP; use JPG or PNG for emails sent to everyone.
        </p>
      </Upload.Dragger>
      {files.length > 0 && (
        <div style={{ marginTop: 12 }}>
          <Typography.Text strong>Ready to upload</Typography.Text>
          <ul
            aria-label="Ready to upload"
            style={{ listStyle: 'none', margin: '6px 0 0', padding: 0 }}
          >
            {files.map((f, i) => (
              <li key={`${f.name}-${i}`}>
                <Flex align="center" gap={8} style={{ padding: '4px 0' }}>
                  <Typography.Text ellipsis style={{ flex: 1, minWidth: 0 }}>
                    {f.name}
                  </Typography.Text>
                  <Typography.Text type="secondary" className="tabular">
                    {formatBytes(f.size)}
                  </Typography.Text>
                  <Button
                    type="link"
                    size="small"
                    aria-label={`Remove ${f.name}`}
                    onClick={() => setFiles((now) => now.filter((_, j) => j !== i))}
                  >
                    Remove
                  </Button>
                </Flex>
              </li>
            ))}
          </ul>
        </div>
      )}
      {problems.length > 0 && (
        <Alert
          type="warning"
          showIcon
          style={{ marginTop: 12 }}
          title={
            problems.length === 1
              ? 'One file was not taken'
              : `${problems.length} files were not taken`
          }
          description={
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              {problems.map((p, i) => (
                <li key={i}>
                  {p.fileName}: {p.message}
                </li>
              ))}
            </ul>
          }
        />
      )}
    </Modal>
  );
}

/** One image: preview, name and alt text, its link, a smaller copy, delete. */
export function MediaDrawer({
  asset,
  onClose,
  onChanged,
  onCopied,
  onDeleted,
  folderName,
  onTogglePin,
  onMove,
}: {
  asset: MediaAsset;
  folderName: string;
  onTogglePin: () => void;
  onMove: () => void;
  onClose: () => void;
  onChanged: (a: MediaAsset) => void;
  onCopied: (a: MediaAsset) => void;
  onDeleted: () => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const { hasPermission } = useAuth();
  const [name, setName] = useState(asset.name);
  const [alt, setAlt] = useState(asset.altText ?? '');
  const [width, setWidth] = useState<number | null>(Math.min(600, asset.width - 1));
  const [busy, setBusy] = useState<'save' | 'resize' | 'delete' | null>(null);
  const [error, setError] = useState<string | null>(null);

  const canEdit = hasPermission(MEDIA_PERMS.update);
  const canCreate = hasPermission(MEDIA_PERMS.create);
  const dirty = name.trim() !== asset.name || (alt.trim() || null) !== asset.altText;
  const height = width ? Math.max(1, Math.round((asset.height * width) / asset.width)) : null;

  const run = async (what: 'save' | 'resize' | 'delete') => {
    setBusy(what);
    setError(null);
    try {
      if (what === 'save') {
        const r = await mediaApi.update(asset.id, asset.version, name.trim(), alt.trim() || null);
        onChanged(r.data);
        toast.success('Image saved.');
      } else if (what === 'resize' && width) {
        const r = await mediaApi.resize(asset.id, width);
        toast.success(`${r.data.name} made.`);
        onCopied(r.data);
      } else if (what === 'delete') {
        await mediaApi.remove(asset.id);
        toast.success(`${asset.name} deleted. It can be restored for 30 days.`);
        onDeleted();
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'That did not work; try again.');
    } finally {
      setBusy(null);
    }
  };

  const copyLink = async () => {
    try {
      await copyText(asset.url);
      toast.success('Link copied.');
    } catch {
      toast.error('Could not copy; select the link and copy it.');
    }
  };

  return (
    <Drawer
      open
      size={520}
      title={asset.name}
      onClose={onClose}
      extra={
        <Flex gap={8}>
          <Button
            aria-pressed={asset.pinned}
            icon={asset.pinned ? <PushpinFilled /> : <PushpinOutlined />}
            onClick={onTogglePin}
          >
            {asset.pinned ? 'Unpin' : 'Pin'}
          </Button>
          {hasPermission(MEDIA_PERMS.delete) && (
            <Popconfirm
              title="Delete this image?"
              description="Emails already sent still show it for 30 days, and it can be restored until then."
              okText="Delete"
              okButtonProps={{ danger: true }}
              onConfirm={() => void run('delete')}
            >
              <Button danger icon={<DeleteOutlined />} loading={busy === 'delete'}>
                Delete
              </Button>
            </Popconfirm>
          )}
        </Flex>
      }
    >
      <Flex
        justify="center"
        style={{
          background: token.colorFillQuaternary,
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: token.borderRadius,
          padding: 12,
          marginBottom: 16,
        }}
      >
        <img
          src={asset.url}
          alt={asset.altText ?? ''}
          style={{ maxWidth: '100%', maxHeight: 320, objectFit: 'contain' }}
        />
      </Flex>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}

      <Form layout="vertical" component="div">
        <Form.Item label="Name" htmlFor="media-name">
          <Input
            id="media-name"
            value={name}
            maxLength={200}
            disabled={!canEdit}
            onChange={(e) => setName(e.target.value)}
          />
        </Form.Item>
        <Form.Item
          label="Alt text"
          htmlFor="media-alt"
          help="Read out by screen readers and shown when images are blocked. Describe what the image shows."
        >
          <Input.TextArea
            id="media-alt"
            value={alt}
            maxLength={500}
            autoSize={{ minRows: 2, maxRows: 4 }}
            disabled={!canEdit}
            onChange={(e) => setAlt(e.target.value)}
          />
        </Form.Item>
        {canEdit && (
          <Button
            type="primary"
            disabled={!dirty || !name.trim()}
            loading={busy === 'save'}
            onClick={() => void run('save')}
            style={{ marginTop: 8 }}
          >
            Save
          </Button>
        )}
      </Form>

      <Typography.Title level={5} style={{ marginTop: 24 }}>
        Link for emails
      </Typography.Title>
      <Space.Compact style={{ width: '100%' }}>
        <Input
          readOnly
          value={asset.url}
          aria-label="Image link"
          onFocus={(e) => e.target.select()}
        />
        <Button icon={<CopyOutlined />} onClick={() => void copyLink()}>
          Copy
        </Button>
      </Space.Compact>
      <Flex gap={8} style={{ marginTop: 8 }}>
        <Button
          size="small"
          icon={<DownloadOutlined />}
          href={downloadUrl(asset)}
          download={asset.name}
        >
          Download original
        </Button>
        {canEdit && (
          <Button size="small" icon={<FolderOutlined />} onClick={onMove}>
            Move to folder
          </Button>
        )}
      </Flex>
      <Typography.Paragraph type="secondary" style={{ fontSize: 13, marginTop: 6 }}>
        Anyone with this link can see the image, as email programs must.
      </Typography.Paragraph>

      {canCreate && (
        <>
          <Typography.Title level={5} style={{ marginTop: 16 }}>
            Smaller copy
          </Typography.Title>
          {asset.resizable ? (
            <Flex gap={8} align="center" wrap>
              <InputNumber
                aria-label="Width of the copy"
                min={MEDIA_MIN_WIDTH}
                max={asset.width - 1}
                precision={0}
                suffix="px wide"
                style={{ width: 160 }}
                value={width}
                onChange={(n) => setWidth(n)}
              />
              {height && (
                <Typography.Text type="secondary" className="tabular">
                  × {height} px high
                </Typography.Text>
              )}
              <Button
                loading={busy === 'resize'}
                disabled={!width}
                onClick={() => void run('resize')}
              >
                Make copy
              </Button>
            </Flex>
          ) : (
            <Typography.Text type="secondary">
              {asset.animated
                ? 'Animated GIFs cannot be resized here; the copy would lose the animation.'
                : asset.contentType === 'image/webp'
                  ? 'WebP images cannot be resized here.'
                  : 'This image is already as small as it can be.'}
            </Typography.Text>
          )}
          <Typography.Paragraph type="secondary" style={{ fontSize: 13, marginTop: 6 }}>
            Most emails are 600 px wide. The copy is a new image; this one stays as it is.
          </Typography.Paragraph>
        </>
      )}

      <Descriptions
        size="small"
        column={1}
        style={{ marginTop: 16 }}
        items={[
          {
            key: 'type',
            label: 'Type',
            children: typeLabel(asset.contentType) + (asset.animated ? ' (animated)' : ''),
          },
          {
            key: 'size',
            label: 'Size',
            children: (
              <span className="tabular">
                {asset.width} × {asset.height} px · {formatBytes(asset.sizeBytes)}
              </span>
            ),
          },
          { key: 'folder', label: 'Folder', children: folderName },
          { key: 'owner', label: 'Uploaded by', children: asset.ownerName },
          { key: 'when', label: 'Uploaded', children: formatDateTime(asset.createdAt) },
        ]}
      />
    </Drawer>
  );
}
