import { CheckCircleFilled, CloseCircleFilled, ExclamationCircleFilled } from '@ant-design/icons';
import { Alert, Button, Card, Descriptions, Flex, Input, Typography, theme } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { SimpleList } from '@/shared/ui/SimpleList';
import { useToast } from '@/shared/ui/toast';
import {
  domainsApi,
  shortHost,
  type HealthItem,
  type HealthLevel,
  type HealthVerdict,
  type SendingDomain,
} from './domainApi';

const ALERT_TYPE: Record<HealthVerdict, 'success' | 'warning' | 'error' | 'info'> = {
  GOOD: 'success',
  AT_RISK: 'warning',
  SPAM: 'error',
  NOT_CHECKED: 'info',
  NO_PROVIDER: 'warning',
};

const LEVEL_LABEL: Record<HealthLevel, string> = {
  OK: 'Passes',
  WARN: 'Could be better',
  FAIL: 'Needs a fix',
};

function LevelIcon({ level }: { level: HealthLevel }) {
  const { token } = theme.useToken();
  const style = { fontSize: 18, marginTop: 2 };
  if (level === 'OK') return <CheckCircleFilled style={{ ...style, color: token.colorSuccess }} />;
  if (level === 'WARN')
    return <ExclamationCircleFilled style={{ ...style, color: token.colorWarning }} />;
  return <CloseCircleFilled style={{ ...style, color: token.colorError }} />;
}

/** The provider's DKIM selector name, for providers whose names differ per account. */
function SelectorForm({
  domain,
  onChange,
}: {
  domain: SendingDomain;
  onChange: (d: SendingDomain) => void;
}) {
  const toast = useToast();
  const [value, setValue] = useState(domain.dkimSelector ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const save = async () => {
    setBusy(true);
    setError(null);
    try {
      const { data } = await domainsApi.setDkimSelector(domain.id, value.trim());
      onChange(data);
      toast.success(value.trim() ? 'Saved and checked again.' : 'Selector removed.');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Flex vertical gap={4} style={{ maxWidth: 460 }}>
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        Uses another DKIM name? Type it (the part before ._domainkey):
      </Typography.Text>
      <Flex gap={8}>
        <Input
          aria-label="DKIM selector"
          placeholder="for example selector1"
          value={value}
          maxLength={100}
          status={error ? 'error' : undefined}
          onChange={(e) => setValue(e.target.value)}
          onPressEnter={() => void save()}
        />
        <Button loading={busy} onClick={() => void save()}>
          Save and check
        </Button>
      </Flex>
      {error && (
        <Typography.Text type="danger" role="alert" style={{ fontSize: 13 }}>
          {error}
        </Typography.Text>
      )}
    </Flex>
  );
}

function Item({
  item,
  domain,
  canEdit,
  onChange,
}: {
  item: HealthItem;
  domain: SendingDomain;
  canEdit: boolean;
  onChange: (d: SendingDomain) => void;
}) {
  return (
    <>
      <Flex gap={12} align="flex-start" style={{ width: '100%' }}>
        <span role="img" aria-label={LEVEL_LABEL[item.level]}>
          <LevelIcon level={item.level} />
        </span>
        <Flex vertical gap={6} style={{ minWidth: 0, flex: 1 }}>
          <Typography.Text strong>{item.title}</Typography.Text>
          <Typography.Text style={{ wordBreak: 'break-word' }}>{item.detail}</Typography.Text>
          {item.record && (
            <Descriptions
              size="small"
              bordered
              column={1}
              style={{ maxWidth: 720 }}
              items={[
                { key: 'type', label: 'Type', children: item.record.type },
                {
                  key: 'host',
                  label: 'Host',
                  children: (
                    <Typography.Text
                      code
                      copyable={{
                        text: shortHost(item.record.host, domain.name),
                        tooltips: ['Copy host', 'Copied'],
                      }}
                    >
                      {shortHost(item.record.host, domain.name)}
                    </Typography.Text>
                  ),
                },
                {
                  key: 'value',
                  label: 'Value',
                  children: (
                    <Typography.Text
                      code
                      copyable={{ text: item.record.value, tooltips: ['Copy value', 'Copied'] }}
                      style={{ wordBreak: 'break-all' }}
                    >
                      {item.record.value}
                    </Typography.Text>
                  ),
                },
              ]}
            />
          )}
          {item.steps && (
            <Typography.Paragraph type="secondary" style={{ margin: 0 }}>
              <strong>How:</strong> {item.steps}
            </Typography.Paragraph>
          )}
          {item.key === 'DKIM' && canEdit && (item.level !== 'OK' || domain.dkimSelector) && (
            <SelectorForm domain={domain} onChange={onChange} />
          )}
        </Flex>
      </Flex>
    </>
  );
}

/**
 * Will this domain's emails reach the inbox through the provider used now, and what to change. Gmail
 * and Outlook check SPF, DKIM and DMARC on every email; DMARC passes when SPF or DKIM passes for it.
 */
export function InboxReadinessCard({
  domain,
  canEdit,
  onChange,
}: {
  domain: SendingDomain;
  canEdit: boolean;
  onChange: (d: SendingDomain) => void;
}) {
  const h = domain.health;
  return (
    <Card title="What to fix">
      <Alert
        type={ALERT_TYPE[h.verdict]}
        showIcon
        title={h.summary}
        description={
          h.verdict === 'NO_PROVIDER' ? (
            <>
              Add one under <Link to="/deliverability/accounts">Sending accounts</Link>.
            </>
          ) : (
            <>
              Your emails are sent through <strong>{h.providerName}</strong>
              {h.providerHost ? ` (${h.providerHost})` : ''}. Gmail and Outlook check SPF, DKIM and
              DMARC on every email from {domain.name}.
            </>
          )
        }
        style={{ marginBottom: h.items.length ? 8 : 0 }}
      />
      {h.items.length > 0 && (
        <SimpleList
          items={h.items}
          rowKey={(item) => item.key}
          renderItem={(item) => (
            <Item item={item} domain={domain} canEdit={canEdit} onChange={onChange} />
          )}
        />
      )}
      {h.verdict !== 'NOT_CHECKED' && h.verdict !== 'NO_PROVIDER' && (
        <Typography.Paragraph type="secondary" style={{ margin: '8px 0 0' }}>
          After changing DNS, press Check now (records can take up to an hour to show). To see what
          an inbox decided, send yourself a test, open it in Gmail and choose ⋮, Show original: SPF,
          DKIM and DMARC should all say PASS. Once the MailPilot DKIM record below is found,
          MailPilot signs every email from this domain itself, whichever provider sends it.
        </Typography.Paragraph>
      )}
    </Card>
  );
}
