import { Alert, Button, Card, Col, Form, Row, Select, Skeleton, Typography } from 'antd';
import { useMemo, useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { formatDateTimeWith } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import { useToast } from '@/shared/ui/toast';
import {
  displayPreferences,
  settingsApi,
  type CompanyDisplay,
  type Display,
  type Option,
  type Preferences,
  type SettingsOptions,
} from './api';
import { usePreferences } from './preferencesContext';

/** The select value standing for "no own choice: follow the company". */
const COMPANY = '';

type Values = Record<keyof Display, string>;

const toValues = (own: Display): Values => ({
  timeZone: own.timeZone ?? COMPANY,
  language: own.language ?? COMPANY,
  dateFormat: own.dateFormat ?? COMPANY,
  timeFormat: own.timeFormat ?? COMPANY,
});

const toDisplay = (v: Values): Display => ({
  timeZone: v.timeZone || null,
  language: v.language || null,
  dateFormat: (v.dateFormat || null) as Display['dateFormat'],
  timeFormat: (v.timeFormat || null) as Display['timeFormat'],
});

/** Your own time zone, language, date and time formats; anything left empty follows the company. */
export function PreferencesCard() {
  const prefs = useApiQuery('me:preferences', (signal) => settingsApi.preferences(signal));
  const options = useApiQuery('settings:options', (signal) => settingsApi.options(signal));

  const error = prefs.error ?? options.error;
  return (
    <Card title="Dates, times and numbers">
      {error && !(prefs.data && options.data) ? (
        <ErrorState
          error={error}
          onRetry={() => (prefs.error ? prefs.reload() : options.reload())}
        />
      ) : !prefs.data || !options.data ? (
        <Skeleton active paragraph={{ rows: 4 }} />
      ) : (
        <PreferencesForm key={prefs.data.version} loaded={prefs.data} options={options.data} />
      )}
    </Card>
  );
}

function PreferencesForm({ loaded, options }: { loaded: Preferences; options: SettingsOptions }) {
  const toast = useToast();
  const gate = usePreferences();
  const [form] = Form.useForm<Values>();
  const [saved, setSaved] = useState(loaded);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const initial = useMemo(() => toValues(saved.own), [saved]);
  const [current, setCurrent] = useState<Values>(initial);
  const dirty = JSON.stringify(current) !== JSON.stringify(initial);

  const effective: CompanyDisplay = {
    timeZone: current.timeZone || saved.company.timeZone,
    language: current.language || saved.company.language,
    dateFormat: (current.dateFormat || saved.company.dateFormat) as CompanyDisplay['dateFormat'],
    timeFormat: (current.timeFormat || saved.company.timeFormat) as CompanyDisplay['timeFormat'],
  };
  const example = formatDateTimeWith(new Date().toISOString(), displayPreferences(effective));

  const labelOf = (list: Option[], value: string) =>
    list.find((o) => o.value === value)?.label ?? value;
  /** The choices, led by "Company default (…)" showing what that is now. */
  const choices = (list: Option[], companyValue: string) => [
    { value: COMPANY, label: `Company default (${labelOf(list, companyValue)})` },
    ...list.map((o) => ({ value: o.value, label: o.label })),
  ];
  const zones = options.timeZones.map((z) => ({ value: z, label: z }));

  const save = async () => {
    if (busy) return;
    setBusy(true);
    setProblem(null);
    try {
      const { data } = await settingsApi.choosePreferences(saved.version, toDisplay(current));
      setSaved(data);
      form.setFieldsValue(toValues(data.own));
      setCurrent(toValues(data.own));
      toast.success('Preferences saved.');
      void gate.reload();
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      setProblem(
        err.kind === 'conflict'
          ? 'Your preferences were changed in another window. Reload the page and try again.'
          : err.message,
      );
    } finally {
      setBusy(false);
    }
  };

  return (
    <Form
      form={form}
      layout="vertical"
      noValidate
      disabled={busy}
      initialValues={initial}
      onValuesChange={(_, all: Values) => setCurrent({ ...initial, ...all })}
      onFinish={() => void save()}
    >
      <Typography.Paragraph type="secondary">
        Leave a choice on the company default to follow {saved.companyName}&apos;s settings, also
        when they change later.
      </Typography.Paragraph>
      {problem && (
        <Alert type="error" showIcon role="alert" title={problem} style={{ marginBottom: 16 }} />
      )}
      <Row gutter={16}>
        <Col xs={24} md={12}>
          <Form.Item label="Time zone" name="timeZone">
            <Select
              aria-label="Time zone"
              showSearch={{ optionFilterProp: 'label' }}
              options={[
                { value: COMPANY, label: `Company default (${saved.company.timeZone})` },
                ...zones,
              ]}
            />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item label="Language" name="language">
            <Select
              aria-label="Language"
              options={choices(options.languages, saved.company.language)}
            />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item label="Date format" name="dateFormat">
            <Select
              aria-label="Date format"
              options={choices(options.dateFormats, saved.company.dateFormat)}
            />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item label="Time format" name="timeFormat">
            <Select
              aria-label="Time format"
              options={choices(options.timeFormats, saved.company.timeFormat)}
            />
          </Form.Item>
        </Col>
      </Row>
      <Typography.Paragraph type="secondary">
        Now: <span className="tabular">{example}</span>
      </Typography.Paragraph>
      <Button type="primary" htmlType="submit" loading={busy} disabled={!dirty}>
        Save preferences
      </Button>
    </Form>
  );
}
