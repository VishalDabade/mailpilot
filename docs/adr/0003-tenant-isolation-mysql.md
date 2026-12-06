# 0003 — Tenant isolation: shared schema, Hibernate @TenantId, SQL tenant guard

Status: Accepted (working default)

## Context
MySQL has no row-level security. A missed tenant filter would leak another company's contacts.

## Decision
- Every tenant-owned table has `tenant_id BINARY(16)` first in its keys; entities extend
  `TenantAuditedEntity` (`@TenantId`), so Hibernate filters reads and fills inserts.
- The tenant comes only from the validated token (`IdentityConsistencyFilter` → `TenantContext`);
  without a tenant, reads match nothing and inserts fail.
- The SQL tenant guard (`common-tenant`) rejects any statement on a tenant table without a
  `tenant_id` predicate, both for Hibernate (StatementInspector) and hand-written JDBC. Hibernate's
  own by-id entity UPDATE/DELETE are exempt on the Hibernate path only.
- Cross-tenant platform jobs use `SqlTenantGuard.platformScope(reason)`, which is logged.

## Consequences
- The guard is lexical: it catches a forgotten filter, not every join mistake. Cross-tenant tests
  on every endpoint remain mandatory.
- Event consumers must bind the event's tenant before opening a transaction (done by
  `IdempotentConsumer`).
