import { FolderOutlined, InboxOutlined } from '@ant-design/icons';
import { Alert, Form, Input, Modal, Select, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { mediaApi, type MediaAsset, type MediaFolder } from './mediaApi';
import { folderLabel, treeOrder } from './mediaFolders';

function message(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback;
}

/** Create a folder (inside `parent`, or at the top) or rename `folder`. */
export function FolderNameDialog({
  folder,
  parent,
  folders,
  onClose,
  onDone,
}: {
  folder?: MediaFolder;
  parent?: MediaFolder | null;
  folders: MediaFolder[];
  onClose: () => void;
  onDone: (f: MediaFolder) => void;
}) {
  const toast = useToast();
  const [name, setName] = useState(folder?.name ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const where = parent ? folderLabel(folders, parent.id) : 'the top level';

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = folder
        ? await mediaApi.renameFolder(folder.id, folder.version, name.trim())
        : await mediaApi.createFolder(name.trim(), parent?.id ?? null);
      toast.success(folder ? 'Folder renamed.' : `${r.data.name} created.`);
      onDone(r.data);
    } catch (err) {
      setError(message(err, 'The folder could not be saved.'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={folder ? 'Rename folder' : 'New folder'}
      okText={folder ? 'Save' : 'Create'}
      okButtonProps={{ disabled: !name.trim(), loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      {!folder && <Typography.Paragraph type="secondary">Inside {where}.</Typography.Paragraph>}
      <Form layout="vertical" component="div">
        <Form.Item label="Folder name" htmlFor="folder-name">
          <Input
            id="folder-name"
            autoFocus
            maxLength={100}
            value={name}
            onChange={(e) => setName(e.target.value)}
            onPressEnter={() => name.trim() && void submit()}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}

const NONE = '__none__';

/** Choose a folder (or none) for the given images. Their links stay the same. */
export function MoveDialog({
  ids,
  folders,
  current,
  onClose,
  onDone,
}: {
  ids: string[];
  folders: MediaFolder[];
  current?: string | null;
  onClose: () => void;
  onDone: () => void;
}) {
  const toast = useToast();
  const [target, setTarget] = useState<string | undefined>(
    current === undefined ? undefined : (current ?? NONE),
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const count = ids.length === 1 ? 'this image' : `${ids.length} images`;

  const submit = async () => {
    if (!target) return;
    setBusy(true);
    setError(null);
    try {
      const folderId = target === NONE ? null : target;
      await mediaApi.move(ids, folderId);
      toast.success(
        `${ids.length === 1 ? 'Image' : `${ids.length} images`} moved to ${folderLabel(folders, folderId)}.`,
      );
      onDone();
    } catch (err) {
      setError(message(err, 'The images could not be moved.'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Move ${count}`}
      okText="Move"
      okButtonProps={{ disabled: !target, loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical" component="div">
        <Form.Item
          label="Folder"
          htmlFor="move-folder"
          help="Links to the images do not change, so emails already sent keep working."
        >
          <Select
            id="move-folder"
            showSearch={{ optionFilterProp: 'title' }}
            placeholder="Choose a folder"
            aria-label="Folder"
            value={target}
            onChange={setTarget}
            options={[
              {
                value: NONE,
                title: 'Not in a folder',
                label: (
                  <span>
                    <InboxOutlined /> Not in a folder
                  </span>
                ),
              },
              ...treeOrder(folders).map((f) => ({
                value: f.id,
                title: folderLabel(folders, f.id),
                label: (
                  <span style={{ paddingLeft: (f.depth - 1) * 16 }}>
                    <FolderOutlined /> {f.name}
                  </span>
                ),
              })),
            ]}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}

/** Rename an image without opening its details. */
export function RenameImageDialog({
  asset,
  onClose,
  onDone,
}: {
  asset: MediaAsset;
  onClose: () => void;
  onDone: (a: MediaAsset) => void;
}) {
  const toast = useToast();
  const [name, setName] = useState(asset.name);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = await mediaApi.update(asset.id, asset.version, name.trim(), asset.altText);
      toast.success('Image renamed.');
      onDone(r.data);
    } catch (err) {
      setError(message(err, 'The image could not be renamed.'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title="Rename image"
      okText="Save"
      okButtonProps={{ disabled: !name.trim() || name.trim() === asset.name, loading: busy }}
      onOk={() => void submit()}
      onCancel={onClose}
      mask={{ closable: false }}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical" component="div">
        <Form.Item label="Image name" htmlFor="image-name">
          <Input
            id="image-name"
            autoFocus
            maxLength={200}
            value={name}
            onChange={(e) => setName(e.target.value)}
            onPressEnter={() => name.trim() && void submit()}
          />
        </Form.Item>
      </Form>
    </Modal>
  );
}
