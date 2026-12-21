import {
  BankOutlined,
  DeleteOutlined,
  EnvironmentOutlined,
  GlobalOutlined,
  LinkOutlined,
  PictureOutlined,
  SaveOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Anchor,
  Button,
  Card,
  Col,
  Flex,
  Form,
  Input,
  Popconfirm,
  Row,
  Select,
  Skeleton,
  Typography,
  Upload,
  theme,
} from 'antd';
import { useEffect, useMemo, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { useAuth } from '@/shared/auth/useAuth';
import { useUnsavedChangesWarning } from '@/shared/hooks/useUnsavedChangesWarning';
import { formatDateTime, formatDateTimeWith } from '@/shared/ui/format';
import { PageHeader } from '@/shared/ui/PageHeader';
import { InitialsAvatar } from '@/shared/ui/PersonCell';
import { SectionTitle } from '@/shared/ui/SectionTitle';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  displayPreferences,
  LOGO_MAX_BYTES,
  LOGO_TYPES,
  SETTINGS_PERMS,
  settingsApi,
  type Company,
  type CompanyDisplay,
  type SettingsOptions,
} from './api';
import { CompanyEmailCard } from './CompanyEmailCard';
import { usePreferences } from './preferencesContext';

const CRUMBS = [{ label: 'Settings' }];

/** What the form holds: every text as typed, empty choices as undefined. */
interface Values {
  name: string;
  website?: string;
  industry?: string;
  address: {
    line1?: string;
    line2?: string;
    city?: string;
    region?: string;
    postalCode?: string;
    country?: string;
  };
  display: CompanyDisplay;
}

function toValues(c: Company): Values {
  const a = c.address;
  return {
    name: c.name,
    website: c.website ?? undefined,
    industry: c.industry ?? undefined,
    address: {
      line1: a.line1 ?? undefined,
      line2: a.line2 ?? undefined,
      city: a.city ?? undefined,
      region: a.region ?? undefined,
      postalCode: a.postalCode ?? undefined,
      country: a.country ?? undefined,
    },
    display: { ...c.display },
  };
}

const text = (v: string | undefined) => v?.trim() || null;

/** The request body (without the version); also used to tell whether anything changed. */
function toInput(v: Values) {
  return {
    name: v.name.trim(),
    website: text(v.website),
    industry: v.industry ?? null,
    address: {
      line1: text(v.address.line1),
      line2: text(v.address.line2),
      city: text(v.address.city),
      region: text(v.address.region),
      postalCode: text(v.address.postalCode),
      country: v.address.country ?? null,
    },
    display: { ...v.display },
  };
}

/** Company profile, address, logo and the display defaults everyone starts from (F-04). */
export function CompanySettingsPage() {
  const company = useApiQuery('company', (signal) => settingsApi.company(signal));
  const options = useApiQuery('settings:options', (signal) => settingsApi.options(signal));

  const error = company.error ?? options.error;
  if (error && !(company.data && options.data)) {
    return (
      <>
        <PageHeader title="Company settings" breadcrumb={CRUMBS} />
        <Card>
          <ErrorState
            error={error}
            onRetry={() => (company.error ? company.reload() : options.reload())}
          />
        </Card>
      </>
    );
  }
  if (!company.data || !options.data) {
    return (
      <>
        <PageHeader title="Company settings" breadcrumb={CRUMBS} />
        <Card>
          <Skeleton active paragraph={{ rows: 10 }} />
        </Card>
      </>
    );
  }
  return <CompanyEditor loaded={company.data} options={options.data} reload={company.reload} />;
}

