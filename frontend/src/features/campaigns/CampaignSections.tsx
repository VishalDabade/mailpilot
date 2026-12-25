/** The five sections of a campaign draft: To, From, Subject, Send time and Content (D-03). */
import {
  BulbOutlined,
  CheckCircleFilled,
  CloseCircleOutlined,
  DownOutlined,
  ExclamationCircleOutlined,
  MinusCircleOutlined,
  UpOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  DatePicker,
  Dropdown,
  Flex,
  Input,
  Radio,
  Select,
  Space,
  TimePicker,
  Typography,
  theme,
} from 'antd';
import dayjs from 'dayjs';
import { useEffect, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAiAssistant } from '@/features/ai/useAiAssistant';
import { RecipientPicker } from '@/features/audience/RecipientPicker';
import { RecipientSummary, RecipientTally } from '@/features/audience/RecipientSummary';
import { useRecipientCount } from '@/features/audience/useRecipientCount';
import {
  hasChoice,
  recipientsApi,
  type RecipientSelection,
} from '@/features/audience/recipientApi';
import { STANDARD_VARIABLES, variableToken } from '@/features/content/personalize';
import { sendersApi } from '@/features/delivery/domainApi';
import {
  describeSelection,
  selectionOf,
  timeZones,
  type Campaign,
  type Changes,
} from './campaignApi';
import { describeInZone, instantToZoned, zonedToInstant } from './sendTime';

export type SectionKey = 'to' | 'from' | 'subject' | 'sendTime' | 'content';

/** Saves some sections; throws to keep the section open with the error. */
export type Save = (changes: Changes) => Promise<void>;

/** One section: done mark, title, what it asks or what it holds, and its form when open. */
export function Section({
  title,
  question,
  summary,
  done,
  problem,
  open,
  editable,
  onToggle,
  action,
  children,
}: {
  title: string;
  question: string;
  summary: ReactNode;
  done: boolean;
  problem?: boolean;
  open: boolean;
  editable: boolean;
  onToggle: () => void;
  action?: ReactNode;
  children: ReactNode;
}) {
  const { token } = theme.useToken();
  const mark = problem ? (
    <CloseCircleOutlined
      style={{ color: token.colorError, fontSize: 18 }}
      aria-label="Needs a fix"
    />
  ) : done ? (
    <CheckCircleFilled style={{ color: token.colorSuccess, fontSize: 18 }} aria-label="Done" />
  ) : (
    <MinusCircleOutlined
      style={{ color: token.colorTextQuaternary, fontSize: 18 }}
      aria-label="To do"
    />
  );
  return (
    <section
      aria-label={title}
      style={{ borderTop: `1px solid ${token.colorBorderSecondary}`, padding: '16px 20px' }}
    >
      <Flex gap={12} align="flex-start">
        <span style={{ paddingTop: 3 }}>{mark}</span>
        <Flex vertical style={{ flex: 1, minWidth: 0 }}>
          <Flex justify="space-between" align="center" gap={8}>
            <Typography.Title level={5} style={{ margin: 0 }}>
              {title}
            </Typography.Title>
            <Flex gap={8} align="center">
              {!open && action}
              {editable && (
                <Button
                  type="text"
                  size="small"
                  aria-expanded={open}
                  aria-label={open ? `Close ${title}` : `Edit ${title}`}
                  icon={open ? <UpOutlined /> : <DownOutlined />}
                  onClick={onToggle}
                />
              )}
            </Flex>
          </Flex>
          {open ? (
            <div style={{ marginTop: 12 }}>{children}</div>
          ) : (
            <div style={{ marginTop: 4 }}>
              {done || problem ? (
                summary
              ) : (
                <Typography.Text type="secondary">{question}</Typography.Text>
              )}
            </div>
          )}
        </Flex>
      </Flex>
    </section>
  );
}

/** Save and Cancel under a section's form. */
function Buttons({
  busy,
  onSave,
  onCancel,
  disabled,
}: {
  busy: boolean;
  onSave: () => void;
  onCancel: () => void;
  disabled?: boolean;
}) {
  return (
    <Space style={{ marginTop: 16 }}>
      <Button type="primary" loading={busy} disabled={disabled} onClick={onSave}>
        Save
      </Button>
      <Button onClick={onCancel}>Cancel</Button>
    </Space>
  );
}

