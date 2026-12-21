/**
 * Add or change a mailbox read for bounces and replies (T-01). It signs in with a password, or for Microsoft
 * 365 / Office 365 with an app registered in Microsoft Entra (OAuth, client credentials), through Microsoft
 * Graph or over IMAP: Microsoft no longer allows IMAP sign-in with a password.
 */
import {
  Alert,
  Col,
  Collapse,
  Form,
  Input,
  InputNumber,
  Modal,
  Row,
  Segmented,
  Select,
  Switch,
  Typography,
} from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import {
  IMAP_SECURITY,
  MICROSOFT_IMAP,
  viaMicrosoft,
  type BounceMailbox,
  type MailboxAuth,
  type MailboxInput,
} from './bounceApi';
import type { SmtpSecurity } from './providerApi';

interface Values {
  name: string;
  authMethod: MailboxAuth;
  host: string;
  port: number | null;
  security: SmtpSecurity;
  username: string;
  password: string;
  tenantId: string;
  clientId: string;
  folder: string;
  enabled: boolean;
}

const FIELDS: (keyof Values)[] = [
  'name',
  'authMethod',
  'host',
  'port',
  'security',
  'username',
  'password',
  'tenantId',
  'clientId',
  'folder',
];

const GUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** What to do in Microsoft Entra (and for IMAP in Exchange Online), once, by an administrator. */
export function MicrosoftSetup({ graph }: { graph: boolean }) {
  return (
    <Collapse
      size="small"
      style={{ marginBottom: 16 }}
      items={[
        {
          key: 'setup',
          label: 'How to set up Microsoft 365 (an administrator does this once)',
          children: (
            <ol style={{ margin: 0, paddingInlineStart: 18 }}>
              <li>
                In{' '}
                <Typography.Text strong>
                  Microsoft Entra admin center → App registrations
                </Typography.Text>
                , choose <em>New registration</em> (for example “MailPilot mailbox reader”; single
                tenant; no redirect URI).
              </li>
              <li>
                <Typography.Text strong>
                  API permissions → Add a permission{graph ? '' : ' → APIs my organization uses'}
                </Typography.Text>{' '}
                → <em>{graph ? 'Microsoft Graph' : 'Office 365 Exchange Online'}</em> →{' '}
                <em>Application permissions</em> →{' '}
                <Typography.Text code>{graph ? 'Mail.Read' : 'IMAP.AccessAsApp'}</Typography.Text>.
                Then <em>Grant admin consent</em>.
              </li>
              <li>
                <Typography.Text strong>
                  Certificates &amp; secrets → New client secret
                </Typography.Text>
                . Copy its <em>Value</em> (shown once), not its ID.
              </li>
              <li>
                From the app’s <em>Overview</em>, copy the <em>Directory (tenant) ID</em> and the{' '}
                <em>Application (client) ID</em>.
                {!graph && (
                  <>
                    {' '}
                    From <em>Enterprise applications</em> → the same app, copy its{' '}
                    <em>Object ID</em>.
                  </>
                )}
              </li>
              {graph ? <GraphLimit /> : <ImapAccess />}
            </ol>
          ),
        },
      ]}
    />
  );
}

const code = { fontSize: 12 };

/** Mail.Read lets the app read every mailbox; this keeps it to one. */
function GraphLimit() {
  return (
    <li>
      Recommended: the permission covers every mailbox in the organization. Limit the app to this
      one in <Typography.Text strong>Exchange Online PowerShell</Typography.Text> (
      <Typography.Text code style={code}>
        Connect-ExchangeOnline
      </Typography.Text>
      ):
      <Typography.Paragraph copyable style={{ margin: '6px 0 0' }}>
        <Typography.Text code style={code}>
          New-ApplicationAccessPolicy -AppId &lt;client id&gt; -PolicyScopeGroupId &lt;mailbox
          address&gt; -AccessRight RestrictAccess -Description &quot;MailPilot&quot;
        </Typography.Text>
      </Typography.Paragraph>
    </li>
  );
}

function ImapAccess() {
  return (
    <>
      <li>
        In <Typography.Text strong>Exchange Online PowerShell</Typography.Text> (
        <Typography.Text code style={code}>
          Connect-ExchangeOnline
        </Typography.Text>
        ), let the app into the mailbox:
        <Typography.Paragraph copyable style={{ margin: '6px 0 0' }}>
          <Typography.Text code style={code}>
            New-ServicePrincipal -AppId &lt;client id&gt; -ObjectId &lt;enterprise app object id&gt;
          </Typography.Text>
        </Typography.Paragraph>
        <Typography.Paragraph copyable style={{ margin: '4px 0 0' }}>
          <Typography.Text code style={code}>
            Add-MailboxPermission -Identity &lt;mailbox address&gt; -User &lt;enterprise app object
            id&gt; -AccessRights FullAccess
          </Typography.Text>
        </Typography.Paragraph>
      </li>
      <li>
        Make sure IMAP is on for the mailbox (Microsoft 365 admin center → Users → the user → Mail →
        Manage email apps → IMAP).
      </li>
    </>
  );
}

