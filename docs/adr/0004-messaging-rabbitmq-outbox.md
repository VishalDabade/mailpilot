# 0004 — RabbitMQ with a transactional outbox

Status: Accepted (working default)

## Context
Sending and tracking produce large event volumes and need work queues, delayed retries and dead
letters. Events must never be lost or published for changes that rolled back.

## Decision
- Services write events to `outbox_event` in the same transaction as the change
  (`OutboxEventPublisher`, `common-events`).
- `OutboxRelay` claims batches with `FOR UPDATE SKIP LOCKED`, publishes to the `mp.events` topic
  exchange (routing key = event type) with persistent messages and publisher confirms
  (`common-messaging`), and retries failures with exponential backoff.
- Consumers are at-least-once and idempotent: `IdempotentConsumer` records
  `processed_event (consumer, event_id)` in the handler's transaction.
- Envelope: `eventId, type, version, occurredAt, aggregateType, aggregateId, tenantId,
  workspaceId, actor, traceId, payload`. Payloads carry ids; changes are additive.
- Kafka is evaluated only if event volume requires it.

## Consequences
- No ordering guarantee across events; consumers must not depend on order.
- Until a broker is connected, events wait in the outbox (messaging is off by default).
