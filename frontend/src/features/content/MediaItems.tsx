import {
  CopyOutlined,
  DeleteOutlined,
  DownloadOutlined,
  EditOutlined,
  EyeOutlined,
  FolderOutlined,
  MoreOutlined,
  PushpinFilled,
  PushpinOutlined,
} from '@ant-design/icons';
import {
  Button,
  Checkbox,
  Col,
  Dropdown,
  Flex,
  Row,
  Table,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import type { DragEvent } from 'react';
import { formatDate, formatDateTime } from '@/shared/ui/format';
import { downloadUrl, formatBytes, typeLabel, type MediaAsset } from './mediaApi';
import { DRAG_TYPE } from './mediaFolders';

export interface ItemActions {
  canUpdate: boolean;
  canDelete: boolean;
  selected: Set<string>;
  onSelect: (id: string, on: boolean) => void;
  onOpen: (a: MediaAsset) => void;
  onRename: (a: MediaAsset) => void;
  onMove: (ids: string[], current?: string | null) => void;
  onTogglePin: (a: MediaAsset) => void;
  onCopyLink: (a: MediaAsset) => void;
  onDelete: (a: MediaAsset) => void;
  /** "Campaigns › 2026": shown with each image while searching every folder. */
  folderOf?: (a: MediaAsset) => string;
}

function itemMenu(a: MediaAsset, x: ItemActions): MenuProps['items'] {
  return [
    { key: 'open', icon: <EyeOutlined />, label: 'Open', onClick: () => x.onOpen(a) },
    {
      key: 'pin',
      icon: a.pinned ? <PushpinFilled /> : <PushpinOutlined />,
      label: a.pinned ? 'Unpin' : 'Pin to top',
      onClick: () => x.onTogglePin(a),
    },
    ...(x.canUpdate
      ? [
          { key: 'rename', icon: <EditOutlined />, label: 'Rename', onClick: () => x.onRename(a) },
          {
            key: 'move',
            icon: <FolderOutlined />,
            label: 'Move to folder…',
            onClick: () => x.onMove([a.id], a.folderId),
          },
        ]
      : []),
    { key: 'copy', icon: <CopyOutlined />, label: 'Copy link', onClick: () => x.onCopyLink(a) },
    {
      key: 'download',
      icon: <DownloadOutlined />,
      label: (
        <a href={downloadUrl(a)} download={a.name}>
          Download original
        </a>
      ),
    },
    ...(x.canDelete
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete',
            onClick: () => x.onDelete(a),
          },
        ]
      : []),
  ];
}

function dragStart(e: DragEvent, a: MediaAsset, x: ItemActions) {
  const ids = x.selected.has(a.id) ? [...x.selected] : [a.id];
  e.dataTransfer.setData(DRAG_TYPE, JSON.stringify(ids));
  e.dataTransfer.effectAllowed = 'move';
}

