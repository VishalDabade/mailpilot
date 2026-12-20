import { ThunderboltOutlined } from '@ant-design/icons';
import { Button } from 'antd';
import { useState } from 'react';
import { useAuth } from '@/shared/auth/useAuth';
import { ACCOUNT_PERMS } from './accountApi';
import { SendingAccountDialog } from './SendingAccountDialog';

/** "Add sending account": provider, sender and inbox in one form. Hidden without both create permissions. */
export function AddAccountButton({
  onSaved,
  primary = false,
}: {
  onSaved: () => void;
  primary?: boolean;
}) {
  const { hasPermission } = useAuth();
  const [open, setOpen] = useState(false);
  if (!ACCOUNT_PERMS.every((p) => hasPermission(p))) return null;
  return (
    <>
      <Button
        type={primary ? 'primary' : 'default'}
        icon={<ThunderboltOutlined />}
        onClick={() => setOpen(true)}
      >
        Add sending account
      </Button>
      {open && (
        <SendingAccountDialog
          open
          onClose={() => setOpen(false)}
          onSaved={() => {
            setOpen(false);
            onSaved();
          }}
        />
      )}
    </>
  );
}
