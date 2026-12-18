/** A domain's own tracking host for open and click links (T-02). */
import { CheckCircleFilled, ClockCircleOutlined, CloseCircleFilled } from '@ant-design/icons';
import { Button, Card, Flex, Input, Space, Typography, theme } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { domainsApi, type SendingDomain } from './domainApi';

export function TrackingHostCard({
  domain,
  canEdit,
  onChange,
}: {
  domain: SendingDomain;
  canEdit: boolean;
  onChange: () => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const t = domain.tracking;
  const [value, setValue] = useState(t.host ?? `track.${domain.name}`);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const save = async (host: string) => {
    setBusy(true);
    setError(null);
    try {
      const r = await domainsApi.setTrackingHost(domain.id, host);
      const next = r.data.tracking;
      if (!next.host) toast.success('Tracking links use MailPilot’s own address again.');
      else if (next.ok) toast.success(`Tracking links of ${domain.name} now use ${next.host}.`);
      else toast.success('Saved. Add the CNAME record below; it is used once it is found.');
      onChange();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The tracking host could not be saved.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card title="Tracking links">
      <Flex vertical gap={12}>
        <Typography.Text type="secondary">
          Open and click links normally use MailPilot’s own address. Using a subdomain of{' '}
          {domain.name} instead makes the links match the From address, which spam filters like.
        </Typography.Text>
        {t.host && (
          <Flex gap={8} align="center" wrap>
            {t.ok === true ? (
              <CheckCircleFilled style={{ color: token.colorSuccess }} />
            ) : t.ok === false ? (
              <CloseCircleFilled style={{ color: token.colorError }} />
            ) : (
              <ClockCircleOutlined style={{ color: token.colorTextTertiary }} />
            )}
            <Typography.Text strong>
              {t.ok === true
                ? `In use: ${t.host}`
                : t.ok === false
                  ? `${t.host}: CNAME not found yet`
                  : `${t.host}: not checked yet`}
            </Typography.Text>
          </Flex>
        )}
        {t.host && t.ok !== true && t.target && (
          <Typography.Text>
            At your DNS host, add a <strong>CNAME</strong> record: name{' '}
            <Typography.Text code copyable>
              {t.host}
            </Typography.Text>{' '}
            pointing to{' '}
            <Typography.Text code copyable>
              {t.target}
            </Typography.Text>
            . Until it is found, links keep using MailPilot’s own address. The tracking address must
            also serve this host over HTTPS.
          </Typography.Text>
        )}
        {canEdit && (
          <Flex vertical gap={4}>
            <Space.Compact style={{ maxWidth: 460 }}>
              <Input
                aria-label="Tracking host"
                value={value}
                status={error ? 'error' : undefined}
                onChange={(e) => setValue(e.target.value)}
                onPressEnter={() => void save(value)}
              />
              <Button type="primary" loading={busy} onClick={() => void save(value)}>
                {t.host ? 'Save' : 'Use this host'}
              </Button>
            </Space.Compact>
            {error && (
              <Typography.Text type="danger" role="alert">
                {error}
              </Typography.Text>
            )}
            {t.host && (
              <Button
                type="link"
                style={{ padding: 0, alignSelf: 'flex-start' }}
                onClick={() => void save('')}
              >
                Stop using it
              </Button>
            )}
          </Flex>
        )}
      </Flex>
    </Card>
  );
}
