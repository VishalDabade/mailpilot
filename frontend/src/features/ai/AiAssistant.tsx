/**
 * The AI assistant panel (UI only, a design preview): subject lines, email text and better wording.
 * Results are examples made in the browser (aiSamples.ts); nothing is sent to an AI service yet.
 */
import { BulbOutlined, CheckOutlined, CopyOutlined, ReloadOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  Card,
  Drawer,
  Empty,
  Flex,
  Input,
  Segmented,
  Select,
  Skeleton,
  Space,
  Tag,
  Typography,
} from 'antd';
import { useMemo, useRef, useState, type ReactNode } from 'react';
import { copyText } from '@/shared/copyText';
import { useToast } from '@/shared/ui/toast';
import { sampleResults, type AiLength, type AiMode, type AiTone } from './aiSamples';
import { AiAssistantContext, type AiAssistantApi, type AiOpen } from './useAiAssistant';

const MODES: { value: AiMode; label: string; ask: string; placeholder: string }[] = [
  {
    value: 'subject',
    label: 'Subject lines',
    ask: 'What is the email about?',
    placeholder: 'e.g. 20% off winter jackets this weekend',
  },
  {
    value: 'write',
    label: 'Write email text',
    ask: 'What should the email say?',
    placeholder: 'e.g. Invite customers to our product webinar on 12 January',
  },
  {
    value: 'improve',
    label: 'Improve text',
    ask: 'Paste the text to improve',
    placeholder: 'e.g. we have new stuff in the shop come and see',
  },
];

const TONES: { value: AiTone; label: string }[] = [
  { value: 'friendly', label: 'Friendly' },
  { value: 'professional', label: 'Professional' },
  { value: 'urgent', label: 'Urgent' },
  { value: 'playful', label: 'Playful' },
];

const STARTERS: Record<AiMode, string[]> = {
  subject: ['Holiday sale', 'New feature launch', 'Event invitation'],
  write: ['Welcome a new customer', 'Ask for feedback', 'Announce a price change'],
  improve: ['Make it shorter', 'Make it more friendly', 'Fix grammar and spelling'],
};

