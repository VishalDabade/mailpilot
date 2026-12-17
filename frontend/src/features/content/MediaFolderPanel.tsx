import {
  AppstoreOutlined,
  CaretDownOutlined,
  CaretRightOutlined,
  DeleteOutlined,
  EditOutlined,
  FolderAddOutlined,
  FolderOutlined,
  InboxOutlined,
  MoreOutlined,
  PushpinFilled,
  PushpinOutlined,
} from '@ant-design/icons';
import { Button, Dropdown, Flex, Typography, theme, type MenuProps } from 'antd';
import { useMemo, useState, type DragEvent, type ReactNode } from 'react';
import { MEDIA_MAX_DEPTH, type FolderScope, type MediaFolder } from './mediaApi';
import { DRAG_TYPE, folderPath, treeOrder } from './mediaFolders';

export interface FolderActions {
  canCreate: boolean;
  canUpdate: boolean;
  canDelete: boolean;
  onNew: (parent: MediaFolder | null) => void;
  onRename: (f: MediaFolder) => void;
  onDelete: (f: MediaFolder) => void;
  onTogglePin: (f: MediaFolder) => void;
  /** Images dropped on a folder (null: "Not in a folder"). */
  onDrop: (ids: string[], folderId: string | null) => void;
}

/** The folder list beside the images: pinned folders, every image, the tree, images in no folder. */
export function MediaFolderPanel({
  folders,
  unfiled,
  total,
  scope,
  onScope,
  actions,
}: {
  folders: MediaFolder[];
  unfiled: number;
  total: number | undefined;
  scope: FolderScope;
  onScope: (s: FolderScope) => void;
  actions: FolderActions;
}) {
  const { token } = theme.useToken();
  const ordered = useMemo(() => treeOrder(folders), [folders]);
  const pinned = ordered.filter((f) => f.pinned);
  const hasChildren = useMemo(() => new Set(folders.map((f) => f.parentId)), [folders]);
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set());
  const [over, setOver] = useState<string | null>(null);

  // a folder is hidden when one of the folders above it is collapsed, unless it is the open one
  const open = new Set(folderPath(folders, scope).map((f) => f.id));
  const visible = ordered.filter((f) =>
    folderPath(folders, f.parentId).every((p) => !collapsed.has(p.id) || open.has(f.id)),
  );

  const toggle = (id: string) =>
    setCollapsed((now) => {
      const next = new Set(now);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  const dropProps = (key: string, folderId: string | null) =>
    actions.canUpdate
      ? {
          onDragOver: (e: DragEvent) => {
            if (!e.dataTransfer.types.includes(DRAG_TYPE)) return;
            e.preventDefault();
            e.dataTransfer.dropEffect = 'move';
            setOver(key);
          },
          onDragLeave: () => setOver((o) => (o === key ? null : o)),
          onDrop: (e: DragEvent) => {
            setOver(null);
            const raw = e.dataTransfer.getData(DRAG_TYPE);
            if (!raw) return;
            e.preventDefault();
            try {
              const ids = JSON.parse(raw) as string[];
              if (ids.length) actions.onDrop(ids, folderId);
            } catch {
              // not ours
            }
          },
        }
      : {};

  const menu = (f: MediaFolder): MenuProps['items'] => [
    {
      key: 'pin',
      icon: f.pinned ? <PushpinFilled /> : <PushpinOutlined />,
      label: f.pinned ? 'Unpin' : 'Pin to top',
      onClick: () => actions.onTogglePin(f),
    },
    ...(actions.canCreate && f.depth < MEDIA_MAX_DEPTH
      ? [
          {
            key: 'new',
            icon: <FolderAddOutlined />,
            label: 'New folder inside',
            onClick: () => actions.onNew(f),
          },
        ]
      : []),
    ...(actions.canUpdate
      ? [
          {
            key: 'rename',
            icon: <EditOutlined />,
            label: 'Rename',
            onClick: () => actions.onRename(f),
          },
        ]
      : []),
    ...(actions.canDelete
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete folder',
            onClick: () => actions.onDelete(f),
          },
        ]
      : []),
  ];

  const row = (opts: {
    key: string;
    scopeValue: FolderScope;
    icon: ReactNode;
    label: string;
    count?: number;
    indent?: number;
    folder?: MediaFolder;
    dropTo?: string | null;
    caret?: ReactNode;
  }) => {
    const selected = scope === opts.scopeValue;
    return (
      <li key={opts.key}>
        <Flex
          align="center"
          gap={4}
          {...(opts.dropTo !== undefined ? dropProps(opts.key, opts.dropTo) : {})}
          style={{
            paddingLeft: 4 + (opts.indent ?? 0) * 16,
            paddingRight: 4,
            borderRadius: token.borderRadiusSM,
            background:
              over === opts.key
                ? token.colorPrimaryBgHover
                : selected
                  ? token.colorPrimaryBg
                  : undefined,
            outline: over === opts.key ? `1px dashed ${token.colorPrimary}` : undefined,
          }}
        >
          <span style={{ width: 16, display: 'inline-flex', justifyContent: 'center' }}>
            {opts.caret}
          </span>
          <button
            type="button"
            onClick={() => onScope(opts.scopeValue)}
            aria-current={selected ? 'true' : undefined}
            style={{
              all: 'unset',
              cursor: 'pointer',
              flex: 1,
              minWidth: 0,
              display: 'flex',
              alignItems: 'center',
              gap: 8,
              padding: '6px 0',
              color: selected ? token.colorPrimary : token.colorText,
              fontWeight: selected ? 600 : 400,
            }}
          >
            {opts.icon}
            <Typography.Text ellipsis style={{ flex: 1, color: 'inherit' }}>
              {opts.label}
            </Typography.Text>
            {opts.count !== undefined && (
              <Typography.Text type="secondary" className="tabular" style={{ fontSize: 12 }}>
                {opts.count.toLocaleString()}
              </Typography.Text>
            )}
          </button>
          {opts.folder && (
            <Dropdown menu={{ items: menu(opts.folder) }} trigger={['click']}>
              <Button
                type="text"
                size="small"
                icon={<MoreOutlined />}
                aria-label={`Actions for folder ${opts.folder.name}`}
              />
            </Dropdown>
          )}
        </Flex>
      </li>
    );
  };

  const listStyle = { listStyle: 'none', margin: 0, padding: 0 } as const;
  const heading = (text: string) => (
    <Typography.Text
      type="secondary"
      style={{ fontSize: 12, textTransform: 'uppercase', letterSpacing: 0.4, padding: '0 8px' }}
    >
      {text}
    </Typography.Text>
  );

  return (
    <nav aria-label="Folders">
      <Flex vertical gap={12}>
        {pinned.length > 0 && (
          <div>
            {heading('Pinned')}
            <ul style={listStyle} aria-label="Pinned folders">
              {pinned.map((f) =>
                row({
                  key: `pin-${f.id}`,
                  scopeValue: f.id,
                  icon: <PushpinFilled style={{ color: token.colorPrimary }} />,
                  label: f.name,
                  count: f.images,
                  folder: f,
                  dropTo: f.id,
                }),
              )}
            </ul>
          </div>
        )}
        <div>
          <Flex justify="space-between" align="center">
            {heading('Folders')}
            {actions.canCreate && (
              <Button
                type="text"
                size="small"
                icon={<FolderAddOutlined />}
                aria-label="New folder"
                onClick={() => actions.onNew(null)}
              />
            )}
          </Flex>
          <ul style={listStyle} aria-label="All folders">
            {row({
              key: 'all',
              scopeValue: 'all',
              icon: <AppstoreOutlined />,
              label: 'All images',
              count: total,
            })}
            {visible.map((f) =>
              row({
                key: f.id,
                scopeValue: f.id,
                icon: <FolderOutlined />,
                label: f.name,
                count: f.images,
                indent: f.depth - 1,
                folder: f,
                dropTo: f.id,
                caret: hasChildren.has(f.id) ? (
                  <Button
                    type="text"
                    size="small"
                    style={{ width: 16, minWidth: 16, padding: 0 }}
                    aria-label={`${collapsed.has(f.id) ? 'Show' : 'Hide'} folders in ${f.name}`}
                    aria-expanded={!collapsed.has(f.id)}
                    icon={collapsed.has(f.id) ? <CaretRightOutlined /> : <CaretDownOutlined />}
                    onClick={() => toggle(f.id)}
                  />
                ) : undefined,
              }),
            )}
            {row({
              key: 'none',
              scopeValue: 'none',
              icon: <InboxOutlined />,
              label: 'Not in a folder',
              count: unfiled,
              dropTo: null,
            })}
          </ul>
        </div>
      </Flex>
    </nav>
  );
}