function CompanyEditor({
  loaded,
  options,
  reload,
}: {
  loaded: Company;
  options: SettingsOptions;
  reload: () => void;
}) {
  const { hasPermission } = useAuth();
  const toast = useToast();
  const preferences = usePreferences();
  const editable = hasPermission(SETTINGS_PERMS.companyUpdate);
  const [form] = Form.useForm<Values>();
  const [company, setCompany] = useState(loaded);
  const [initial, setInitial] = useState(() => toValues(loaded));
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<{ message: string; conflict: boolean } | null>(null);
  useUnsavedChangesWarning(dirty && !busy);

  const display = Form.useWatch('display', form) ?? initial.display;
  const watched = (Form.useWatch([], form) as Values | undefined) ?? initial;
  const example = useMemo(
    () => formatDateTimeWith('2026-12-31T13:30:00Z', displayPreferences(display)),
    [display],
  );

  const onChange = (_: unknown, all: Values) => {
    setDirty(JSON.stringify(toInput(all)) !== JSON.stringify(toInput(initial)));
  };

  const save = async () => {
    if (busy || !editable) return;
    let values: Values;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      const { data } = await settingsApi.updateCompany({
        version: company.version,
        ...toInput({ ...initial, ...values }),
      });
      setCompany(data);
      const next = toValues(data);
      setInitial(next);
      form.setFieldsValue(next);
      setDirty(false);
      toast.success('Company settings saved.');
      void preferences.reload();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      if (err.kind === 'validation' && err.details.length) {
        form.setFields(
          err.details.map((d) => ({
            name: d.field.split('.') as never,
            errors: [d.message],
          })),
        );
      } else {
        setProblem({ message: err.message, conflict: err.kind === 'conflict' });
      }
    } finally {
      setBusy(false);
    }
  };

  const select = (list: { value: string; label: string }[]) =>
    list.map((o) => ({ value: o.value, label: o.label }));
  const choice = { showSearch: { optionFilterProp: 'label' as const } };

  return (
    <>
      <PageHeader
        title="Company settings"
        subtitle={
          company.updatedAt
            ? `Last changed ${formatDateTime(company.updatedAt)}`
            : 'Your company details and the formats everyone starts with.'
        }
        breadcrumb={CRUMBS}
        extra={
          editable && (
            <Button
              type="primary"
              icon={<SaveOutlined />}
              loading={busy}
              disabled={!dirty}
              onClick={() => void save()}
            >
              Save changes
            </Button>
          )
        }
      />

      {!editable && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="You can see the company settings. Changing them needs the Update company settings permission."
        />
      )}
      {problem && (
        <Alert
          type="error"
          showIcon
          role="alert"
          style={{ marginBottom: 16 }}
          title={
            problem.conflict
              ? 'Someone else changed these settings meanwhile. Reload to see the latest version; your changes here are not saved.'
              : problem.message
          }
          action={
            problem.conflict && (
              <Button size="small" onClick={reload}>
                Reload
              </Button>
            )
          }
        />
      )}

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={16}>
          <Form
            form={form}
            layout="vertical"
            requiredMark
            noValidate
            disabled={!editable || busy}
            initialValues={initial}
            onValuesChange={onChange}
            onFinish={() => void save()}
          >
            <Card
              id="settings-company"
              title={
                <SectionTitle
                  icon={<BankOutlined />}
                  title="Company"
                  hint="Your company's name, industry and website"
                />
              }
              style={{ marginBottom: 16 }}
            >
              <Row gutter={16}>
                <Col xs={24} md={12}>
                  <Form.Item
                    label="Company name"
                    name="name"
                    required
                    rules={[
                      { required: true, whitespace: true, message: 'Enter the company name.' },
                    ]}
                  >
                    <Input maxLength={200} autoComplete="organization" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Industry" name="industry">
                    <Select
                      allowClear
                      placeholder="Choose an industry"
                      aria-label="Industry"
                      options={select(options.industries)}
                      {...choice}
                    />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item
                    label="Website"
                    name="website"
                    extra="For example example.com. Saved with https://."
                  >
                    <Input maxLength={300} inputMode="url" autoComplete="url" />
                  </Form.Item>
                </Col>
              </Row>
            </Card>

            <Card
              id="settings-address"
              title={
                <SectionTitle
                  icon={<EnvironmentOutlined />}
                  title="Address"
                  hint="Where your company is"
                  tone="green"
                />
              }
              style={{ marginBottom: 16 }}
            >
              <Row gutter={16}>
                <Col xs={24} md={12}>
                  <Form.Item label="Address line 1" name={['address', 'line1']}>
                    <Input maxLength={200} autoComplete="address-line1" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Address line 2" name={['address', 'line2']}>
                    <Input maxLength={200} autoComplete="address-line2" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="City" name={['address', 'city']}>
                    <Input maxLength={100} autoComplete="address-level2" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="State or region" name={['address', 'region']}>
                    <Input maxLength={100} autoComplete="address-level1" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Postal code" name={['address', 'postalCode']}>
                    <Input maxLength={20} autoComplete="postal-code" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Country" name={['address', 'country']}>
                    <Select
                      allowClear
                      placeholder="Choose a country"
                      aria-label="Country"
                      options={select(options.countries)}
                      {...choice}
                    />
                  </Form.Item>
                </Col>
              </Row>
            </Card>

            <Card
              id="settings-formats"
              title={
                <SectionTitle
                  icon={<GlobalOutlined />}
                  title="Dates, times and numbers"
                  hint="The formats everyone starts with"
                  tone="purple"
                />
              }
            >
              <Typography.Paragraph type="secondary">
                Everyone starts with these; each person can choose their own in My profile. Screens
                stay in English: the language sets number and date conventions.
              </Typography.Paragraph>
              <Row gutter={16}>
                <Col xs={24} md={12}>
                  <Form.Item label="Time zone" name={['display', 'timeZone']} required>
                    <Select
                      aria-label="Time zone"
                      options={options.timeZones.map((z) => ({ value: z, label: z }))}
                      {...choice}
                    />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Language" name={['display', 'language']} required>
                    <Select aria-label="Language" options={select(options.languages)} {...choice} />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Date format" name={['display', 'dateFormat']} required>
                    <Select aria-label="Date format" options={select(options.dateFormats)} />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item label="Time format" name={['display', 'timeFormat']} required>
                    <Select aria-label="Time format" options={select(options.timeFormats)} />
                  </Form.Item>
                </Col>
              </Row>
              <Typography.Text type="secondary">
                Example: <span className="tabular">{example}</span>
              </Typography.Text>
            </Card>
          </Form>
          <CompanyEmailCard editable={editable} />
        </Col>
        <Col xs={24} xl={8}>
          <Flex vertical gap={16} style={{ position: 'sticky', top: 84 }}>
            <ProfilePreview company={company} values={watched} industries={options.industries} />
            <LogoCard company={company} editable={editable} onChange={setCompany} />
            <Card size="small" title="On this page">
              <Anchor
                affix={false}
                offsetTop={84}
                items={[
                  { key: 'company', href: '#settings-company', title: 'Company' },
                  { key: 'address', href: '#settings-address', title: 'Address' },
                  { key: 'formats', href: '#settings-formats', title: 'Dates, times and numbers' },
                  { key: 'email', href: '#settings-email', title: 'Email configuration' },
                  { key: 'logo', href: '#settings-logo', title: 'Logo' },
                ]}
              />
            </Card>
          </Flex>
        </Col>
      </Row>
    </>
  );
}

