import { useState } from 'react';
import { Alert, App, Button, Card, List, Popconfirm, Spin, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { useApiQuery } from '@/shared/api/useApiQuery';
import { sessionsApi, type SignedInSession } from './api';
import { deviceName } from './deviceName';

/** Module 1.9: where the user is signed in; they can sign out any other browser. */
export function SessionsCard() {
  const { message } = App.useApp();
  const { data, error, isLoading, reload } = useApiQuery('my-sessions', (s) => sessionsApi.list(s));
  const [busy, setBusy] = useState<string>();

  const run = async (key: string, action: () => Promise<unknown>, done: string) => {
    setBusy(key);
    try {
      await action();
      message.success(done);
      reload();
    } catch (e) {
      message.error(e instanceof Error ? e.message : 'Something went wrong. Try again.');
    } finally {
      setBusy(undefined);
    }
  };

  const others = (data ?? []).filter((s) => !s.current).length;

  return (
    <Card
      title="Where you're signed in"
      extra={
        others > 0 && (
          <Popconfirm
            title="Sign out everywhere else?"
            description="All other browsers will need to sign in again."
            okText="Sign out"
            onConfirm={() => run('others', () => sessionsApi.endOthers(), 'Signed out of other browsers')}
          >
            <Button loading={busy === 'others'}>Sign out all others</Button>
          </Popconfirm>
        )
      }
    >
      {isLoading && <Spin aria-label="Loading your sessions" />}
      {!isLoading && error && (
        <Alert
          type="error"
          showIcon
          title="Your sessions could not be loaded"
          description={`${error.message}${error.traceId ? ` (trace id ${error.traceId})` : ''}`}
          action={<Button onClick={reload}>Try again</Button>}
        />
      )}
      {!isLoading && data && (
        <List<SignedInSession>
          dataSource={data}
          locale={{ emptyText: 'No active sessions.' }}
          renderItem={(s) => (
            <List.Item
              actions={
                s.current
                  ? []
                  : [
                      <Button
                        key="end"
                        size="small"
                        loading={busy === s.id}
                        onClick={() => run(s.id, () => sessionsApi.end(s.id), 'Signed out of that browser')}
                      >
                        Sign out
                      </Button>,
                    ]
              }
            >
              <List.Item.Meta
                title={
                  <>
                    {deviceName(s.userAgent)} {s.current && <Tag color="green">This browser</Tag>}
                  </>
                }
                description={
                  <Typography.Text type="secondary">
                    {s.ip ?? 'Unknown address'} · signed in {dayjs(s.signedInAt).format('D MMM YYYY, HH:mm')} · last
                    active {dayjs(s.lastSeenAt).format('D MMM YYYY, HH:mm')}
                  </Typography.Text>
                }
              />
            </List.Item>
          )}
        />
      )}
    </Card>
  );
}
