import { Empty, theme } from 'antd';
import type { Key, ReactNode } from 'react';

/**
 * A short list of rows with a thin line between them. Ant Design 6 deprecates `List` (its successor
 * `Listy` is a virtual list for long feeds), so short lists on cards use this instead.
 */
export function SimpleList<T>({
  items,
  rowKey,
  renderItem,
  size = 'default',
  emptyText,
}: {
  items: T[];
  rowKey: (item: T) => Key;
  renderItem: (item: T, index: number) => ReactNode;
  size?: 'small' | 'default';
  /** Shown when there are no rows; nothing when left out. */
  emptyText?: ReactNode;
}) {
  const { token } = theme.useToken();
  if (items.length === 0) {
    return emptyText ? (
      <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyText} />
    ) : null;
  }
  const padding = size === 'small' ? '8px 0' : '12px 0';
  return (
    <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
      {items.map((item, i) => (
        <li
          key={rowKey(item)}
          style={{
            padding,
            borderBottom: i < items.length - 1 ? `1px solid ${token.colorSplit}` : undefined,
          }}
        >
          {renderItem(item, i)}
        </li>
      ))}
    </ul>
  );
}