/** The logo: shown with the session token (an `<img src>` to the API cannot send it). */
function LogoCard({
  company,
  editable,
  onChange,
}: {
  company: Company;
  editable: boolean;
  onChange: (c: Company) => void;
}) {
  const toast = useToast();
  const [url, setUrl] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!company.hasLogo) {
      setUrl(null);
      return undefined;
    }
    const controller = new AbortController();
    let objectUrl: string | null = null;
    settingsApi
      .logo(company.version, controller.signal)
      .then((blob) => {
        objectUrl = URL.createObjectURL(blob);
        setUrl(objectUrl);
      })
      .catch(() => {
        if (!controller.signal.aborted) setUrl(null);
      });
    return () => {
      controller.abort();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [company.hasLogo, company.version]);

  const upload = async (file: File) => {
    setError(null);
    if (!LOGO_TYPES.includes(file.type)) {
      setError('Choose a PNG, JPEG or WebP image.');
      return;
    }
    if (file.size > LOGO_MAX_BYTES) {
      setError('The logo can be at most 1 MB.');
      return;
    }
    setBusy(true);
    try {
      const { data } = await settingsApi.uploadLogo(file);
      onChange(data);
      toast.success('Logo saved.');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    setBusy(true);
    setError(null);
    try {
      const { data } = await settingsApi.removeLogo();
      onChange(data);
      toast.success('Logo removed.');
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card
      id="settings-logo"
      title={
        <SectionTitle
          icon={<PictureOutlined />}
          title="Logo"
          hint="Shown on your emails and pages"
          tone="magenta"
        />
      }
    >
      <Flex vertical gap={16}>
        <Flex
          align="center"
          justify="center"
          style={{
            height: 140,
            borderRadius: 8,
            border: '1px dashed var(--ant-color-border)',
            background: 'var(--ant-color-fill-quaternary)',
          }}
        >
          {url ? (
            <img
              src={url}
              alt={`${company.name} logo`}
              style={{ maxWidth: '90%', maxHeight: 120, objectFit: 'contain' }}
            />
          ) : (
            <Typography.Text type="secondary">
              <PictureOutlined /> No logo yet
            </Typography.Text>
          )}
        </Flex>
        {error && <Alert type="error" showIcon role="alert" title={error} />}
        <Typography.Text type="secondary">
          PNG, JPEG or WebP, up to 1 MB. A wide logo on a clear background works best.
        </Typography.Text>
        {editable && (
          <Flex gap={8} wrap>
            <Upload
              accept={LOGO_TYPES.join(',')}
              showUploadList={false}
              disabled={busy}
              beforeUpload={(file) => {
                void upload(file);
                return false;
              }}
            >
              <Button icon={<UploadOutlined />} loading={busy}>
                {company.hasLogo ? 'Replace logo' : 'Upload logo'}
              </Button>
            </Upload>
            {company.hasLogo && (
              <Popconfirm
                title="Remove the logo?"
                okText="Remove"
                okButtonProps={{ danger: true }}
                onConfirm={() => void remove()}
              >
                <Button danger icon={<DeleteOutlined />} disabled={busy}>
                  Remove
                </Button>
              </Popconfirm>
            )}
          </Flex>
        )}
      </Flex>
    </Card>
  );
}

/** How the company reads to others, as typed (before saving). */
function ProfilePreview({
  company,
  values,
  industries,
}: {
  company: Company;
  values: Values;
  industries: { value: string; label: string }[];
}) {
  const { token } = theme.useToken();
  const name = values.name?.trim() || company.name || 'Your company';
  const industry = industries.find((i) => i.value === values.industry)?.label;
  const place = [values.address?.city, values.address?.country].filter(Boolean).join(', ');
  const site = values.website?.trim();
  return (
    <Card
      styles={{ body: { padding: 0 } }}
      style={{ overflow: 'hidden' }}
      aria-label="Company profile preview"
    >
      <div
        style={{
          height: 64,
          background: 'linear-gradient(120deg, #15803d 0%, #16a34a 55%, #4ade80 100%)',
        }}
      />
      <div style={{ padding: '0 20px 18px', marginTop: -26 }}>
        <div
          style={{
            display: 'inline-block',
            padding: 3,
            borderRadius: '50%',
            background: token.colorBgContainer,
          }}
        >
          <InitialsAvatar name={name} size={52} />
        </div>
        <Typography.Title level={5} style={{ margin: '6px 0 2px' }} ellipsis>
          {name}
        </Typography.Title>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {[industry, place].filter(Boolean).join(' · ') || 'Add your industry and city'}
        </Typography.Text>
        {site && (
          <Flex align="center" gap={6} style={{ marginTop: 8, color: token.colorPrimary }}>
            <LinkOutlined />
            <Typography.Text ellipsis style={{ color: token.colorPrimary }}>
              {site.replace(/^https?:\/\//, '')}
            </Typography.Text>
          </Flex>
        )}
      </div>
    </Card>
  );
}