/** Runs a save and shows its error under the form. */
function useSaving(save: Save, close: () => void) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const run = async (changes: Changes) => {
    setBusy(true);
    setError(null);
    try {
      await save(changes);
      close();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'That could not be saved. Try again.');
    } finally {
      setBusy(false);
    }
  };
  const alert = error && (
    <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
  );
  return { busy, run, alert };
}

// ---- To

export function ToForm({ c, save, close }: { c: Campaign; save: Save; close: () => void }) {
  const [selection, setSelection] = useState<RecipientSelection>(selectionOf(c));
  const { busy, run, alert } = useSaving(save, close);
  const count = useRecipientCount(selection);
  const submit = async () => {
    let estimate: number | null = null;
    try {
      estimate = hasChoice(selection) ? (await recipientsApi.count(selection)).data.eligible : 0;
    } catch {
      estimate = null;
    }
    await run({
      recipients: {
        audience: selection,
        estimate,
        summary: hasChoice(selection) ? describeSelection(selection) : null,
      },
    });
  };
  return (
    <>
      {alert}
      {/* the count beside the choice, in view while choosing; who they are below */}
      <Flex gap={16} wrap align="flex-start">
        <div style={{ flex: '1 1 360px', minWidth: 0 }}>
          <RecipientPicker value={selection} onChange={setSelection} />
        </div>
        <div style={{ flex: '1 1 240px', position: 'sticky', top: 12 }}>
          <RecipientTally count={hasChoice(selection) ? count : null} />
        </div>
      </Flex>
      <div style={{ marginTop: 12 }}>
        <RecipientSummary selection={selection} count={count} totals={false} />
      </div>
      <Buttons busy={busy} onSave={() => void submit()} onCancel={close} />
    </>
  );
}

export function ToSummary({ c }: { c: Campaign }) {
  return (
    <Typography.Text>
      {c.recipientsSummary ?? 'Nobody yet'}
      {c.recipientsEstimate !== null && (
        <Typography.Text type="secondary" className="tabular">
          {' '}
          · {c.recipientsEstimate.toLocaleString()}{' '}
          {c.recipientsEstimate === 1 ? 'recipient' : 'recipients'} now
        </Typography.Text>
      )}
    </Typography.Text>
  );
}

// ---- From

export function FromForm({ c, save, close }: { c: Campaign; save: Save; close: () => void }) {
  const senders = useApiQuery('campaign:senders', (s) => sendersApi.list(s));
  const [senderId, setSenderId] = useState<string | null>(c.senderId);
  const [replyTo, setReplyTo] = useState(c.replyTo ?? '');
  const { busy, run, alert } = useSaving(save, close);
  const usable = (senders.data ?? []).filter((s) => s.canSend);

  useEffect(() => {
    // start from the default sender
    if (!senderId && senders.data) {
      const d = senders.data.find((s) => s.isDefault && s.canSend) ?? usable[0];
      if (d) setSenderId(d.id);
    }
    // pick the default sender once, when the senders load; a later choice by the user wins
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [senders.data]);

  const chosen = (senders.data ?? []).find((s) => s.id === senderId);
  const submit = () =>
    run({
      from: {
        senderId: chosen?.id ?? null,
        name: chosen?.name ?? null,
        email: chosen?.email ?? null,
        replyTo: replyTo.trim() || chosen?.replyTo || null,
      },
    });

  return (
    <>
      {alert}
      {senders.data && usable.length === 0 && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 12 }}
          title="No sender can send yet."
          description={
            <>
              Add a sender on a verified domain under{' '}
              <Link to="/deliverability/accounts?tab=senders">Sending accounts, Senders</Link>.
            </>
          }
        />
      )}
      <Flex vertical gap={12}>
        <div>
          <label
            htmlFor="campaign-sender"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Sender
          </label>
          <Select<string>
            id="campaign-sender"
            style={{ width: '100%' }}
            loading={senders.isLoading}
            value={senderId ?? undefined}
            placeholder="Choose who the email comes from"
            onChange={(v) => setSenderId(v)}
            options={(senders.data ?? []).map((s) => ({
              value: s.id,
              disabled: !s.canSend,
              label: `${s.name} <${s.email}>${s.isDefault ? ' · default' : ''}${s.canSend ? '' : " · can't send"}`,
            }))}
          />
        </div>
        <div>
          <label
            htmlFor="campaign-reply-to"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Reply-to address
          </label>
          <Input
            id="campaign-reply-to"
            maxLength={320}
            value={replyTo}
            placeholder={chosen?.replyTo ?? chosen?.email ?? 'Replies go to the From address'}
            onChange={(e) => setReplyTo(e.target.value)}
          />
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            Optional: leave empty to use the sender&apos;s.
          </Typography.Text>
        </div>
      </Flex>
      <Buttons busy={busy} disabled={!chosen} onSave={() => void submit()} onCancel={close} />
    </>
  );
}

