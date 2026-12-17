import { Result } from 'antd';
import { PageHeader } from '@/shared/ui/PageHeader';

/** Stands in for a menu page that a later build step delivers, so no menu link leads nowhere. */
export function PlannedPage({ title, step }: { title: string; step: string }) {
  return (
    <>
      <PageHeader title={title} />
      <Result
        status="info"
        title={`${title} is not built yet`}
        subTitle={`This page arrives in build step ${step} (see project_plan.md).`}
      />
    </>
  );
}
