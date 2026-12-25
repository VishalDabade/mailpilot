/**
 * A campaign draft laid out like a new email in a mail program: From, To, Subject and Send time as lines
 * of the message window (each shown as it is, or open to fill in), and the email itself as its body.
 */
import { CheckCircleFilled, EditOutlined } from '@ant-design/icons';
import { Button, Card, Flex, Typography, theme } from 'antd';
import { useState, type ReactNode } from 'react';
import type { Campaign, Changes } from './campaignApi';
import {
  FromForm,
  FromSummary,
  SendTimeForm,
  SendTimeSummary,
  SubjectForm,
  SubjectSummary,
  ToForm,
  ToSummary,
} from './CampaignSections';

type Key = 'from' | 'to' | 'subject' | 'sendTime';
type Save = (changes: Changes) => Promise<void>;

const LINES: { key: Key; label: string }[] = [
  { key: 'from', label: 'From' },
  { key: 'to', label: 'To' },
  { key: 'subject', label: 'Subject' },
  { key: 'sendTime', label: 'Send' },
];

function form(key: Key, c: Campaign, save: Save, close: () => void): ReactNode {
  switch (key) {
    case 'from':
      return <FromForm c={c} save={save} close={close} />;
    case 'to':
      return <ToForm c={c} save={save} close={close} />;
    case 'subject':
      return <SubjectForm c={c} save={save} close={close} />;
    default:
      return <SendTimeForm c={c} save={save} close={close} />;
  }
}

function summary(key: Key, c: Campaign): ReactNode {
  switch (key) {
    case 'from':
      return <FromSummary c={c} />;
    case 'to':
      return <ToSummary c={c} />;
    case 'subject':
      return <SubjectSummary c={c} />;
    default:
      return <SendTimeSummary c={c} />;
  }
}

export function CampaignCompose({
  c,
  editable,
  save,
  body,
  contentBar,
  below,
}: {
  c: Campaign;
  editable: boolean;
  save: Save;
  /** The email itself, or a small place to choose one. */
  body: ReactNode;
  /** The email's actions and checks, above the body. */
  contentBar: ReactNode;
  /** Tracking and the checks before sending, under the window. */
  below: ReactNode;
}) {
  const { token } = theme.useToken();
  // a line not filled in yet starts open; one is open at a time
  const [open, setOpen] = useState<Key | null>(() =>
    editable ? (LINES.find((l) => !c.checklist[l.key])?.key ?? null) : null,
  );
  return (
    <>
      <Card styles={{ body: { padding: 0 } }} aria-label="New email">
        {LINES.map((l) => {
          const editing = editable && open === l.key;
          return (
            <section
              key={l.key}
              aria-label={l.label}
              style={{ borderBottom: `1px solid ${token.colorSplit}`, padding: '10px 16px' }}
            >
              <Flex align="center" gap={12}>
                <Typography.Text
                  type="secondary"
                  style={{ width: 64, flex: 'none', fontWeight: 500 }}
                >
                  {l.label}
                </Typography.Text>
                <div style={{ flex: 1, minWidth: 0 }}>{!editing && summary(l.key, c)}</div>
                {c.checklist[l.key] && !editing && (
                  <CheckCircleFilled
                    aria-label="Done"
                    style={{ color: token.colorSuccess, flex: 'none' }}
                  />
                )}
                {editable && !editing && (
                  <Button
                    size="small"
                    type="link"
                    icon={<EditOutlined />}
                    aria-label={`Edit ${l.label}`}
                    onClick={() => setOpen(l.key)}
                  >
                    Edit
                  </Button>
                )}
              </Flex>
              {editing && (
                <div style={{ marginTop: 12 }}>{form(l.key, c, save, () => setOpen(null))}</div>
              )}
            </section>
          );
        })}
        <div style={{ padding: '10px 16px', borderBottom: `1px solid ${token.colorSplit}` }}>
          {contentBar}
        </div>
        <div aria-label="Email" style={{ background: token.colorFillQuaternary }}>
          {body}
        </div>
      </Card>
      {below}
    </>
  );
}