function MediaTile({ a, x }: { a: MediaAsset; x: ItemActions }) {
  const { token } = theme.useToken();
  const checked = x.selected.has(a.id);
  return (
    <div
      draggable={x.canUpdate}
      onDragStart={(e) => dragStart(e, a, x)}
      className="media-tile mp-lift"
      style={{
        position: 'relative',
        border: `1px solid ${checked ? token.colorPrimary : token.colorBorderSecondary}`,
        boxShadow: checked ? `0 0 0 1px ${token.colorPrimary}` : undefined,
        borderRadius: token.borderRadiusLG,
        overflow: 'hidden',
        background: token.colorBgContainer,
      }}
    >
      <button
        type="button"
        onClick={() => x.onOpen(a)}
        aria-label={`Open ${a.name}`}
        style={{
          all: 'unset',
          cursor: 'pointer',
          display: 'flex',
          width: '100%',
          aspectRatio: '4 / 3',
          // a light checkerboard, so transparent images show as such
          background: `conic-gradient(${token.colorFillQuaternary} 25%, ${token.colorBgContainer} 0 50%, ${token.colorFillQuaternary} 0 75%, ${token.colorBgContainer} 0) 0 0 / 16px 16px`,
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <img
          src={a.thumbUrl}
          alt={a.altText ?? ''}
          loading="lazy"
          draggable={false}
          style={{ maxWidth: '100%', maxHeight: '100%', objectFit: 'contain' }}
        />
      </button>
      <Checkbox
        checked={checked}
        aria-label={`Select ${a.name}`}
        onChange={(e) => x.onSelect(a.id, e.target.checked)}
        style={{
          position: 'absolute',
          top: 8,
          left: 8,
          background: token.colorBgContainer,
          borderRadius: 4,
          padding: '0 2px',
        }}
      />
      <Tooltip title={a.pinned ? 'Unpin' : 'Pin to top'}>
        <Button
          size="small"
          shape="circle"
          aria-label={a.pinned ? `Unpin ${a.name}` : `Pin ${a.name}`}
          aria-pressed={a.pinned}
          icon={
            a.pinned ? <PushpinFilled style={{ color: token.colorPrimary }} /> : <PushpinOutlined />
          }
          onClick={() => x.onTogglePin(a)}
          style={{ position: 'absolute', top: 6, right: 6, opacity: a.pinned ? 1 : 0.85 }}
        />
      </Tooltip>
      <Flex align="center" gap={4} style={{ padding: '6px 4px 8px 10px' }}>
        <Flex vertical style={{ flex: 1, minWidth: 0 }}>
          <Typography.Text ellipsis style={{ fontWeight: 500 }}>
            {a.name}
          </Typography.Text>
          <Typography.Text type="secondary" className="tabular" style={{ fontSize: 12 }} ellipsis>
            {x.folderOf
              ? x.folderOf(a)
              : `${typeLabel(a.contentType)} · ${a.width}×${a.height} · ${formatBytes(a.sizeBytes)}`}
          </Typography.Text>
        </Flex>
        <Dropdown menu={{ items: itemMenu(a, x) }} trigger={['click']}>
          <Button
            type="text"
            size="small"
            icon={<MoreOutlined />}
            aria-label={`Actions for ${a.name}`}
          />
        </Dropdown>
      </Flex>
    </div>
  );
}

export function MediaGrid({
  items,
  x,
  label,
}: {
  items: MediaAsset[];
  x: ItemActions;
  label: string;
}) {
  return (
    <Row gutter={[16, 16]} role="list" aria-label={label}>
      {items.map((a) => (
        <Col key={a.id} xs={12} sm={8} md={8} lg={6} xxl={4} role="listitem">
          <MediaTile a={a} x={x} />
        </Col>
      ))}
    </Row>
  );
}

export function MediaList({
  items,
  x,
  label,
  folderName,
}: {
  items: MediaAsset[];
  x: ItemActions;
  label: string;
  folderName: (a: MediaAsset) => string;
}) {
  const { token } = theme.useToken();
  return (
    <Table<MediaAsset>
      rowKey="id"
      aria-label={label}
      dataSource={items}
      pagination={false}
      size="small"
      scroll={{ x: 'max-content' }}
      rowSelection={{
        selectedRowKeys: items.filter((a) => x.selected.has(a.id)).map((a) => a.id),
        onSelect: (a, on) => x.onSelect(a.id, on),
        onSelectAll: (on, _rows, changed) => changed.forEach((a) => x.onSelect(a.id, on)),
        getCheckboxProps: (a) => ({ 'aria-label': `Select ${a.name}` }),
      }}
      onRow={(a) => ({
        draggable: x.canUpdate,
        onDragStart: (e) => dragStart(e, a, x),
      })}
      columns={[
        {
          title: '',
          key: 'thumb',
          width: 64,
          render: (_: unknown, a) => (
            <button
              type="button"
              onClick={() => x.onOpen(a)}
              aria-label={`Open ${a.name}`}
              style={{ all: 'unset', cursor: 'pointer', display: 'block' }}
            >
              <img
                src={a.thumbUrl}
                alt={a.altText ?? ''}
                loading="lazy"
                draggable={false}
                style={{
                  width: 48,
                  height: 36,
                  objectFit: 'contain',
                  background: token.colorFillQuaternary,
                  borderRadius: token.borderRadiusSM,
                  display: 'block',
                }}
              />
            </button>
          ),
        },
        {
          title: 'Name',
          key: 'name',
          render: (_: unknown, a) => (
            <Flex align="center" gap={6} style={{ maxWidth: 320 }}>
              {a.pinned && (
                <PushpinFilled aria-label="Pinned" style={{ color: token.colorPrimary }} />
              )}
              <Typography.Text ellipsis>{a.name}</Typography.Text>
            </Flex>
          ),
        },
        { title: 'Folder', key: 'folder', render: (_: unknown, a) => folderName(a) },
        { title: 'Type', key: 'type', render: (_: unknown, a) => typeLabel(a.contentType) },
        {
          title: 'Dimensions',
          key: 'dim',
          render: (_: unknown, a) => (
            <span className="tabular">
              {a.width} × {a.height}
            </span>
          ),
        },
        {
          title: 'Size',
          key: 'size',
          align: 'right',
          render: (_: unknown, a) => <span className="tabular">{formatBytes(a.sizeBytes)}</span>,
        },
        { title: 'Uploaded by', dataIndex: 'ownerName', key: 'owner' },
        {
          title: 'Uploaded',
          key: 'createdAt',
          render: (_: unknown, a) => (
            <Tooltip title={formatDateTime(a.createdAt)}>
              <span className="tabular">{formatDate(a.createdAt)}</span>
            </Tooltip>
          ),
        },
        {
          title: '',
          key: 'actions',
          align: 'right',
          render: (_: unknown, a) => (
            <Dropdown menu={{ items: itemMenu(a, x) }} trigger={['click']}>
              <Button
                type="text"
                size="small"
                icon={<MoreOutlined />}
                aria-label={`Actions for ${a.name}`}
              />
            </Dropdown>
          ),
        },
      ]}
    />
  );
}