function AiPanel({ start, onClose }: { start: AiOpen; onClose: () => void }) {
  const toast = useToast();
  const [mode, setMode] = useState<AiMode>(start.mode ?? 'subject');
  const [prompt, setPrompt] = useState(start.prompt ?? '');
  const [tone, setTone] = useState<AiTone>('friendly');
  const [length, setLength] = useState<AiLength>('medium');
  const [audience, setAudience] = useState('');
  const [results, setResults] = useState<string[] | null>(null);
  const [working, setWorking] = useState(false);
  const [used, setUsed] = useState<number | null>(null);
  const timer = useRef<number>();
  const def = MODES.find((m) => m.value === mode) ?? MODES[0]!;

  const generate = () => {
    window.clearTimeout(timer.current);
    setWorking(true);
    setUsed(null);
    // a short pause, as a real assistant would take; the examples themselves are made at once
    timer.current = window.setTimeout(() => {
      setResults(sampleResults({ mode, prompt, tone, length, audience }));
      setWorking(false);
    }, 600);
  };

  const copy = async (text: string) => {
    try {
      await copyText(text);
      toast.success('Copied.');
    } catch {
      toast.error('Could not copy. Select the text and copy it instead.');
    }
  };

  return (
    <Flex vertical gap={16}>
      <Alert
        type="info"
        showIcon
        title="Design preview"
        description="The AI assistant is not connected yet: the results below are examples made in your browser from what you type. Nothing is sent anywhere."
      />
      <Segmented<AiMode>
        block
        aria-label="What to do"
        value={mode}
        onChange={(m) => {
          setMode(m);
          setResults(null);
        }}
        options={MODES.map((m) => ({ value: m.value, label: m.label }))}
      />
      <div>
        <label htmlFor="ai-prompt" style={{ display: 'block', fontWeight: 500, marginBottom: 6 }}>
          {def.ask}
        </label>
        <Input.TextArea
          id="ai-prompt"
          autoSize={{ minRows: 3, maxRows: 8 }}
          maxLength={1000}
          showCount
          placeholder={def.placeholder}
          value={prompt}
          onChange={(e) => setPrompt(e.target.value)}
        />
        <Flex gap={6} wrap style={{ marginTop: 8 }} aria-label="Ideas to start from">
          {STARTERS[mode].map((s) => (
            <Tag.CheckableTag key={s} checked={false} onChange={() => setPrompt(s)}>
              {s}
            </Tag.CheckableTag>
          ))}
        </Flex>
      </div>
      <Flex gap={12} wrap>
        <div style={{ flex: '1 1 160px' }}>
          <label htmlFor="ai-tone" style={{ display: 'block', fontWeight: 500, marginBottom: 6 }}>
            Tone
          </label>
          <Select
            id="ai-tone"
            aria-label="Tone"
            value={tone}
            onChange={setTone}
            options={TONES}
            style={{ width: '100%' }}
          />
        </div>
        {mode === 'write' && (
          <div style={{ flex: '1 1 160px' }}>
            <span style={{ display: 'block', fontWeight: 500, marginBottom: 6 }}>Length</span>
            <Segmented<AiLength>
              aria-label="Length"
              value={length}
              onChange={setLength}
              options={[
                { value: 'short', label: 'Short' },
                { value: 'medium', label: 'Medium' },
                { value: 'long', label: 'Long' },
              ]}
            />
          </div>
        )}
        {mode !== 'improve' && (
          <div style={{ flex: '1 1 200px' }}>
            <label
              htmlFor="ai-audience"
              style={{ display: 'block', fontWeight: 500, marginBottom: 6 }}
            >
              Who is it for? <Typography.Text type="secondary">(optional)</Typography.Text>
            </label>
            <Input
              id="ai-audience"
              maxLength={100}
              placeholder="e.g. existing customers"
              value={audience}
              onChange={(e) => setAudience(e.target.value)}
            />
          </div>
        )}
      </Flex>
      <Space>
        <Button
          type="primary"
          icon={<BulbOutlined />}
          loading={working}
          disabled={!prompt.trim()}
          onClick={generate}
        >
          Generate
        </Button>
        {results && (
          <Button icon={<ReloadOutlined />} disabled={working} onClick={generate}>
            Try again
          </Button>
        )}
      </Space>

      <section aria-label="Results" aria-live="polite">
        {working ? (
          <Skeleton active paragraph={{ rows: 4 }} />
        ) : !results ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description="Describe what you need, then press Generate."
          />
        ) : (
          <Flex vertical gap={8}>
            {results.map((text, i) => (
              <Card key={i} size="small">
                <Typography.Paragraph
                  style={{ whiteSpace: 'pre-wrap', margin: 0 }}
                  aria-label={`Suggestion ${i + 1}`}
                >
                  {text}
                </Typography.Paragraph>
                <Flex gap={8} justify="flex-end" style={{ marginTop: 8 }}>
                  <Button size="small" icon={<CopyOutlined />} onClick={() => void copy(text)}>
                    Copy
                  </Button>
                  {start.onUse && (
                    <Button
                      size="small"
                      type="primary"
                      icon={<CheckOutlined />}
                      onClick={() => {
                        start.onUse?.(text);
                        setUsed(i);
                        onClose();
                      }}
                    >
                      {used === i ? 'Used' : (start.useLabel ?? 'Use')}
                    </Button>
                  )}
                </Flex>
              </Card>
            ))}
          </Flex>
        )}
      </section>
    </Flex>
  );
}

/** Gives the app the AI assistant panel; open it with useAiAssistant(). */
export function AiAssistantProvider({ children }: { children: ReactNode }) {
  const [start, setStart] = useState<AiOpen | null>(null);
  // a new panel each time it is opened, starting from what was passed
  const [round, setRound] = useState(0);
  const api: AiAssistantApi = useMemo(
    () => ({
      open: (options = {}) => {
        setStart(options);
        setRound((n) => n + 1);
      },
    }),
    [],
  );
  return (
    <AiAssistantContext.Provider value={api}>
      {children}
      <Drawer
        open={start !== null}
        onClose={() => setStart(null)}
        size="large"
        title={
          <Space>
            <BulbOutlined />
            AI assistant
            <Tag color="blue">Preview</Tag>
          </Space>
        }
        destroyOnHidden
      >
        {start && <AiPanel key={round} start={start} onClose={() => setStart(null)} />}
      </Drawer>
    </AiAssistantContext.Provider>
  );
}
