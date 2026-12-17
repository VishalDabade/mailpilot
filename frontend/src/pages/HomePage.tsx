import { Card, Typography } from 'antd';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';

/** The landing page after sign-in. The real dashboard (module.md section 1) arrives in step T-04. */
export function HomePage() {
  const { user } = useAuth();
  return (
    <>
      <PageHeader
        title={`Welcome, ${user?.name ?? ''}`}
        subtitle="Your email marketing workspace"
      />
      <Card>
        <Typography.Paragraph style={{ marginBottom: 0 }}>
          The dashboard with campaign, contact and delivery figures is added in step T-04. Use the
          menu to open the modules you have access to.
        </Typography.Paragraph>
      </Card>
    </>
  );
}