export function FromSummary({ c }: { c: Campaign }) {
  return (
    <Flex vertical>
      <Typography.Text>
        {c.fromName} • {c.fromEmail}
      </Typography.Text>
      {c.replyTo && (
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          Replies go to {c.replyTo}
        </Typography.Text>
      )}
    </Flex>
  );
}

// ---- Subject

const SUBJECT_MAX = 150;
const PREVIEW_MAX = 200;

/** Adds a personalization variable at the end of a text. */
function VariableMenu({ onPick, label }: { onPick: (token: string) => void; label: string }) {
  return (
    <Dropdown
      trigger={['click']}
      menu={{
        items: STANDARD_VARIABLES.filter((v) => v.key !== 'unsubscribe_url').map((v) => ({
          key: v.key,
          label: v.label,
          onClick: () => onPick(variableToken(v.key, v.key === 'first_name' ? 'there' : undefined)),
        })),
      }}
    >
      <Button size="small" type="link" aria-label={label}>
        Personalize
      </Button>
    </Dropdown>
  );
}

export function SubjectForm({ c, save, close }: { c: Campaign; save: Save; close: () => void }) {
  const [subject, setSubject] = useState(c.subject ?? '');
  const [preview, setPreview] = useState(c.previewText ?? '');
  const { busy, run, alert } = useSaving(save, close);
  const ai = useAiAssistant();
  const add = (text: string, token: string) => `${text.trimEnd()}${text.trim() ? ' ' : ''}${token}`;
  return (
    <>
      {alert}
      <Flex vertical gap={12}>
        <div>
          <Flex justify="space-between" align="center">
            <label htmlFor="campaign-subject" style={{ fontWeight: 500 }}>
              Subject line
            </label>
            <Space size={4}>
              {ai && (
                <Button
                  size="small"
                  type="link"
                  icon={<BulbOutlined />}
                  onClick={() =>
                    ai.open({
                      mode: 'subject',
                      prompt: subject || c.name,
                      useLabel: 'Use as subject',
                      onUse: (text) => setSubject(text.slice(0, SUBJECT_MAX)),
                    })
                  }
                >
                  Suggest with AI
                </Button>
              )}
              <VariableMenu
                label="Personalize the subject"
                onPick={(t) => setSubject((s) => add(s, t))}
              />
            </Space>
          </Flex>
          <Input
            id="campaign-subject"
            showCount
            maxLength={SUBJECT_MAX}
            value={subject}
            onChange={(e) => setSubject(e.target.value)}
          />
          {subject.length > 60 && (
            <Typography.Text type="warning" style={{ fontSize: 13 }}>
              <ExclamationCircleOutlined /> Phones show about 40–60 characters; put the important
              words first.
            </Typography.Text>
          )}
        </div>
        <div>
          <Flex justify="space-between" align="center">
            <label htmlFor="campaign-preview" style={{ fontWeight: 500 }}>
              Preview text
            </label>
            <VariableMenu
              label="Personalize the preview text"
              onPick={(t) => setPreview((s) => add(s, t))}
            />
          </Flex>
          <Input
            id="campaign-preview"
            showCount
            maxLength={PREVIEW_MAX}
            value={preview}
            onChange={(e) => setPreview(e.target.value)}
          />
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            Shown in the inbox after the subject line.
          </Typography.Text>
        </div>
      </Flex>
      <Buttons
        busy={busy}
        disabled={!subject.trim()}
        onSave={() => void run({ subject: { subject, previewText: preview } })}
        onCancel={close}
      />
    </>
  );
}