export function BounceMailboxDialog({
  mailbox,
  onSave,
  onClose,
}: {
  /** Null adds a new one. */
  mailbox: BounceMailbox | null;
  /** Throws to keep the dialog open with the error. */
  onSave: (input: MailboxInput) => Promise<void>;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Values>();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const editing = mailbox !== null;
  // Microsoft 365's server is filled in, not chosen
  const byPassword = mailbox && !viaMicrosoft(mailbox.authMethod) ? mailbox : null;
  const auth = Form.useWatch('authMethod', form) ?? mailbox?.authMethod ?? 'PASSWORD';
  const microsoft = viaMicrosoft(auth);
  const graph = auth === 'GRAPH';
  // a password is no client secret: switching asks for the new one
  const secretKept = editing && viaMicrosoft(mailbox.authMethod) === microsoft;

  const submit = async (v: Values) => {
    setBusy(true);
    setError(null);
    const ms = viaMicrosoft(v.authMethod);
    try {
      await onSave({
        name: v.name,
        authMethod: v.authMethod,
        host: ms ? MICROSOFT_IMAP.host : v.host,
        port: ms ? MICROSOFT_IMAP.port : v.port,
        security: ms ? MICROSOFT_IMAP.security : v.security,
        username: v.username.trim(),
        password: v.password ?? '',
        tenantId: ms ? (v.tenantId ?? '').trim() : '',
        clientId: ms ? (v.clientId ?? '').trim() : '',
        folder: v.folder?.trim() || 'INBOX',
        enabled: v.enabled,
      });
    } catch (err) {
      if (err instanceof ApiError) {
        form.setFields(
          err.details
            .filter((d) => FIELDS.includes(d.field as keyof Values))
            .map((d) => ({ name: d.field as keyof Values, errors: [d.message] })),
        );
      }
      setError(err instanceof ApiError ? err.message : 'The mailbox could not be saved.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={editing ? `Edit ${mailbox.name}` : 'Add a mailbox'}
      okText={editing ? 'Save and read' : 'Add and read'}
      okButtonProps={{ loading: busy }}
      onOk={() => form.submit()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={640}
    >
      <Typography.Paragraph type="secondary">
        Bounces and replies come back to the From address of each email, for example
        news@yourdomain.com. Enter how to sign in to that mailbox. MailPilot only reads it: nothing
        is marked as read, moved or deleted.
      </Typography.Paragraph>
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 16 }} />
      )}
      <Form<Values>
        form={form}
        layout="vertical"
        requiredMark={false}
        onFinish={(v) => void submit(v)}
        initialValues={{
          name: mailbox?.name ?? '',
          authMethod: mailbox?.authMethod ?? 'PASSWORD',
          host: byPassword?.host ?? '',
          port: byPassword?.port ?? 993,
          security: byPassword?.security ?? 'SSL',
          username: mailbox?.username ?? '',
          password: '',
          tenantId: mailbox?.tenantId ?? '',
          clientId: mailbox?.clientId ?? '',
          folder: mailbox?.folder ?? 'INBOX',
          enabled: mailbox?.enabled ?? true,
        }}
      >
        <Form.Item
          name="name"
          label="Name"
          rules={[{ required: true, whitespace: true, message: 'Give the mailbox a name' }]}
        >
          <Input maxLength={100} placeholder="nexvitait.com inbox" />
        </Form.Item>
        <Form.Item name="authMethod" label="Sign in with">
          <Segmented<MailboxAuth>
            options={[
              { value: 'PASSWORD', label: 'Password' },
              { value: 'GRAPH', label: 'Microsoft 365' },
              { value: 'MICROSOFT', label: 'Microsoft 365 over IMAP' },
            ]}
          />
        </Form.Item>

        {microsoft ? (
          <>
            <Typography.Paragraph type="secondary" style={{ marginTop: -8 }}>
              {graph
                ? 'MailPilot reads the mailbox through Microsoft Graph, signed in as an app you register in Microsoft Entra. The app needs the Mail.Read permission, which can only read.'
                : `MailPilot reads ${MICROSOFT_IMAP.host} on port ${MICROSOFT_IMAP.port} (SSL/TLS), signed in as an app you register in Microsoft Entra. The app needs IMAP.AccessAsApp and full access to the mailbox.`}
            </Typography.Paragraph>
            <MicrosoftSetup graph={graph} />
            <Row gutter={12}>
              <Col xs={24} sm={12}>
                <Form.Item
                  name="tenantId"
                  label="Directory (tenant) ID"
                  rules={[
                    {
                      required: true,
                      whitespace: true,
                      message: 'Enter the Directory (tenant) ID',
                    },
                  ]}
                >
                  <Input
                    maxLength={100}
                    autoComplete="off"
                    placeholder="1b2c3d4e-… or contoso.onmicrosoft.com"
                  />
                </Form.Item>
              </Col>
              <Col xs={24} sm={12}>
                <Form.Item
                  name="clientId"
                  label="Application (client) ID"
                  rules={[
                    {
                      required: true,
                      whitespace: true,
                      message: 'Enter the Application (client) ID',
                    },
                    {
                      validator: (_, v: string) =>
                        !v || GUID.test(v.trim())
                          ? Promise.resolve()
                          : Promise.reject(new Error('It looks like 1b2c3d4e-5f6a-7b8c-…')),
                    },
                  ]}
                >
                  <Input maxLength={100} autoComplete="off" placeholder="1b2c3d4e-5f6a-…" />
                </Form.Item>
              </Col>
            </Row>
            <Form.Item
              name="username"
              label="Mailbox address"
              rules={[
                { required: true, whitespace: true, message: 'Enter the mailbox address' },
                { type: 'email', message: 'Enter an email address' },
              ]}
            >
              <Input maxLength={320} autoComplete="off" placeholder="hntapps@yourdomain.com" />
            </Form.Item>
            <Form.Item
              name="password"
              label="Client secret"
              extra={
                secretKept
                  ? 'Leave empty to keep the saved secret.'
                  : 'The secret’s Value from Certificates & secrets. Kept encrypted; never shown again.'
              }
              rules={secretKept ? [] : [{ required: true, message: 'Enter the client secret' }]}
            >
              <Input.Password maxLength={500} autoComplete="new-password" />
            </Form.Item>
          </>
        ) : (
          <>
            <Row gutter={12}>
              <Col xs={24} sm={12}>
                <Form.Item
                  name="host"
                  label="IMAP server"
                  rules={[{ required: true, whitespace: true, message: 'Enter the IMAP server' }]}
                >
                  <Input maxLength={255} placeholder="imap.hostinger.com" />
                </Form.Item>
              </Col>
              <Col xs={12} sm={6}>
                <Form.Item name="security" label="Security">
                  <Select
                    options={IMAP_SECURITY.map((o) => ({ value: o.value, label: o.label }))}
                    onChange={(v: SmtpSecurity) =>
                      form.setFieldValue(
                        'port',
                        IMAP_SECURITY.find((o) => o.value === v)?.port ?? 993,
                      )
                    }
                  />
                </Form.Item>
              </Col>
              <Col xs={12} sm={6}>
                <Form.Item
                  name="port"
                  label="Port"
                  rules={[{ required: true, message: 'Enter the port' }]}
                >
                  <InputNumber min={1} max={65535} precision={0} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
            </Row>
            <Form.Item
              name="username"
              label="Sign-in name"
              extra="Usually the mailbox's address."
              rules={[{ required: true, whitespace: true, message: 'Enter the sign-in name' }]}
            >
              <Input maxLength={320} autoComplete="off" placeholder="news@yourdomain.com" />
            </Form.Item>
            <Form.Item
              name="password"
              label="Password"
              extra={
                secretKept
                  ? 'Leave empty to keep the saved password.'
                  : 'Kept encrypted; never shown again. For Microsoft 365 or Office 365, choose Microsoft 365 above.'
              }
              rules={secretKept ? [] : [{ required: true, message: 'Enter the password' }]}
            >
              <Input.Password maxLength={500} autoComplete="new-password" />
            </Form.Item>
          </>
        )}
        <Row gutter={12}>
          <Col xs={24} sm={16}>
            <Form.Item
              name="folder"
              label="Folder"
              extra="Where bounces and replies arrive; usually INBOX."
            >
              <Input maxLength={200} />
            </Form.Item>
          </Col>
          <Col xs={24} sm={8}>
            <Form.Item name="enabled" label="Read it" valuePropName="checked">
              <Switch checkedChildren="On" unCheckedChildren="Off" />
            </Form.Item>
          </Col>
        </Row>
      </Form>
    </Modal>
  );
}
