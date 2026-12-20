import {
  CheckCircleOutlined,
  CloudServerOutlined,
  InboxOutlined,
  MailOutlined,
  RollbackOutlined,
} from '@ant-design/icons';
import { Col, Flex, Row, Tabs, theme } from 'antd';
import { useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { StatCard } from '@/shared/ui/StatCard';
import { AddAccountButton } from './AddAccountButton';
import { bounceApi } from './bounceApi';
import { BouncesTab } from './BouncesTab';
import { PROVIDER_PERMS, providersApi } from './providerApi';
import { ProvidersTab } from './ProvidersTab';
import { SENDER_PERMS, DOMAIN_PERMS, sendersApi } from './domainApi';
import { SendersTab } from './SendersTab';

export type AccountsTab = 'accounts' | 'senders' | 'bounces';

/** A tab label: icon, name and, once known, a count in a small pill. */
function TabLabel({ icon, label, count }: { icon: ReactNode; label: string; count?: number }) {
  const { token } = theme.useToken();
  return (
    <Flex align="center" gap={8}>
      <span aria-hidden>{icon}</span>
      {label}
      {count !== undefined && (
        <span
          className="tabular"
          aria-hidden
          style={{
            minWidth: 22,
            padding: '0 7px',
            borderRadius: 999,
            fontSize: 12,
            lineHeight: '20px',
            textAlign: 'center',
            background: token.colorPrimaryBg,
            color: token.colorPrimaryText,
          }}
        >
          {count}
        </span>
      )}
    </Flex>
  );
}

/**
 * Sending accounts: everything about the addresses emails go out from, on one page. Add sending account sets
 * one up end to end (provider, sender, inbox for replies and bounces); the tabs keep each part: Accounts (the
 * providers), Senders (From addresses, also extra ones on an account) and Bounces and complaints (the inboxes
 * read, rates and the latest reports). The tab is in the address (?tab=), so the old pages' links still land.
 * The figures on top are read-only counts of the same lists.
 */
export function SendingAccountsPage() {
  const { hasPermission } = useAuth();
  const [params, setParams] = useSearchParams();
  const [added, setAdded] = useState(0);
  const seesProviders = hasPermission(PROVIDER_PERMS.view);
  const seesSenders = hasPermission(SENDER_PERMS.view);
  const providers = useApiQuery(seesProviders ? `accounts:providers:${added}` : null, (s) =>
    providersApi.list(s),
  );
  const senders = useApiQuery(seesSenders ? `accounts:senders:${added}` : null, (s) =>
    sendersApi.list(s),
  );
  const mailboxes = useApiQuery(seesProviders ? `accounts:mailboxes:${added}` : null, (s) =>
    bounceApi.mailboxes(s),
  );
  const changed = () => setAdded((n) => n + 1);

  const tabs = [
    seesProviders && {
      key: 'accounts',
      label: (
        <TabLabel icon={<CloudServerOutlined />} label="Accounts" count={providers.data?.length} />
      ),
      children: <ProvidersTab key={added} onAdded={changed} />,
    },
    seesSenders && {
      key: 'senders',
      label: <TabLabel icon={<MailOutlined />} label="Senders" count={senders.data?.length} />,
      children: <SendersTab key={added} />,
    },
    hasPermission(DOMAIN_PERMS.view) && {
      key: 'bounces',
      label: <TabLabel icon={<RollbackOutlined />} label="Bounces and complaints" />,
      children: <BouncesTab key={added} />,
    },
  ].filter(
    (t): t is { key: AccountsTab; label: React.JSX.Element; children: React.JSX.Element } => !!t,
  );
  const asked = params.get('tab');
  const active = tabs.find((t) => t.key === asked)?.key ?? tabs[0]?.key;

  const defaultProvider = providers.data?.find((p) => p.isDefault);
  const ready = senders.data?.filter((s) => s.canSend).length;
  const reading = mailboxes.data?.filter((m) => m.enabled).length;
  const mailboxProblems = mailboxes.data?.filter((m) => m.checkOk === false).length ?? 0;

  return (
    <>
      <PageHeader
        title="Sending accounts"
        subtitle="The addresses your emails come from: how each one sends, its senders, and the inbox where replies and bounces arrive."
        extra={<AddAccountButton primary onSaved={changed} />}
      />
      <Row gutter={[16, 16]} style={{ marginBottom: 20 }}>
        {seesProviders && (
          <Col xs={12} xl={6}>
            <StatCard
              label="Accounts"
              value={providers.data?.length ?? '–'}
              hint={defaultProvider ? `Default: ${defaultProvider.name}` : 'No default yet'}
              icon={<CloudServerOutlined />}
              tone="blue"
            />
          </Col>
        )}
        {seesSenders && (
          <Col xs={12} xl={6}>
            <StatCard
              label="Senders"
              value={senders.data?.length ?? '–'}
              hint="From addresses"
              icon={<MailOutlined />}
              tone="purple"
            />
          </Col>
        )}
        {seesSenders && (
          <Col xs={12} xl={6}>
            <StatCard
              label="Ready to send"
              value={ready ?? '–'}
              hint={
                senders.data && ready !== undefined && ready < senders.data.length
                  ? `${senders.data.length - ready} need their domain verified`
                  : 'Every sender can send'
              }
              icon={<CheckCircleOutlined />}
              tone="green"
            />
          </Col>
        )}
        {seesProviders && (
          <Col xs={12} xl={6}>
            <StatCard
              label="Inboxes read"
              value={reading ?? '–'}
              hint={
                mailboxProblems > 0
                  ? `${mailboxProblems} could not be read last time`
                  : 'For replies and bounces, every 5 minutes'
              }
              icon={<InboxOutlined />}
              tone={mailboxProblems > 0 ? 'orange' : 'cyan'}
            />
          </Col>
        )}
      </Row>
      <Tabs
        activeKey={active}
        onChange={(key) => setParams({ tab: key }, { replace: true })}
        items={tabs}
        destroyOnHidden
        size="large"
      />
    </>
  );
}
