import { Breadcrumb, Flex, Space, Typography } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

export interface Crumb {
  label: string;
  to?: string;
}

interface Props {
  title: ReactNode;
  subtitle?: ReactNode;
  breadcrumb?: Crumb[];
  /** Shown next to the title, e.g. a status tag. */
  tags?: ReactNode;
  /** Page actions, right-aligned (wrap under the title on small screens). */
  extra?: ReactNode;
}

/** The same header on every page: breadcrumb, title, context and actions. */
export function PageHeader({ title, subtitle, breadcrumb, tags, extra }: Props) {
  return (
    <header style={{ marginBottom: 20 }}>
      {breadcrumb && breadcrumb.length > 0 && (
        <Breadcrumb
          style={{ marginBottom: 8 }}
          items={breadcrumb.map((c) => ({
            key: c.label,
            title: c.to ? <Link to={c.to}>{c.label}</Link> : c.label,
          }))}
        />
      )}
      <Flex justify="space-between" align="flex-start" gap={16} wrap>
        <div style={{ minWidth: 0 }}>
          <Space size={12} align="center" wrap>
            <Typography.Title level={3} style={{ margin: 0 }}>
              {title}
            </Typography.Title>
            {tags}
          </Space>
          {subtitle && (
            <Typography.Paragraph type="secondary" style={{ margin: '4px 0 0' }}>
              {subtitle}
            </Typography.Paragraph>
          )}
        </div>
        {extra && (
          <Space wrap size={8} className="mp-page-actions">
            {extra}
          </Space>
        )}
      </Flex>
    </header>
  );
}
