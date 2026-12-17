import { Button, Empty, Flex, Skeleton, Timeline, Typography } from 'antd';
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/client';
import { formatDateTime } from '@/shared/ui/format';
import { ErrorState } from '@/shared/ui/states';
import type { ActivityItem, ActivityPage } from './api';

/** A timeline of a contact or list, newest first, with "Show older". */
export function ActivityTimeline({
  load,
  describe,
  version,
  note,
}: {
  /** Reads one page; `before` is the last id of the previous page. */
  load: (before?: string, signal?: AbortSignal) => Promise<{ data: ActivityPage }>;
  describe: (a: ActivityItem) => string;
  /** Changes when the subject changed, so the timeline reloads. */
  version: number;
  note?: ReactNode;
}) {
  const [items, setItems] = useState<ActivityItem[] | null>(null);
  const [next, setNext] = useState<string | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [more, setMore] = useState(false);

  const first = useCallback(
    (signal?: AbortSignal) => {
      setError(null);
      load(undefined, signal)
        .then((r) => {
          setItems(r.data.items);
          setNext(r.data.nextBefore);
        })
        .catch((err: unknown) => {
          if (signal?.aborted) return;
          setError(err instanceof ApiError ? err : new ApiError('server', 'Unexpected error.'));
        });
    },
    [load],
  );

  useEffect(() => {
    const controller = new AbortController();
    first(controller.signal);
    return () => controller.abort();
  }, [first, version]);

  const older = async () => {
    if (!next) return;
    setMore(true);
    try {
      const r = await load(next);
      setItems((current) => [...(current ?? []), ...r.data.items]);
      setNext(r.data.nextBefore);
    } catch (err) {
      setError(err instanceof ApiError ? err : new ApiError('server', 'Unexpected error.'));
    } finally {
      setMore(false);
    }
  };

  if (error && !items) return <ErrorState error={error} onRetry={() => first()} />;
  if (!items) return <Skeleton active paragraph={{ rows: 4 }} />;
  if (!items.length) return <Empty description="Nothing has happened yet." />;
  return (
    <>
      {note && <Typography.Paragraph type="secondary">{note}</Typography.Paragraph>}
      <Timeline
        items={items.map((a) => ({
          key: a.id,
          content: (
            <Flex vertical>
              <Typography.Text>{describe(a)}</Typography.Text>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {formatDateTime(a.occurredAt)} · {a.actorName}
              </Typography.Text>
            </Flex>
          ),
        }))}
      />
      {next && (
        <Button onClick={() => void older()} loading={more}>
          Show older
        </Button>
      )}
    </>
  );
}
