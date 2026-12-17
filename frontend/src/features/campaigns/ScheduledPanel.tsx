/** A scheduled campaign (D-06): when it goes, with Reschedule and Unschedule. */
import { ClockCircleOutlined, EditOutlined, RollbackOutlined } from '@ant-design/icons';
import {
  Alert,
  Button,
  DatePicker,
  Flex,
  Modal,
  Select,
  Space,
  TimePicker,
  Typography,
} from 'antd';
import dayjs from 'dayjs';
import { useState } from 'react';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { campaignsApi, timeZones, type Campaign } from './campaignApi';
import { describeInZone, instantToZoned, zonedToInstant } from './sendTime';

function RescheduleDialog({
  c,
  onDone,
  onClose,
}: {
  c: Campaign;
  onDone: (next: Campaign) => void;
  onClose: () => void;
}) {
  const zones = timeZones();
  const start =
    c.scheduledAt && c.timeZone
      ? instantToZoned(c.scheduledAt, c.timeZone)
      : { date: dayjs().add(1, 'day').format('YYYY-MM-DD'), time: '09:00' };
  const [date, setDate] = useState(start.date);
  const [time, setTime] = useState(start.time);
  const [zone, setZone] = useState(c.timeZone ?? zones[0]!);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const save = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = await campaignsApi.reschedule(
        c.id,
        c.version,
        zonedToInstant(date, time, zone),
        zone,
      );
      onDone(r.data);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'The new time could not be saved.');
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      title={`Reschedule ${c.name}`}
      okText="Reschedule"
      okButtonProps={{ loading: busy }}
      onOk={() => void save()}
      onCancel={onClose}
      mask={{ closable: false }}
      width={520}
    >
      {error && (
        <Alert type="error" showIcon role="alert" title={error} style={{ marginBottom: 12 }} />
      )}
      <Flex gap={12} wrap>
        <div>
          <label
            htmlFor="reschedule-date"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Date
          </label>
          <DatePicker
            id="reschedule-date"
            allowClear={false}
            value={dayjs(date)}
            disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
            onChange={(d) => d && setDate(d.format('YYYY-MM-DD'))}
          />
        </div>
        <div>
          <label
            htmlFor="reschedule-time"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Time
          </label>
          <TimePicker
            id="reschedule-time"
            allowClear={false}
            format="HH:mm"
            minuteStep={5}
            value={dayjs(`2000-01-01T${time}`)}
            onChange={(t) => t && setTime(t.format('HH:mm'))}
          />
        </div>
        <div style={{ flex: 1, minWidth: 200 }}>
          <label
            htmlFor="reschedule-zone"
            style={{ display: 'block', marginBottom: 6, fontWeight: 500 }}
          >
            Time zone
          </label>
          <Select<string>
            id="reschedule-zone"
            showSearch
            style={{ width: '100%' }}
            value={zone}
            onChange={setZone}
            options={zones.map((z) => ({ value: z, label: z }))}
          />
        </div>
      </Flex>
    </Modal>
  );
}

export function ScheduledPanel({
  c,
  canChange,
  onChanged,
}: {
  c: Campaign;
  canChange: boolean;
  onChanged: (next: Campaign) => void;
}) {
  const toast = useToast();
  const [rescheduling, setRescheduling] = useState(false);
  const [busy, setBusy] = useState(false);
  const when = c.scheduledAt && c.timeZone ? describeInZone(c.scheduledAt, c.timeZone) : '';

  const unschedule = async () => {
    setBusy(true);
    try {
      const r = await campaignsApi.unschedule(c.id, c.version);
      onChanged(r.data);
      toast.success(`${c.name} is a draft again.`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'It could not be unscheduled.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Alert
      type="info"
      icon={<ClockCircleOutlined />}
      showIcon
      style={{ marginBottom: 16 }}
      title={`Scheduled for ${when}`}
      description={
        <Flex vertical gap={8}>
          <Typography.Text>
            It goes out by itself then. To change it, unschedule it first: it becomes a draft again.
          </Typography.Text>
          {canChange && (
            <Space wrap>
              <Button icon={<EditOutlined />} onClick={() => setRescheduling(true)}>
                Reschedule
              </Button>
              <Button icon={<RollbackOutlined />} loading={busy} onClick={() => void unschedule()}>
                Unschedule
              </Button>
            </Space>
          )}
          {rescheduling && (
            <RescheduleDialog
              c={c}
              onClose={() => setRescheduling(false)}
              onDone={(next) => {
                setRescheduling(false);
                onChanged(next);
                toast.success(`${c.name} is rescheduled.`);
              }}
            />
          )}
        </Flex>
      }
    />
  );
}
