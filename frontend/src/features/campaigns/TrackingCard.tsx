/** Open and click tracking of one campaign (T-02); the company-wide switches are in the sending rules. */
import { Card, Flex, Switch, Typography } from 'antd';
import { useState } from 'react';
import type { Campaign, Changes } from './campaignApi';

export function TrackingCard({
  c,
  editable,
  save,
}: {
  c: Campaign;
  editable: boolean;
  save: (changes: Changes) => Promise<void>;
}) {
  const [busy, setBusy] = useState<'opens' | 'clicks' | null>(null);
  const change = async (part: 'opens' | 'clicks', on: boolean) => {
    setBusy(part);
    try {
      await save({ tracking: { [part]: on } });
    } catch {
      // the editor shows conflicts; the switch shows the saved value
    } finally {
      setBusy(null);
    }
  };
  return (
    <Card title="Tracking" size="small" style={{ marginTop: 16 }}>
      <Flex vertical gap={12}>
        <Flex gap={12} align="start">
          <Switch
            checked={c.tracking.opens}
            disabled={!editable}
            loading={busy === 'opens'}
            onChange={(on) => void change('opens', on)}
            aria-label="Track opens"
          />
          <Flex vertical>
            <Typography.Text strong>Track opens</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              A tiny invisible image shows who opened the email. Apple Mail loads images on its own,
              so those opens are counted apart.
            </Typography.Text>
          </Flex>
        </Flex>
        <Flex gap={12} align="start">
          <Switch
            checked={c.tracking.clicks}
            disabled={!editable}
            loading={busy === 'clicks'}
            onChange={(on) => void change('clicks', on)}
            aria-label="Track clicks"
          />
          <Flex vertical>
            <Typography.Text strong>Track clicks</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              Links go through MailPilot first, then straight on to their page. The unsubscribe link
              is never changed.
            </Typography.Text>
          </Flex>
        </Flex>
      </Flex>
    </Card>
  );
}
