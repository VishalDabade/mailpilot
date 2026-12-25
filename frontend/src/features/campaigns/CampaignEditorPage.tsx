import {
  BarChartOutlined,
  CopyOutlined,
  DeleteOutlined,
  EditOutlined,
  EyeOutlined,
  DesktopOutlined,
  InboxOutlined,
  MobileOutlined,
  MoreOutlined,
  RollbackOutlined,
  SaveOutlined,
  SendOutlined,
  SwapOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Badge,
  Button,
  Card,
  Col,
  Dropdown,
  Flex,
  Input,
  Modal,
  Row,
  Tabs,
  Segmented,
  Skeleton,
  Space,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { replyApi } from '@/features/replies/replyApi';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/states';
import { StatusBadge } from '@/shared/ui/StatusBadge';
import { useToast } from '@/shared/ui/toast';
import { STARTER_MJML } from '@/features/content/builderBlocks';
import { renderForContact, testContact } from '@/features/content/personalize';
import { compileMjml } from '@/features/content/starterDesigns';
import { PreviewModal, TemplateNameDialog } from '@/features/content/TemplateDialogs';
import { editorPath, templatesApi } from '@/features/content/templateApi';
import { SendTestDialog } from '@/features/delivery/SendTestDialog';
import { TEST_EMAIL_PERM } from '@/features/delivery/providerApi';
import { CAMPAIGN_PERMS, campaignsApi, type Campaign, type Changes } from './campaignApi';
import { CampaignCompose } from './CampaignCompose';
import { CampaignReplies } from './CampaignReplies';
import { ReviewSend } from './ReviewSend';
import { ChooseDesignDialog, ContentChecks, NoContent, type DesignChoice } from './CampaignContent';
import {
  FromForm,
  FromSummary,
  Section,
  SendTimeForm,
  SendTimeSummary,
  SubjectForm,
  SubjectSummary,
  ToForm,
  ToSummary,
  type SectionKey,
} from './CampaignSections';
import { checkContent } from './contentChecks';
import { preSendApi } from './preSendApi';
import { PreSendChecks, type CheckState } from './PreSendChecks';
import { TrackingCard } from './TrackingCard';
import { ScheduledPanel } from './ScheduledPanel';
import { describeInZone } from './sendTime';
import { SendingPanel } from './SendingPanel';

/** "2/5 items complete" with one bar per section. */
function Progress({ done }: { done: number }) {
  const { token } = theme.useToken();
  return (
    <div style={{ padding: '14px 20px' }}>
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        {done}/5 items complete
      </Typography.Text>
      <Flex gap={6} style={{ marginTop: 6 }} aria-hidden>
        {[0, 1, 2, 3, 4].map((i) => (
          <div
            key={i}
            style={{
              flex: 1,
              height: 4,
              borderRadius: 2,
              background: i < done ? token.colorSuccess : token.colorFillSecondary,
            }}
          />
        ))}
      </Flex>
    </div>
  );
}

/** Emails are laid out for about 600 px: shown at that width, scaled down to fit a narrower panel. */
/** Where the chosen layout of drafts is kept. */
const LAYOUT_KEY = 'mailpilot.campaign.layout';
const EMAIL_WIDTH = 640;
/** A phone's screen width: emails reflow to it as on a phone. */
const PHONE_WIDTH = 375;

function FittedEmail({
  html,
  title,
  height,
  width = EMAIL_WIDTH,
}: {
  html: string;
  title: string;
  height: number;
  width?: number;
}) {
  const box = useRef<HTMLDivElement>(null);
  const [scale, setScale] = useState(1);
  useEffect(() => {
    const el = box.current;
    if (!el || typeof ResizeObserver === 'undefined') return undefined;
    // a hidden box measures 0 wide: keep the last scale until it is shown (never divide by 0)
    const fit = () => {
      if (el.clientWidth > 0) setScale(Math.min(1, el.clientWidth / width));
    };
    fit();
    const ro = new ResizeObserver(fit);
    ro.observe(el);
    return () => ro.disconnect();
  }, [width]);
  return (
    <div
      ref={box}
      style={{ width: '100%', maxWidth: width, margin: '0 auto', height, overflow: 'hidden' }}
    >
      <iframe
        title={title}
        sandbox=""
        srcDoc={html}
        style={{
          width,
          height: height / scale,
          border: 0,
          background: '#fff',
          transform: `scale(${scale})`,
          transformOrigin: '0 0',
        }}
      />
    </div>
  );
}

/** How the email looks in an inbox and opened, filled in as for the person looking. */
function PreviewPanel({
  c,
  html,
  onPreview,
  onTest,
  canTest,
}: {
  c: Campaign;
  html: string | null;
  onPreview: () => void;
  onTest: () => void;
  canTest: boolean;
}) {
  const { token } = theme.useToken();
  const [device, setDevice] = useState<'desktop' | 'mobile'>('desktop');
  return (
    <Card styles={{ body: { padding: 0 } }} style={{ position: 'sticky', top: 16 }}>
      <Flex justify="center" gap={8} wrap style={{ padding: 12 }}>
        <Segmented
          aria-label="Preview size"
          value={device}
          onChange={(v) => setDevice(v as 'desktop' | 'mobile')}
          options={[
            { value: 'desktop', label: 'Desktop', icon: <DesktopOutlined /> },
            { value: 'mobile', label: 'Mobile', icon: <MobileOutlined /> },
          ]}
        />
        <Button icon={<EyeOutlined />} disabled={!html} onClick={onPreview}>
          Preview
        </Button>
        {canTest && (
          <Button icon={<SendOutlined />} disabled={!html} onClick={onTest}>
            Send a test email
          </Button>
        )}
      </Flex>
      <div
        aria-label="In the inbox"
        style={{
          margin: '0 16px 12px',
          padding: '10px 12px',
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: token.borderRadius,
        }}
      >
        <Typography.Text strong ellipsis style={{ display: 'block' }}>
          {c.fromName ?? 'From name'}
        </Typography.Text>
        <Typography.Text ellipsis style={{ display: 'block' }}>
          {c.subject ?? <Typography.Text type="secondary">No subject yet</Typography.Text>}
        </Typography.Text>
        <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 13 }}>
          {c.previewText ?? ''}
        </Typography.Text>
      </div>
      <div
        style={{
          height: 620,
          background: '#f4f5f7',
          borderTop: `1px solid ${token.colorBorderSecondary}`,
        }}
      >
        {html ? (
          <FittedEmail
            html={html}
            title={`Email of ${c.name}`}
            height={620}
            width={device === 'mobile' ? PHONE_WIDTH : EMAIL_WIDTH}
          />
        ) : (
          <Flex align="center" justify="center" style={{ height: '100%', color: '#8c8c8c' }}>
            The email shows here once you choose a design.
          </Flex>
        )}
      </div>
    </Card>
  );
}

