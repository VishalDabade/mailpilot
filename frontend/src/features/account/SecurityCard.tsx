import { useState } from 'react';
import { Alert, App, Button, Card, Flex, Input, Modal, Space, Spin, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { mfaApi, type MfaEnrollment } from './api';

type Dialog = { kind: 'setup'; enrollment: MfaEnrollment } | { kind: 'disable' } | { kind: 'regenerate' } | null;

const errorText = (e: unknown) => (e instanceof ApiError ? e.message : 'That did not work. Try again.');

/** Two-step sign-in with an authenticator app (plan 9.1): set up, new recovery codes, turn off. */
export function SecurityCard() {
  const { message } = App.useApp();
  const status = useApiQuery('mfa-status', (s) => mfaApi.status(s));
  const [dialog, setDialog] = useState<Dialog>(null);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [codes, setCodes] = useState<string[] | null>(null);

  const open = (next: Dialog) => {
    setCode('');
    setError('');
    setDialog(next);
  };

  const startSetup = async () => {
    setBusy(true);
    try {
      open({ kind: 'setup', enrollment: (await mfaApi.enroll()).data });
    } catch (e) {
      message.error(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const submit = async () => {
    if (!dialog) return;
    setBusy(true);
    setError('');
    try {
      if (dialog.kind === 'setup') {
        setCodes((await mfaApi.confirm(code)).data.recoveryCodes);
        message.success('Two-step sign-in is on');
      } else if (dialog.kind === 'regenerate') {
        setCodes((await mfaApi.regenerate(code)).data.recoveryCodes);
      } else {
        await mfaApi.disable(code);
        message.success('Two-step sign-in is off');
      }
      setDialog(null);
      status.reload();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const download = () => {
    const blob = new Blob([`MailPilot recovery codes\n\n${codes?.join('\n')}\n\nEach code works once.\n`], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'mailpilot-recovery-codes.txt';
    a.click();
    URL.revokeObjectURL(url);
  };

  const s = status.data;
  return (
    <Card title="Two-step sign-in">
      {status.isLoading && <Spin aria-label="Loading security settings" />}
      {status.error && <Alert type="error" showIcon title="Security settings could not be loaded" description={status.error.message} />}
      {s && (
        <Space orientation="vertical" size="middle" style={{ width: '100%' }}>
          <Flex gap="small" align="center" wrap>
            {s.enabled ? <Tag color="green">On</Tag> : <Tag>Off</Tag>}
            {s.required && <Tag color="blue">Required for your account</Tag>}
            <Typography.Text type="secondary">
              {s.enabled
                ? `Since ${dayjs(s.enabledAt).format('D MMM YYYY')} · ${s.recoveryCodesLeft} recovery codes left`
                : 'Sign in with your password and a code from an authenticator app.'}
            </Typography.Text>
          </Flex>
          {s.enabled && s.recoveryCodesLeft <= 3 && (
            <Alert type="warning" showIcon title="You are running out of recovery codes. Create new ones." />
          )}
          <Space wrap>
            {!s.enabled && (
              <Button type="primary" loading={busy} onClick={startSetup}>
                Set up
              </Button>
            )}
            {s.enabled && <Button onClick={() => open({ kind: 'regenerate' })}>New recovery codes</Button>}
            {s.enabled && !s.required && (
              <Button danger onClick={() => open({ kind: 'disable' })}>
                Turn off
              </Button>
            )}
          </Space>
        </Space>
      )}

      <Modal
        open={dialog !== null}
        title={
          dialog?.kind === 'setup' ? 'Set up two-step sign-in' : dialog?.kind === 'disable' ? 'Turn off two-step sign-in' : 'New recovery codes'
        }
        okText={dialog?.kind === 'setup' ? 'Turn on' : dialog?.kind === 'disable' ? 'Turn off' : 'Create new codes'}
        okButtonProps={{ danger: dialog?.kind === 'disable', disabled: code.replace(/\s/g, '').length !== 6 }}
        confirmLoading={busy}
        onOk={submit}
        onCancel={() => setDialog(null)}
        destroyOnHidden
      >
        {dialog?.kind === 'setup' && (
          <Space orientation="vertical" style={{ width: '100%' }}>
            <Typography.Text>
              1. In your authenticator app (Google Authenticator, Microsoft Authenticator, 1Password, …) add an account and scan
              this code.
            </Typography.Text>
            <img src={dialog.enrollment.qrCode} width={200} height={200} alt="QR code for your authenticator app" />
            <Typography.Text type="secondary">
              Can't scan? Enter this key: <Typography.Text code copyable>{dialog.enrollment.secret}</Typography.Text>
            </Typography.Text>
            <Typography.Text>2. Enter the 6-digit code the app shows.</Typography.Text>
          </Space>
        )}
        {dialog?.kind === 'disable' && (
          <Typography.Paragraph>Signing in will need only your password. Enter a current code from your app to confirm.</Typography.Paragraph>
        )}
        {dialog?.kind === 'regenerate' && (
          <Typography.Paragraph>Your old recovery codes stop working. Enter a current code from your app to confirm.</Typography.Paragraph>
        )}
        <Input
          aria-label="Code from your app"
          placeholder="123 456"
          inputMode="numeric"
          autoComplete="one-time-code"
          maxLength={7}
          value={code}
          onChange={(e) => setCode(e.target.value)}
          onPressEnter={submit}
          style={{ marginTop: 12, letterSpacing: '0.2em' }}
        />
        {error && <Alert type="error" showIcon title={error} style={{ marginTop: 12 }} />}
      </Modal>

      <Modal
        open={codes !== null}
        title="Save your recovery codes"
        closable={false}
        maskClosable={false}
        footer={
          <Space>
            <Button onClick={download}>Download</Button>
            <Button type="primary" onClick={() => setCodes(null)}>
              I saved them
            </Button>
          </Space>
        }
      >
        <Typography.Paragraph>
          If you lose your phone, each code signs you in once. Store them somewhere safe. They are shown only now.
        </Typography.Paragraph>
        <Typography.Paragraph copyable={{ text: codes?.join('\n') }}>
          <ul style={{ columns: 2, fontFamily: 'monospace', paddingLeft: 20 }}>
            {codes?.map((c) => (
              <li key={c}>{c}</li>
            ))}
          </ul>
        </Typography.Paragraph>
      </Modal>
    </Card>
  );
}
