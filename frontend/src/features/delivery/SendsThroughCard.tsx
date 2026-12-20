import { Card, Flex, Select, Typography } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useToast } from '@/shared/ui/toast';
import { domainsApi, type SendingDomain } from './domainApi';
import { providersApi } from './providerApi';

const DEFAULT = '__default__';

/**
 * Which email provider the domain's emails go through: its own, or the default. With 10+ domains each
 * can use the mail server it belongs to (Hostinger for one, Microsoft 365 for another).
 */
export function SendsThroughCard({
  domain,
  canEdit,
  canSeeProviders,
  onChange,
}: {
  domain: SendingDomain;
  canEdit: boolean;
  canSeeProviders: boolean;
  onChange: () => void;
}) {
  const toast = useToast();
  const providers = useApiQuery(canSeeProviders ? 'delivery:providers' : null, (signal) =>
    providersApi.list(signal),
  );
  const [busy, setBusy] = useState(false);
  const list = providers.data ?? [];
  const fallback = list.find((p) => p.isDefault);
  const h = domain.health;

  const choose = async (value: string) => {
    setBusy(true);
    try {
      await domainsApi.sendThrough(domain.id, value === DEFAULT ? null : value);
      toast.success('Saved. New emails from this domain go through it.');
      onChange();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'Could not change the provider.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card title="Sends through">
      <Flex vertical gap={8}>
        {canEdit && canSeeProviders ? (
          <Select
            aria-label="Email provider for this domain"
            style={{ maxWidth: 420 }}
            loading={busy || providers.isLoading}
            disabled={busy}
            value={domain.providerId ?? DEFAULT}
            onChange={(v: string) => void choose(v)}
            options={[
              {
                value: DEFAULT,
                label: `Default provider${fallback ? ` (${fallback.name})` : ''}`,
              },
              ...list.map((p) => ({
                value: p.id,
                label: `${p.name} (${p.host})${p.enabled ? '' : ' · turned off'}`,
              })),
            ]}
          />
        ) : (
          <Typography.Text strong>
            {h.providerName ?? 'No email provider'}
            {h.providerName && !h.providerChosen ? ' (the default provider)' : ''}
          </Typography.Text>
        )}
        <Typography.Text type="secondary">
          Campaigns and test emails from {domain.name} go through this provider. Use the mail server
          the domain&apos;s mailboxes are on, so SPF matches. MailPilot also signs every email with
          the domain&apos;s own DKIM key once its DKIM record is in DNS.{' '}
          {canSeeProviders && <Link to="/deliverability/accounts">Manage sending accounts</Link>}
        </Typography.Text>
      </Flex>
    </Card>
  );
}
