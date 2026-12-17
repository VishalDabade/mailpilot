import { CodeOutlined, LayoutOutlined } from '@ant-design/icons';
import { Card, Col, Flex, Row, Spin, Tag, Typography, theme } from 'antd';
import { Link } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { formatDateTime } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { CreateTemplateButtons } from './TemplatesPage';
import { EDITOR_LABELS, editorPath, TEMPLATE_PERMS, templatesApi } from './templateApi';

/** Where the menu's "Email builder" leads: start a new email, or carry on with a recent one. */
export function BuilderStartPage() {
  const { token } = theme.useToken();
  const { hasPermission } = useAuth();
  const recent = useApiQuery('templates-recent', (s) =>
    templatesApi.list({ page: 0, size: 6, sort: 'updatedAt,desc' }, s),
  );
  const ways = [
    {
      icon: <LayoutOutlined />,
      title: 'Drag and drop',
      text: 'Build the email from blocks: text, images, buttons and columns. It works on phones and in every common email program.',
    },
    {
      icon: <CodeOutlined />,
      title: 'Code your own',
      text: 'Write or paste your own HTML, or import an .html file, and see the email next to the code.',
    },
  ];
  return (
    <>
      <PageHeader
        title="Email builder"
        subtitle="Start a new email, or carry on with one you edited lately."
        extra={hasPermission(TEMPLATE_PERMS.create) && <CreateTemplateButtons />}
      />
      <Row gutter={[16, 16]}>
        {ways.map((w) => (
          <Col key={w.title} xs={24} md={12}>
            <Card>
              <Flex gap={16} align="flex-start">
                <span style={{ fontSize: 28, color: token.colorPrimary }}>{w.icon}</span>
                <div>
                  <Typography.Title level={5} style={{ marginTop: 0 }}>
                    {w.title}
                  </Typography.Title>
                  <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>
                    {w.text}
                  </Typography.Paragraph>
                </div>
              </Flex>
            </Card>
          </Col>
        ))}
      </Row>
      <Typography.Title level={5} style={{ marginTop: 24 }}>
        Recently edited
      </Typography.Title>
      {recent.isLoading ? (
        <Spin />
      ) : (recent.data ?? []).length === 0 ? (
        <Typography.Text type="secondary">
          Nothing yet. Your templates will show here.
        </Typography.Text>
      ) : (
        <Card styles={{ body: { padding: 0 } }}>
          <ul
            aria-label="Recently edited templates"
            style={{ listStyle: 'none', margin: 0, padding: 0 }}
          >
            {(recent.data ?? []).map((t, i) => (
              <li
                key={t.id}
                style={{
                  padding: '12px 16px',
                  borderTop: i ? `1px solid ${token.colorBorderSecondary}` : undefined,
                }}
              >
                <Flex align="center" gap={12} wrap>
                  <Link to={editorPath(t)} style={{ fontWeight: 600 }}>
                    {t.name}
                  </Link>
                  <Tag>{EDITOR_LABELS[t.editor]}</Tag>
                  <div style={{ flex: 1 }} />
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    Edited {formatDateTime(t.updatedAt)} by {t.updatedByName}
                  </Typography.Text>
                </Flex>
              </li>
            ))}
          </ul>
          <div
            style={{ padding: '8px 16px', borderTop: `1px solid ${token.colorBorderSecondary}` }}
          >
            <Link to="/templates">All templates</Link>
          </div>
        </Card>
      )}
    </>
  );
}