export function SubjectSummary({ c }: { c: Campaign }) {
  return (
    <Flex vertical>
      <Typography.Text>{c.subject}</Typography.Text>
      {c.previewText && (
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {c.previewText}
        </Typography.Text>
      )}
    </Flex>
  );
}

// ---- Send time

export function SendTimeForm({ c, save, close }: { c: Campaign; save: Save; close: () => void }) {
  const { token } = theme.useToken();
  const zones = timeZones();
  const [mode, setMode] = useState(c.sendMode);
  const [zone, setZone] = useState(c.timeZone ?? zones[0]!);
  const start =
    c.scheduledAt && c.timeZone
      ? instantToZoned(c.scheduledAt, c.timeZone)
      : { date: dayjs().add(1, 'day').format('YYYY-MM-DD'), time: '09:00' };
  const [date, setDate] = useState(start.date);
  const [time, setTime] = useState(start.time);
  const { busy, run, alert } = useSaving(save, close);

  const card = (value: 'NOW' | 'SCHEDULED', label: string) => (
    <Radio
      value={value}
      style={{
        flex: 1,
        minWidth: 180,
        padding: '12px 14px',
        border: `1px solid ${mode === value ? token.colorPrimary : token.colorBorder}`,
        borderRadius: token.borderRadius,
        background: mode === value ? token.colorPrimaryBg : undefined,
      }}
    >
      {label}
    </Radio>
  );
  const submit = () =>
    run({
      sendTime:
        mode === 'NOW'
          ? { mode: 'NOW', scheduledAt: null, timeZone: null }
          : { mode: 'SCHEDULED', scheduledAt: zonedToInstant(date, time, zone), timeZone: zone },
    });

  return (
    <>
      {alert}
      <Radio.Group
        value={mode}
        onChange={(e) => setMode(e.target.value as 'NOW' | 'SCHEDULED')}
        style={{ width: '100%' }}
      >
        <Flex gap={12} wrap>
          {card('NOW', 'Send now')}
          {card('SCHEDULED', 'Schedule')}
        </Flex>
      </Radio.Group>
      {mode === 'SCHEDULED' && (
        <Flex gap={12} wrap style={{ marginTop: 12 }}>
          <div>
            <label
              htmlFor="campaign-date"
              style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
            >
              Date
            </label>
            <DatePicker
              id="campaign-date"
              allowClear={false}
              value={dayjs(date)}
              disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
              onChange={(d) => d && setDate(d.format('YYYY-MM-DD'))}
            />
          </div>
          <div>
            <label
              htmlFor="campaign-time"
              style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
            >
              Time
            </label>
            <TimePicker
              id="campaign-time"
              allowClear={false}
              format="HH:mm"
              minuteStep={5}
              value={dayjs(`2000-01-01T${time}`)}
              onChange={(t) => t && setTime(t.format('HH:mm'))}
            />
          </div>
          <div style={{ flex: 1, minWidth: 220 }}>
            <label
              htmlFor="campaign-zone"
              style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
            >
              Time zone
            </label>
            <Select<string>
              id="campaign-zone"
              showSearch
              style={{ width: '100%' }}
              value={zone}
              onChange={setZone}
              options={zones.map((z) => ({ value: z, label: z }))}
            />
          </div>
        </Flex>
      )}
      <Typography.Paragraph type="secondary" style={{ fontSize: 13, margin: '12px 0 0' }}>
        {mode === 'NOW'
          ? 'The campaign goes out when you press Send.'
          : 'The time is kept with the campaign; it goes out then once you press Schedule.'}
      </Typography.Paragraph>
      <Buttons busy={busy} onSave={() => void submit()} onCancel={close} />
    </>
  );
}

export function SendTimeSummary({ c }: { c: Campaign }) {
  return (
    <Typography.Text>
      {c.sendMode === 'SCHEDULED' && c.scheduledAt && c.timeZone
        ? `Scheduled: ${describeInZone(c.scheduledAt, c.timeZone)}`
        : 'Send now'}
    </Typography.Text>
  );
}
