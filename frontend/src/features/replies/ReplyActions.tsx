/**
 * What can be done with a reply besides reading and answering it (see ReplyComposer): see the answers sent,
 * and choose the campaign email it answers.
 */
import { CheckCircleOutlined, CloseCircleOutlined } from '@ant-design/icons';
import { Button, Card, Flex, Modal, Radio, Skeleton, Space, Typography } from 'antd';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import { framedHtml, replyApi, type Answer, type ReplyDetail } from './replyApi';

/** The answer as it was sent, with its formatting and template, in a sandboxed frame. */
function SentAnswer({ answer }: { answer: Answer }) {
  const [open, setOpen] = useState(false);
  if (!answer.html) return null;
  return (
    <>
      <Button
        type="link"
        size="small"
        style={{ paddingInline: 0 }}
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
      >
        {open ? 'Hide formatted answer' : 'Show formatted answer'}
      </Button>
      {open && (
        <iframe
          title={`Answer sent ${formatDateTime(answer.sentAt)}`}
          sandbox="allow-popups allow-popups-to-escape-sandbox"
          referrerPolicy="no-referrer"
          srcDoc={framedHtml(answer.html, true)}
          style={{ display: 'block', width: '100%', height: 360, border: 0, background: '#fff' }}
        />
      )}
    </>
  );
}

/** Answers sent from MailPilot, oldest first. */
export function AnswerList({ answers }: { answers: Answer[] }) {
  if (answers.length === 0) return null;
  return (
    <Flex vertical gap={8}>
      <Typography.Text strong>
        {answers.length === 1 ? 'Your answer' : `Answers (${answers.length})`}
      </Typography.Text>
      {answers.map((a) => (
        <Card
          key={a.id}
          size="small"
          style={{ borderStyle: a.status === 'FAILED' ? 'dashed' : undefined }}
        >
          <Flex justify="space-between" gap={8} wrap>
            <Typography.Text strong>{a.subject}</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {a.status === 'SENT' ? (
                <CheckCircleOutlined style={{ color: 'var(--ant-color-success)' }} />
              ) : (
                <CloseCircleOutlined style={{ color: 'var(--ant-color-error)' }} />
              )}{' '}
              {a.status === 'SENT' ? 'Sent' : 'Not sent'} {formatDateTime(a.sentAt)}
              {a.sentByName ? ` by ${a.sentByName}` : ''}
            </Typography.Text>
          </Flex>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            To: {a.toEmail}
            {a.cc ? ` · Cc: ${a.cc}` : ''}
            {a.bcc ? ` · Bcc: ${a.bcc}` : ''}
          </Typography.Text>
          {a.error && (
            <Typography.Text type="danger" style={{ display: 'block', fontSize: 12 }}>
              {a.error}
            </Typography.Text>
          )}
          <Typography.Paragraph
            style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', margin: '6px 0 0' }}
            ellipsis={{ rows: 6, expandable: true, symbol: 'more' }}
          >
            {a.text}
          </Typography.Paragraph>
          <SentAnswer answer={a} />
        </Card>
      ))}
    </Flex>
  );
}

/** Choose the campaign email the reply answers, among those sent to the person who replied. */
export function MoveReplyDialog({
  detail,
  open,
  onClose,
  onMoved,
}: {
  detail: ReplyDetail;
  open: boolean;
  onClose: () => void;
  onMoved: (d: ReplyDetail) => void;
}) {
  const toast = useToast();
  const id = detail.reply.id;
  const candidates = useApiQuery(open ? `reply-candidates:${id}` : null, (s) =>
    replyApi.candidates(id, s),
  );
  const [chosen, setChosen] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const current = candidates.data?.find((c) => c.current)?.messageId ?? null;
  const value = chosen ?? current;

  const save = async () => {
    if (!value || value === current) {
      onClose();
      return;
    }
    setSaving(true);
    try {
      const res = await replyApi.reassign(id, value);
      toast.success(`Moved to ${res.data.reply.campaignName}.`);
      onMoved(res.data);
      onClose();
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The reply could not be moved.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title="Which campaign does it answer?"
      open={open}
      onCancel={onClose}
      onOk={() => void save()}
      okText="Save"
      confirmLoading={saving}
      okButtonProps={{ disabled: !value || value === current }}
      destroyOnHidden
    >
      <Typography.Paragraph type="secondary">
        Campaign emails sent to {detail.reply.fromEmail}, latest first. The reply, its contact and
        its owner follow the campaign you choose.
      </Typography.Paragraph>
      {candidates.error && !candidates.data ? (
        <ErrorState error={candidates.error} onRetry={candidates.reload} compact />
      ) : !candidates.data ? (
        <Skeleton active paragraph={{ rows: 3 }} />
      ) : (
        <Radio.Group
          value={value}
          onChange={(e) => setChosen(e.target.value as string)}
          style={{ width: '100%' }}
        >
          <Space orientation="vertical" style={{ width: '100%' }}>
            {candidates.data.map((c) => (
              <Radio key={c.messageId} value={c.messageId}>
                <Typography.Text strong>{c.campaignName}</Typography.Text>
                {c.current && <Typography.Text type="secondary"> (now)</Typography.Text>}
                <br />
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  “{c.subject}”, sent {formatDateTime(c.sentAt)}
                </Typography.Text>
              </Radio>
            ))}
          </Space>
        </Radio.Group>
      )}
    </Modal>
  );
}