/** A campaign draft (D-03): To, From, Subject, Send time and Content, with the email beside them. */
export function CampaignEditorPage() {
  const [params, setParams] = useSearchParams();
  const { id = '' } = useParams();
  const { token } = theme.useToken();
  const { hasPermission, user } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [modal, modalHolder] = Modal.useModal();
  const loaded = useApiQuery(`campaign:${id}`, (s) => campaignsApi.get(id, s));
  const [c, setC] = useState<Campaign | null>(null);
  useEffect(() => {
    if (loaded.data) setC(loaded.data);
  }, [loaded.data]);
  const content = useApiQuery(c?.contentId ? `campaign:content:${c.contentId}` : null, (s) =>
    templatesApi.get(c!.contentId!, s),
  );
  // a sent campaign's replies, counted for its Replies tab
  const answered =
    !!c && c.status !== 'DRAFT' && c.status !== 'SCHEDULED' && hasPermission('campaign.reply.view');
  const replyTotal = useApiQuery(answered ? `campaign:replies:${id}` : null, (s) =>
    replyApi.list({ page: 0, size: 1, campaignId: id }, s),
  );
  const replyCount = replyTotal.meta?.totalElements ?? 0;
  const [open, setOpen] = useState<SectionKey | null>(null);
  const [choosing, setChoosing] = useState(false);
  const [renaming, setRenaming] = useState(false);
  const [description, setDescription] = useState('');
  const [previewing, setPreviewing] = useState(false);
  const [testing, setTesting] = useState(false);
  const [sending, setSending] = useState(false);
  const [reviewing, setReviewing] = useState(false);
  // a draft laid out like a new email (compose) or as sections to open one by one (steps)
  const [layout, setLayout] = useState<'compose' | 'steps'>(() =>
    localStorage.getItem(LAYOUT_KEY) === 'steps' ? 'steps' : 'compose',
  );
  const chooseLayout = (next: 'compose' | 'steps') => {
    localStorage.setItem(LAYOUT_KEY, next);
    setLayout(next);
  };
  // a stable callback, so the sending panel's timer is not restarted on every render
  const loadedRef = useRef(loaded);
  loadedRef.current = loaded;
  const refresh = useCallback(() => loadedRef.current.reload(), []);

  const html = content.data?.html ?? null;
  const shown = useMemo(
    () => (html ? renderForContact(html, testContact(user?.name, user?.email)) : null),
    [html, user?.name, user?.email],
  );
  const checks = useMemo(() => (html !== null ? checkContent(html) : []), [html]);

  // Before you send (D-05): run by the server whenever the email, subject or sender changes
  const [checkState, setCheckState] = useState<CheckState>({
    running: false,
    report: null,
    error: null,
  });
  const canCheck =
    c !== null && c.status === 'DRAFT' && !c.archived && hasPermission(CAMPAIGN_PERMS.update);
  const checkInput =
    c && html !== null && c.done === 5
      ? { html, subject: c.subject, previewText: c.previewText, senderId: c.senderId }
      : null;
  const checkKey = checkInput ? JSON.stringify(checkInput) : null;
  const checkRun = useRef(0);
  const runChecks = useCallback(async (input: NonNullable<typeof checkInput>) => {
    const run = ++checkRun.current;
    setCheckState((s) => ({ ...s, running: true, error: null }));
    try {
      const r = await preSendApi.check(input);
      if (run === checkRun.current) setCheckState({ running: false, report: r.data, error: null });
    } catch (err) {
      if (run === checkRun.current)
        setCheckState({
          running: false,
          report: null,
          error: err instanceof ApiError ? err.message : 'MailPilot could not be reached.',
        });
    }
  }, []);
  const checkedKey = useRef<string | null>(null);
  useEffect(() => {
    if (!canCheck || !checkKey || checkedKey.current === checkKey) return;
    checkedKey.current = checkKey;
    void runChecks(JSON.parse(checkKey) as NonNullable<typeof checkInput>);
  }, [canCheck, checkKey, runChecks]);

  if (loaded.error && !loaded.data)
    return <ErrorState error={loaded.error} onRetry={loaded.reload} />;
  if (!c) return <Skeleton active />;

  const editable = c.status === 'DRAFT' && !c.archived && hasPermission(CAMPAIGN_PERMS.update);
  const contentProblem = checks.some((x) => x.level === 'error');
  const sendBlocked: string | null = !editable
    ? 'Only drafts you may change can be sent.'
    : c.done < 5
      ? `Finish the ${5 - c.done} remaining ${c.done === 4 ? 'section' : 'sections'} first.`
      : contentProblem
        ? 'Fix the email first (see Content).'
        : checkState.running
          ? 'Checking the email first…'
          : checkState.report?.verdict === 'BLOCKED'
            ? 'Fix the problems under Before you send first.'
            : null;
  const scheduling = c.sendMode === 'SCHEDULED';

  const when =
    scheduling && c.scheduledAt && c.timeZone ? describeInZone(c.scheduledAt, c.timeZone) : null;
  /** Review and send: the last look, then send (or schedule) on confirming. */
  const confirmSend = () => setReviewing(true);
  const sendNow = async () => {
    setSending(true);
    try {
      const r = when
        ? await campaignsApi.schedule(c.id, c.version)
        : await campaignsApi.send(c.id, c.version);
      setC(r.data);
      toast.success(when ? `${c.name} is scheduled for ${when}.` : `${c.name} is being sent.`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The campaign could not be sent.');
      if (err instanceof ApiError && err.status === 409) loaded.reload();
      throw err;
    } finally {
      setSending(false);
    }
  };

  const save = async (changes: Changes) => {
    try {
      const r = await campaignsApi.update(c.id, c.version, changes);
      setC(r.data);
    } catch (err) {
      if (err instanceof ApiError && err.status === 409) {
        toast.error('Someone else changed this campaign; showing their version.');
        loaded.reload();
      }
      throw err;
    }
  };

  const applyDesign = async (choice: DesignChoice) => {
    let email;
    if (choice.kind === 'template') {
      email = await templatesApi.copyTo(choice.template.id, c.id, c.name);
    } else {
      const mjml = choice.kind === 'starter' ? choice.mjml : STARTER_MJML;
      const html = choice.kind === 'starter' ? choice.html : await compileMjml(STARTER_MJML);
      email = await templatesApi.createFrom({
        editor: 'BUILDER',
        name: c.name,
        mjml,
        html,
        campaignId: c.id,
      });
    }
    const old = c.contentId;
    await save({ content: { contentId: email.data.template.id } });
    if (old) await templatesApi.remove(old).catch(() => undefined);
    setChoosing(false);
    navigate(editorPath(email.data.template));
  };

  const act = async (work: () => Promise<unknown>, done: string) => {
    try {
      await work();
      toast.success(done);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'That did not work. Try again.');
    }
  };

  const menu: MenuProps['items'] = [
    ...(hasPermission(CAMPAIGN_PERMS.create)
      ? [
          {
            key: 'duplicate',
            icon: <CopyOutlined />,
            label: 'Duplicate',
            onClick: () =>
              void act(async () => {
                const r = await campaignsApi.duplicate(c);
                navigate(`/campaigns/${r.data.id}`);
              }, `Copy of ${c.name} created.`),
          },
        ]
      : []),
    ...(hasPermission(CAMPAIGN_PERMS.update)
      ? [
          c.archived
            ? {
                key: 'restore',
                icon: <RollbackOutlined />,
                label: 'Restore',
                onClick: () =>
                  void act(
                    async () => setC((await campaignsApi.archive(c.id, false)).data),
                    `${c.name} restored.`,
                  ),
              }
            : {
                key: 'archive',
                icon: <InboxOutlined />,
                label: 'Archive',
                onClick: () =>
                  void act(
                    async () => setC((await campaignsApi.archive(c.id, true)).data),
                    `${c.name} archived.`,
                  ),
              },
        ]
      : []),
    ...(hasPermission(CAMPAIGN_PERMS.delete) && c.status === 'DRAFT'
      ? [
          { type: 'divider' as const },
          {
            key: 'delete',
            icon: <DeleteOutlined />,
            danger: true,
            label: 'Delete',
            onClick: () =>
              void modal.confirm({
                title: `Delete ${c.name}?`,
                content: 'The draft and its email are deleted for good.',
                okText: 'Delete',
                okButtonProps: { danger: true },
                onOk: () =>
                  act(async () => {
                    await campaignsApi.removeWithEmail(c);
                    navigate('/campaigns');
                  }, `${c.name} deleted.`),
              }),
          },
        ]
      : []),
  ];

  const section = (
    key: SectionKey,
    title: string,
    question: string,
    summary: React.ReactNode,
    form: React.ReactNode,
  ) => (
    <Section
      key={key}
      title={title}
      question={question}
      summary={summary}
      done={c.checklist[key]}
      open={open === key}
      editable={editable}
      onToggle={() => setOpen(open === key ? null : key)}
    >
      {form}
    </Section>
  );
  const close = () => setOpen(null);
  /** Sent (or sending) campaigns: the numbers and the email on tabs of their own. */
  const sent = c.status !== 'DRAFT' && c.status !== 'SCHEDULED';
  const tabParam = params.get('tab');
  const seesReplies = hasPermission('campaign.reply.view');
  const tab =
    tabParam === 'email' ? 'email' : tabParam === 'replies' && seesReplies ? 'replies' : 'metrics';
  const emailView = (
    <Row gutter={[16, 16]}>
      <Col xs={24} lg={14}>
        <Card styles={{ body: { padding: 0 } }}>
          <Progress done={c.done} />
          {section(
            'to',
            'To',
            'Who are you sending this email to?',
            <ToSummary c={c} />,
            <ToForm c={c} save={save} close={close} />,
          )}
          {section(
            'from',
            'From',
            'Who is sending this email?',
            <FromSummary c={c} />,
            <FromForm c={c} save={save} close={close} />,
          )}
          {section(
            'subject',
            'Subject',
            "What's the subject line for this email?",
            <SubjectSummary c={c} />,
            <SubjectForm c={c} save={save} close={close} />,
          )}
          {section(
            'sendTime',
            'Send time',
            'When should this email go out?',
            <SendTimeSummary c={c} />,
            <SendTimeForm c={c} save={save} close={close} />,
          )}
          <Section
            title="Content"
            question="Design the email."
            summary={null}
            done={c.checklist.content && !contentProblem}
            problem={c.checklist.content && contentProblem}
            open
            editable={false}
            onToggle={() => undefined}
          >
            {c.contentId ? (
              <Flex vertical gap={12}>
                {content.isLoading ? (
                  <Skeleton active paragraph={{ rows: 2 }} />
                ) : (
                  <ContentChecks checks={checks} />
                )}
                {editable && content.data && (
                  <Space wrap>
                    <Button
                      type="primary"
                      icon={<EditOutlined />}
                      onClick={() => navigate(editorPath(content.data!.template))}
                    >
                      Edit design
                    </Button>
                    <Button icon={<SwapOutlined />} onClick={() => setChoosing(true)}>
                      Replace design
                    </Button>
                    {hasPermission('design.template.create') && (
                      <Button
                        icon={<SaveOutlined />}
                        onClick={() =>
                          void act(
                            () => templatesApi.copyTo(c.contentId!, null, c.name),
                            `Saved to Templates as ${c.name}.`,
                          )
                        }
                      >
                        Save as template
                      </Button>
                    )}
                  </Space>
                )}
              </Flex>
            ) : (
              <NoContent editable={editable} onChoose={() => setChoosing(true)} />
            )}
          </Section>
        </Card>
        <TrackingCard c={c} editable={editable} save={save} />
        {canCheck && (
          <PreSendChecks
            state={checkState}
            complete={checkInput !== null}
            onRun={() => checkInput && void runChecks(checkInput)}
          />
        )}
        <Typography.Paragraph
          type="secondary"
          style={{ marginTop: 12, fontSize: 13, color: token.colorTextTertiary }}
        >
          Changes are saved per section.
        </Typography.Paragraph>
      </Col>
      <Col xs={24} lg={10}>
        <PreviewPanel
          c={c}
          html={shown}
          canTest={hasPermission(TEST_EMAIL_PERM)}
          onPreview={() => setPreviewing(true)}
          onTest={() => setTesting(true)}
        />
      </Col>
    </Row>
  );

  const compose = editable && c.status === 'DRAFT' && layout === 'compose';
  const composeView = (
    <CampaignCompose
      c={c}
      editable={editable}
      save={save}
      contentBar={
        c.contentId ? (
          <Flex vertical gap={8}>
            {content.isLoading ? (
              <Skeleton active paragraph={{ rows: 1 }} />
            ) : (
              <ContentChecks checks={checks} />
            )}
            <Space wrap>
              {content.data && (
                <Button
                  type="primary"
                  icon={<EditOutlined />}
                  onClick={() => navigate(editorPath(content.data!.template))}
                >
                  Edit design
                </Button>
              )}
              <Button icon={<SwapOutlined />} onClick={() => setChoosing(true)}>
                Replace design
              </Button>
              <Button icon={<EyeOutlined />} disabled={!shown} onClick={() => setPreviewing(true)}>
                Preview
              </Button>
              {hasPermission(TEST_EMAIL_PERM) && (
                <Button icon={<SendOutlined />} disabled={!shown} onClick={() => setTesting(true)}>
                  Send a test email
                </Button>
              )}
              {hasPermission('design.template.create') && (
                <Button
                  icon={<SaveOutlined />}
                  onClick={() =>
                    void act(
                      () => templatesApi.copyTo(c.contentId!, null, c.name),
                      `Saved to Templates as ${c.name}.`,
                    )
                  }
                >
                  Save as template
                </Button>
              )}
            </Space>
          </Flex>
        ) : (
          <Flex align="center" justify="space-between" gap={12} wrap>
            <Typography.Text type="secondary">
              No email yet: choose a design, a template or start from a blank one.
            </Typography.Text>
            <NoContent editable={editable} onChoose={() => setChoosing(true)} />
          </Flex>
        )
      }
      body={
        shown ? (
          <FittedEmail html={shown} title={`Email of ${c.name}`} height={640} width={EMAIL_WIDTH} />
        ) : null
      }
      below={
        <>
          <TrackingCard c={c} editable={editable} save={save} />
          {canCheck && (
            <PreSendChecks
              state={checkState}
              complete={checkInput !== null}
              onRun={() => checkInput && void runChecks(checkInput)}
            />
          )}
        </>
      }
    />
  );

  return (
    <>
      {modalHolder}
      <PageHeader
        breadcrumb={[{ label: 'Campaigns', to: '/campaigns' }, { label: c.name }]}
        title={c.name}
        tags={<StatusBadge status={c.archived ? 'ARCHIVED' : c.status} />}
        subtitle={c.description ?? `Regular email · owned by ${c.ownerName}`}
        extra={
          <Space wrap>
            {editable && c.status === 'DRAFT' && (
              <Segmented<'compose' | 'steps'>
                aria-label="Layout"
                value={layout}
                onChange={chooseLayout}
                options={[
                  { value: 'compose', label: 'Compose' },
                  { value: 'steps', label: 'Step by step' },
                ]}
              />
            )}
            {editable && (
              <Button
                icon={<EditOutlined />}
                onClick={() => {
                  setDescription(c.description ?? '');
                  setRenaming(true);
                }}
              >
                Rename
              </Button>
            )}
            {menu.length > 0 && (
              <Dropdown trigger={['click']} menu={{ items: menu }}>
                <Button icon={<MoreOutlined />} aria-label="More actions" />
              </Dropdown>
            )}
            {c.status === 'DRAFT' && (
              <Tooltip title={sendBlocked}>
                <Button
                  type="primary"
                  icon={<SendOutlined />}
                  disabled={sendBlocked !== null}
                  loading={sending}
                  onClick={confirmSend}
                >
                  {c.sendMode === 'SCHEDULED' ? 'Review and schedule' : 'Review and send'}
                </Button>
              </Tooltip>
            )}
          </Space>
        }
      />
      {c.archived && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="This campaign is archived."
          description="Restore it (More actions) to change it."
        />
      )}
      {c.status === 'SCHEDULED' && (
        <ScheduledPanel c={c} canChange={hasPermission(CAMPAIGN_PERMS.update)} onChanged={setC} />
      )}
      {sent ? (
        <Tabs
          activeKey={tab}
          tabBarExtraContent={
            <Space size={8}>
              {hasPermission('analytics.report.view') && (
                <Button
                  size="small"
                  icon={<BarChartOutlined />}
                  onClick={() => navigate(`/reports/campaigns/${encodeURIComponent(c.id)}`)}
                >
                  Full report
                </Button>
              )}
              {seesReplies && (
                <Button
                  size="small"
                  icon={<InboxOutlined />}
                  onClick={() => navigate(`/replies?campaignId=${encodeURIComponent(c.id)}`)}
                >
                  Replies
                </Button>
              )}
            </Space>
          }
          onChange={(key) => {
            const next = new URLSearchParams(params);
            if (key === 'metrics') next.delete('tab');
            else next.set('tab', key);
            setParams(next, { replace: true });
          }}
          items={[
            {
              key: 'metrics',
              label: 'Metrics',
              children: (
                <SendingPanel
                  c={c}
                  onTick={refresh}
                  canControl={hasPermission(CAMPAIGN_PERMS.update)}
                  onChanged={setC}
                />
              ),
            },
            { key: 'email', label: 'Email', children: emailView },
            ...(seesReplies
              ? [
                  {
                    key: 'replies',
                    label: (
                      <Space size={6}>
                        Replies
                        {replyCount > 0 && <Badge count={replyCount} overflowCount={999} />}
                      </Space>
                    ),
                    children: <CampaignReplies campaignId={c.id} />,
                  },
                ]
              : []),
          ]}
        />
      ) : compose ? (
        composeView
      ) : (
        emailView
      )}
      {reviewing && (
        <ReviewSend
          c={c}
          html={shown}
          when={when}
          warnings={checkState.report?.warnings ?? 0}
          onSend={sendNow}
          onClose={() => setReviewing(false)}
        />
      )}
      {choosing && <ChooseDesignDialog onChoose={applyDesign} onClose={() => setChoosing(false)} />}
      {renaming && (
        <TemplateNameDialog
          title="Rename campaign"
          okText="Save"
          label="Campaign name"
          initial={c.name}
          onClose={() => setRenaming(false)}
          onSubmit={async (name) => {
            await save({ setup: { name, description: description.trim() || null } });
            setRenaming(false);
          }}
        >
          <label
            htmlFor="campaign-description"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Internal description
          </label>
          <Input.TextArea
            id="campaign-description"
            rows={3}
            maxLength={1000}
            value={description}
            placeholder="Only your team sees this."
            onChange={(e) => setDescription(e.target.value)}
          />
        </TemplateNameDialog>
      )}
      {previewing && html && (
        <PreviewModal html={html} name={c.name} personalize onClose={() => setPreviewing(false)} />
      )}
      {testing && shown && (
        <SendTestDialog
          subject={c.subject ?? c.name}
          senderId={c.senderId}
          html={() => shown}
          onClose={() => setTesting(false)}
        />
      )}
    </>
  );
}
