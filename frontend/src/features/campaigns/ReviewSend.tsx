/**
 * The last look before a campaign goes out: who receives it (counted again now, and who is left out),
 * from whom, the subject, when, the email itself and any warnings. Sending needs a tick that it was checked.
 */
import { SendOutlined, WarningOutlined } from '@ant-design/icons';
import { Alert, Checkbox, Col, Descriptions, Flex, Modal, Row, Typography, theme } from 'antd';
import { useState } from 'react';
import { RecipientTally } from '@/features/audience/RecipientSummary';
import { hasChoice } from '@/features/audience/recipientApi';
import { useRecipientCount } from '@/features/audience/useRecipientCount';
import { selectionOf, type Campaign } from './campaignApi';

export function ReviewSend({
  c,
  html,
  when,
  warnings,
  onSend,
  onClose,
}: {
  c: Campaign;
  /** The email as the sender would get it, for the small picture. */
  html: string | null;
  /** For a scheduled send: when, in words. */
  when: string | null;
  /** Things under Before you send worth a look. */
  warnings: number;
  onSend: () => Promise<void>;
  onClose: () => void;
}) {
  const { token } = theme.useToken();
  const selection = selectionOf(c);
  const count = useRecipientCount(selection);
  const [checked, setChecked] = useState(false);
  const [busy, setBusy] = useState(false);
  const send = async () => {
    setBusy(true);
    try {
      await onSend();
      onClose();
    } catch {
      // onSend has said what went wrong; the review stays open
    } finally {
      setBusy(false);
    }
  };
  return (
    <Modal
      open
      width={880}
      title={when ? `Review and schedule ${c.name}` : `Review and send ${c.name}`}
      okText={when ? 'Schedule' : 'Send now'}
      okButtonProps={{ icon: <SendOutlined />, disabled: !checked }}
      confirmLoading={busy}
      onOk={() => void send()}
      onCancel={onClose}
    >
      <Row gutter={[16, 16]}>
        <Col xs={24} md={14}>
          <Descriptions
            size="small"
            column={1}
            bordered
            items={[
              { key: 'to', label: 'To', children: c.recipientsSummary ?? 'Nobody chosen' },
              {
                key: 'from',
                label: 'From',
                children: `${c.fromName ?? ''} <${c.fromEmail ?? ''}>`,
              },
              ...(c.replyTo
                ? [{ key: 'replyTo', label: 'Replies go to', children: c.replyTo }]
                : []),
              { key: 'subject', label: 'Subject', children: c.subject },
              ...(c.previewText
                ? [{ key: 'preview', label: 'Preview text', children: c.previewText }]
                : []),
              {
                key: 'when',
                label: 'When',
                children: when ? <Typography.Text strong>{when}</Typography.Text> : 'Now',
              },
            ]}
          />
          {warnings > 0 && (
            <Alert
              type="warning"
              showIcon
              icon={<WarningOutlined />}
              style={{ marginTop: 12 }}
              title={
                warnings === 1
                  ? 'One thing under Before you send is worth a look.'
                  : `${warnings} things under Before you send are worth a look.`
              }
            />
          )}
          <Typography.Paragraph type="secondary" style={{ margin: '12px 0 0', fontSize: 13 }}>
            {when
              ? 'It goes out by itself then. Until then you can reschedule it, or unschedule it to change it. Who receives it is worked out when it goes.'
              : 'Sending cannot be undone. Who receives it is worked out again now: contacts who unsubscribed or are suppressed are left out.'}
          </Typography.Paragraph>
        </Col>
        <Col xs={24} md={10}>
          <RecipientTally count={hasChoice(selection) ? count : null} />
          {html && (
            <div
              aria-label="The email"
              style={{
                marginTop: 12,
                height: 220,
                overflow: 'hidden',
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: token.borderRadius,
                background: '#fff',
              }}
            >
              <iframe
                title={`Email of ${c.name}, small`}
                sandbox=""
                srcDoc={html}
                tabIndex={-1}
                style={{
                  width: '200%',
                  height: 440,
                  border: 0,
                  transform: 'scale(0.5)',
                  transformOrigin: '0 0',
                  pointerEvents: 'none',
                }}
              />
            </div>
          )}
        </Col>
      </Row>
      <Flex style={{ marginTop: 16 }}>
        <Checkbox checked={checked} onChange={(e) => setChecked(e.target.checked)}>
          I checked who receives it and the email
        </Checkbox>
      </Flex>
    </Modal>
  );
}
