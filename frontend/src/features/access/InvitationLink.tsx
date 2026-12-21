import { CopyOutlined } from '@ant-design/icons';
import { Button, Input, Space, Typography } from 'antd';
import { copyText } from '@/shared/copyText';
import { formatDateTime } from '@/shared/ui/format';
import { useToast } from '@/shared/ui/toast';

/** An invitation link with a copy button; the field stays selectable when copying is not allowed. */
export function InvitationLink({ link, expiresAt }: { link: string; expiresAt: string }) {
  const toast = useToast();

  const copy = async () => {
    try {
      await copyText(link);
      toast.success('Invitation link copied.');
    } catch {
      toast.error('Could not copy; select the link and copy it.');
    }
  };

  return (
    <div>
      <Space.Compact style={{ width: '100%' }}>
        <Input
          readOnly
          value={link}
          aria-label="Invitation link"
          onFocus={(e) => e.currentTarget.select()}
        />
        <Button type="primary" icon={<CopyOutlined />} onClick={() => void copy()}>
          Copy link
        </Button>
      </Space.Compact>
      <Typography.Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        Works once, until {formatDateTime(expiresAt)}. Share it only with the invited person: it
        lets them set the password of this account.
      </Typography.Text>
    </div>
  );
}
