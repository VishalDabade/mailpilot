import {
  CheckCircleOutlined,
  ClockCircleOutlined,
  CloseCircleOutlined,
  EditOutlined,
  ExperimentOutlined,
  ExclamationCircleOutlined,
  MailOutlined,
  MinusCircleOutlined,
  StopOutlined,
  SyncOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import { Tag } from 'antd';
import type { ReactNode } from 'react';
import { humanize } from './format';

const STYLES: Record<string, { color: string; icon: ReactNode }> = {
  ACTIVE: { color: 'success', icon: <CheckCircleOutlined /> },
  PUBLISHED: { color: 'success', icon: <CheckCircleOutlined /> },
  TRIAL: { color: 'processing', icon: <ClockCircleOutlined /> },
  TRIALING: { color: 'processing', icon: <ClockCircleOutlined /> },
  GRACE: { color: 'warning', icon: <ExclamationCircleOutlined /> },
  READ_ONLY: { color: 'warning', icon: <ExclamationCircleOutlined /> },
  SUSPENDED: { color: 'error', icon: <StopOutlined /> },
  CLOSED: { color: 'default', icon: <CloseCircleOutlined /> },
  DRAFT: { color: 'default', icon: <EditOutlined /> },
  RETIRED: { color: 'default', icon: <MinusCircleOutlined /> },
  AVAILABLE: { color: 'success', icon: <CheckCircleOutlined /> },
  BETA: { color: 'processing', icon: <ExperimentOutlined /> },
  COMING_SOON: { color: 'default', icon: <ClockCircleOutlined /> },
  INVITED: { color: 'processing', icon: <MailOutlined /> },
  DISABLED: { color: 'default', icon: <StopOutlined /> },
  INACTIVE: { color: 'default', icon: <MinusCircleOutlined /> },
  PENDING: { color: 'processing', icon: <ClockCircleOutlined /> },
  SUBSCRIBED: { color: 'success', icon: <CheckCircleOutlined /> },
  UNSUBSCRIBED: { color: 'default', icon: <MinusCircleOutlined /> },
  BOUNCED: { color: 'error', icon: <ExclamationCircleOutlined /> },
  COMPLAINED: { color: 'error', icon: <ExclamationCircleOutlined /> },
  SUPPRESSED: { color: 'error', icon: <StopOutlined /> },
  APPROVED: { color: 'success', icon: <CheckCircleOutlined /> },
  REJECTED: { color: 'error', icon: <CloseCircleOutlined /> },
  CANCELLED: { color: 'default', icon: <StopOutlined /> },
  UPCOMING: { color: 'processing', icon: <ClockCircleOutlined /> },
  EXPIRED: { color: 'warning', icon: <ExclamationCircleOutlined /> },
  ENDED: { color: 'default', icon: <StopOutlined /> },
  PRE_JOINING: { color: 'processing', icon: <ClockCircleOutlined /> },
  SEPARATED: { color: 'default', icon: <MinusCircleOutlined /> },
  UPLOADED: { color: 'default', icon: <UploadOutlined /> },
  QUEUED: { color: 'processing', icon: <ClockCircleOutlined /> },
  RUNNING: { color: 'processing', icon: <SyncOutlined spin /> },
  DONE: { color: 'success', icon: <CheckCircleOutlined /> },
  FAILED: { color: 'error', icon: <CloseCircleOutlined /> },
  VERIFIED: { color: 'success', icon: <CheckCircleOutlined /> },
  SCHEDULED: { color: 'processing', icon: <ClockCircleOutlined /> },
  PROCESSING: { color: 'processing', icon: <SyncOutlined spin /> },
  SENDING: { color: 'processing', icon: <SyncOutlined spin /> },
  SENT: { color: 'success', icon: <CheckCircleOutlined /> },
  PAUSED: { color: 'warning', icon: <ExclamationCircleOutlined /> },
  ARCHIVED: { color: 'default', icon: <MinusCircleOutlined /> },
  NEEDS_ATTENTION: { color: 'warning', icon: <ExclamationCircleOutlined /> },
};

/** Status as a tag with text and icon (never colour alone). */
export function StatusBadge({ status }: { status: string }) {
  const style = STYLES[status] ?? { color: 'default', icon: null };
  return (
    <Tag color={style.color} icon={style.icon} style={{ marginInlineEnd: 0 }}>
      {humanize(status)}
    </Tag>
  );
}
