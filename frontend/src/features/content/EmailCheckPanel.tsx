import { CheckCircleFilled, CloseCircleFilled, WarningFilled } from '@ant-design/icons';
import { Button, Flex, Typography, theme } from 'antd';
import type { EmailIssue } from './emailCheck';

/** "Check email": problems to fix before sending, errors first; "Show" selects the part. */
export function EmailCheckPanel({
  issues,
  onShow,
}: {
  issues: EmailIssue[];
  onShow: (cid: string) => void;
}) {
  const { token } = theme.useToken();
  const errors = issues.filter((i) => i.level === 'error').length;
  const warnings = issues.length - errors;

  return (
    <div>
      <Typography.Title level={5} style={{ marginTop: 0, marginBottom: 2 }}>
        Check email
      </Typography.Title>
      <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
        Checked again as you edit. Errors stop the email working for some people; warnings make it
        worse.
      </Typography.Paragraph>
      {issues.length === 0 ? (
        <Flex align="center" gap={8} role="status">
          <CheckCircleFilled style={{ color: token.colorSuccess, fontSize: 18 }} />
          <Typography.Text>No problems found.</Typography.Text>
        </Flex>
      ) : (
        <>
          <Typography.Text strong role="status">
            {errors > 0 && `${errors} ${errors === 1 ? 'error' : 'errors'}`}
            {errors > 0 && warnings > 0 && ', '}
            {warnings > 0 && `${warnings} ${warnings === 1 ? 'warning' : 'warnings'}`}
          </Typography.Text>
          <ul aria-label="Problems" style={{ listStyle: 'none', padding: 0, margin: '8px 0 0' }}>
            {issues.map((i, n) => (
              <li
                key={n}
                style={{
                  display: 'flex',
                  gap: 8,
                  padding: '8px 0',
                  borderTop: `1px solid ${token.colorBorderSecondary}`,
                  fontSize: 13,
                }}
              >
                {i.level === 'error' ? (
                  <CloseCircleFilled
                    aria-label="Error"
                    style={{ color: token.colorError, marginTop: 3 }}
                  />
                ) : (
                  <WarningFilled
                    aria-label="Warning"
                    style={{ color: token.colorWarning, marginTop: 3 }}
                  />
                )}
                <span style={{ flex: 1 }}>
                  {i.message}
                  {i.cid && (
                    <Button
                      type="link"
                      size="small"
                      style={{ padding: '0 4px', height: 'auto' }}
                      onClick={() => onShow(i.cid!)}
                    >
                      Show
                    </Button>
                  )}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}
