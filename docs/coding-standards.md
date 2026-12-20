# MailPilot — Engineering Standards

**Coding, error handling, logging, data, security, testing and UI rules for every MailPilot module**

| | |
|---|---|
| Version | 1.1, 2026-12-20 (file storage in MinIO; start-up check for development values) |
| Based on | HRMS `coding strands.md` v2.0 (`D:\new-hrms\HRMS-SaaS\coding strands.md`) |
| Applies to | Every backend service, the React frontend, the PostgreSQL database, background jobs, events, files and integrations |
| Status | Mandatory for all new work |
| Related | [`project_plan.md`](../project_plan.md) · [`ui-library.md`](ui-library.md) · [`reference-guide.md`](reference-guide.md) |

### How to use this document

1. **Every module follows the same rules.** Contacts, campaigns, sending, automation and reports all use the same error handling, logging, paging, security, database, testing and UI rules.
2. **HRMS is the reference.** These standards are the HRMS standards with four changes: PostgreSQL instead of MySQL, **one database**, **no tenants**, and **self-hosted file storage** (MinIO, or local disk for development) instead of cloud object storage. When HRMS code already solves a problem, copy its pattern ([`reference-guide.md`](reference-guide.md)).
3. **Decisions win over this document.** The decisions in `project_plan.md` section 2 are the source of truth. If they differ from this document, correct this document.
4. **Enforce, don't only document.** Formatting, linting, architecture rules and tests run in the build and in CI. Section 20 is the pull-request checklist.

### What changed from HRMS

| HRMS | MailPilot |
|---|---|
| MySQL 8.4, one database and one user per service | PostgreSQL 17, **one database `mailpilot`, one schema**; each service owns its own tables |
| `BINARY(16)` ids, `DATETIME(6)`, utf8mb4 | `uuid`, `timestamptz`, UTF-8 |
| `tenant_id`, `TenantAuditedEntity`, `common-tenant`, tenant guard, cross-tenant tests, §18 | Removed. One organization (`project_plan.md` D-01) |
| Module entitlement by plan (`MODULE_NOT_ENTITLED`) | Removed. Usage limits instead (step S-02) |
| S3-compatible object storage, signed URLs | Self-hosted MinIO (S3-compatible) or local disk behind `FileStorage` (common-storage), chosen by `mailpilot.storage.type` |
| Redis allowed for caching | No Redis. Local Caffeine cache only |
| Kubernetes, Helm, Argo CD, Terraform | One server with docker-compose until the deployment target is decided (Q-06) |
| `com.hrms`, `hrms-web`, `HrmsException`, `@HrmsIntegrationTest` | `com.mailpilot`, `mailpilot-web`, `MailPilotException`, `@MailPilotIntegrationTest` |
| HR examples (payroll, leave) | Email marketing examples (campaigns, contacts, sending) |

---

## Contents

0. [Technology baseline](#0-technology-baseline)
1. [Standards catalog](#1-standards-catalog)
2. [Exceptions and errors](#2-exceptions-and-errors)
3. [Logging](#3-logging)
4. [Paging, filtering and sorting](#4-paging-filtering-and-sorting)
5. [API development](#5-api-development)
6. [Database and transactions](#6-database-and-transactions)
7. [Monitoring](#7-monitoring)
8. [Performance](#8-performance)
9. [Security and privacy](#9-security-and-privacy)
10. [Code quality and architecture](#10-code-quality-and-architecture)
11. [Testing](#11-testing)
12. [Frontend](#12-frontend)
13. [Files](#13-files)
14. [Background jobs and events](#14-background-jobs-and-events)
15. [Audit and business rules](#15-audit-and-business-rules)
16. [Deployment and CI](#16-deployment-and-ci)
17. [Backup and recovery](#17-backup-and-recovery)
18. [Email sending and compliance](#18-email-sending-and-compliance)
19. [Engineering tools](#19-engineering-tools)
20. [Pull-request checklist](#20-pull-request-checklist)
21. [Definition of done and non-negotiables](#21-definition-of-done-and-non-negotiables)

---

## 0. Technology baseline

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5 services, Spring Cloud Gateway, Maven multi-module with wrapper (`backend/mvnw`) |
| Identity | identity-service on Spring Authorization Server (OAuth 2.1 / OIDC, own JWTs, PKCE) |
| Database | PostgreSQL 17, one database `mailpilot`, Flyway migrations, Hibernate 6 / JPA |
| Events | Transactional outbox in PostgreSQL, delivered between services by signed HTTP push. No message broker |
| Work queues | PostgreSQL job tables read with `FOR UPDATE SKIP LOCKED`; db-scheduler for timed work |
| Frontend | React 18 + TypeScript, Vite, Ant Design 6, react-router ([`ui-library.md`](ui-library.md)) |
| Files | Self-hosted MinIO bucket, one prefix per service (`mailpilot.storage.type=s3`); local disk for development (`mailpilot.storage.root`) |
| Runtime | Docker images; docker-compose |

Shared backend libraries (`backend/platform-libs/`) implement most rules once. Services must use them:

| Library | Provides |
|---|---|
| `common-web` | Responses, errors, paging (`ApiResponse`, `GlobalExceptionHandler`, `@QuerySpec`) |
| `common-security` | Token checks, `@RequiresPermission`, `MailPilotPrincipal`, access-denied logging |
| `common-audit` | `AuditedEntity` base class and audit events |
| `common-events` | Outbox, HTTP relay, idempotent handlers |
| `common-storage` | `FileStorage` on MinIO (S3) or local disk |
| `common-crypto` | Encryption of secrets stored in the database |
| `common-test` | `@MailPilotIntegrationTest` (Testcontainers PostgreSQL), test users and tokens, architecture rules |

---

## 1. Standards catalog

| # | Standard | Covers |
|---|---|---|
| 01 | Exceptions and errors | Central handler, standard error body, stable codes |
| 02 | Logging | Structured logs, trace ids, levels, redaction |
| 03 | Paging | Server-side paging, filtering, sorting, search |
| 04 | API | URLs, contracts, versioning, validation, docs |
| 05 | Database | Tables, migrations, indexes, constraints, transactions, concurrency |
| 06 | Monitoring | Metrics, dashboards, tracing, alerts |
| 07 | Performance | Caching, background work, load targets |
| 08 | Security and privacy | Sign-in, permissions, personal data, consent |
| 09 | Code quality | Layers, naming, static analysis |
| 10 | Testing | Unit, integration, API, end-to-end, load, security |
| 11 | Frontend | API client, UI states, forms, tables, accessibility |
| 12 | Files | Upload, download, storage on disk |
| 13 | Jobs and events | Retries, idempotency, outbox, job monitoring |
| 14 | Audit and integrity | History, soft delete, business rules |
| 15 | Deployment | Environments, CI, releases, rollback |
| 16 | Backup | Backup, restore, RPO and RTO |
| 17 | Email sending | Consent, unsubscribe, authentication, suppression |

---

## 2. Exceptions and errors

**Mandatory.** Every service uses the central handler in `common-web` (`GlobalExceptionHandler`). Controllers never build their own error responses.

### 2.1 Categories and HTTP status

Throw the matching exception from `common-web` (`Exceptions.*`) with a stable code.

| Category | Example | HTTP | Code (examples) |
|---|---|---|---|
| Field validation | Missing name, bad email | **400** | `VALIDATION_FAILED` (with `details`) |
| Malformed request | Invalid JSON, bad query | 400 | `MALFORMED_REQUEST`, `INVALID_QUERY` |
| Not signed in | Missing, invalid or expired token | 401 | `UNAUTHENTICATED`, `INVALID_TOKEN` |
| No permission | Missing permission | 403 | `PERMISSION_DENIED` |
| Not found | Contact not found, **or outside the user's `OWN` scope** | 404 | `NOT_FOUND`, `CONTACT_NOT_FOUND` |
| Conflict | Duplicate email, stale version, wrong status change | 409 | `DUPLICATE`, `VERSION_CONFLICT`, `INVALID_STATUS_TRANSITION` |
| Business rule | Send a campaign without a verified sender; usage limit reached | **422** | `SENDER_NOT_VERIFIED`, `USAGE_LIMIT_REACHED` |
| Too large | Upload over the limit | 413 | `PAYLOAD_TOO_LARGE` |
| Rate limit | Too many requests | 429 | `RATE_LIMITED` |
| External failure | Email provider or DNS lookup failed | 502 | `EXTERNAL_SERVICE_ERROR` |
| Unavailable | Database down | 503 | `SERVICE_UNAVAILABLE` |
| Timeout | Upstream timeout | 504 | `UPSTREAM_TIMEOUT` |
| Unexpected | Anything else | 500 | `INTERNAL_ERROR` |

- **Field validation is 400; business rules are 422.**
- **A record the user may not see is answered with 404, not 403**, so its existence is not revealed.
- Codes are `UPPER_SNAKE_CASE`, declared as constants, and never changed once released. The frontend maps them to fields and messages, so changing one breaks the UI.

### 2.2 Where it lives

```
backend/platform-libs/common-web/src/main/java/com/mailpilot/common/web/error/
 ├── MailPilotException.java       base: HTTP status + code + message + field details
 ├── Exceptions.java               BadRequest, PermissionDenied, NotFound, Conflict, BusinessRule
 ├── ErrorCodes.java               shared codes
 ├── ApiError.java / ApiFieldError.java / ApiErrorResponse.java
 └── GlobalExceptionHandler.java   one @RestControllerAdvice for every service
```

Rules:

1. Unhandled exceptions reach the global handler. Controllers don't catch them only to re-format.
2. Business exceptions carry stable codes.
3. Validation errors name the field (`details[].field`, nested paths such as `sender.email`).
4. Database errors become safe errors: a unique violation (PostgreSQL `23505`) becomes 409 `DUPLICATE`; a deadlock (`40P01`) or serialization failure (`40001`) is retried, then 503.
5. External calls (email providers, DNS, webhooks) have timeouts, bounded retries and a clear 502/504.
6. Never return exception messages, SQL or stack traces to clients.
7. Log unexpected exceptions once, with the stack trace, at the boundary.
8. Keep the cause (`new XException(msg, cause)`).
9. Every API returns the same error body (2.3).
10. Never swallow an exception. Handle, translate or rethrow it.

### 2.3 Error body

```json
{
  "error": {
    "code": "VALIDATION_FAILED",
    "message": "Validation failed",
    "details": [
      { "field": "sender.email", "code": "EMAIL", "message": "must be a well-formed email address" }
    ]
  },
  "traceId": "8ef9477b-1db6-4136-8cfd-981df1daf764"
}
```

- `details` only for field problems.
- `traceId` is the id in the logs and traces; the UI shows it as "Reference".
- camelCase properties. No personal data in errors.

### 2.4 Failures every service must handle

Database connection failure · rollback · duplicate insert · foreign-key violation · deadlock and lock timeout · optimistic-lock conflict · external API timeout · invalid JSON · missing fields · expired token · access outside the user's scope · missing file · unsupported file type · file too large · job failure · event delivery failure (goes to `DEAD` after retries) · concurrent update · unexpected nulls · network interruption · **email provider rejection or throttling**.

---

## 3. Logging

**Mandatory.** SLF4J with Logback. JSON output in shared environments, readable output locally. `System.out` and `printStackTrace` fail the architecture tests.

### 3.1 Levels

| Level | Use for |
|---|---|
| DEBUG | Diagnostics; off in production |
| INFO | Important successful operations (campaign sent, import finished) |
| WARN | Recoverable problems and unusual activity (account locked, retry scheduled, provider throttling) |
| ERROR | Failed operations that need attention; severe ones also raise an alert (7.6) |

### 3.2 Fields on every line (through the MDC)

```json
{
  "timestamp": "2026-12-14T10:00:00.000Z",
  "level": "ERROR",
  "service": "campaign-service",
  "logger": "com.mailpilot.campaign.campaign.application.CampaignService",
  "traceId": "8ef9477b-…",
  "correlationId": "c0a8…",
  "userId": "01a22087-…",
  "httpMethod": "PATCH",
  "path": "/api/v1/campaigns/{id}",
  "status": 409,
  "durationMs": 245,
  "errorCode": "VERSION_CONFLICT",
  "message": "Campaign update rejected: stale version"
}
```

**Never log:**
- passwords and tokens: access, ID and refresh tokens, API keys;
- links and secrets: invitation and reset links, unsubscribe and tracking tokens, provider credentials, SMTP passwords;
- **contact personal data**: email addresses, names, phone numbers, custom field values;
- email content.

Log ids (`contactId=…`, `campaignId=…`), never the address.

### 3.3 Practices

- UTC timestamps; trace and correlation ids carried across services (the HTTP relay and the outbox pass them on).
- Log API duration, and slow SQL above a threshold.
- Failed database work: log the error code and entity, not the parameters.
- Keep application, security and audit streams apart. Business audit lives in the audit trail (15), not in logs.
- Asynchronous appenders. A logging failure never breaks a business transaction.
- Mark sensitive entity fields `@Sensitive`, so they never appear in audit diffs.
- Log each exception once. Rotate and keep logs according to section 17.

### 3.4 What to log

| Operation | What to log |
|---|---|
| Sign-in | Success or failure, user id, IP, client; lockouts (never the password) |
| Contact import | Job id, file id, row counts (valid, invalid, duplicate), duration |
| Campaign send | Campaign id, recipient count, batches, duration, final status |
| Provider call failure | Provider, error code, message id; never the recipient address |
| File upload | File id, type, size, result |
| API failure | Error code; stack trace internally for 5xx only |
| Permission or role change | Old and new permissions (audit) |
| Access refused | User, method, path, permission (access log) |
| Data export | Who exported what and when (audit) |

---

## 4. Paging, filtering and sorting

**Critical.** A company can have millions of contacts and tens of millions of email events. **Never load all records into the browser.**

### 4.1 Server-side paging (`common-web`)

```
GET /api/v1/contacts?page=0&size=20&sort=createdAt,desc&filter=status:eq:SUBSCRIBED&q=acme
```

| Parameter | Meaning |
|---|---|
| `page` | 0-based page (the UI shows page 1) |
| `size` | Rows per page: default **20**, maximum **200** |
| `sort` | `field,asc|desc`; repeatable; whitelisted fields only |
| `filter` | `field:op:value`; repeatable. Ops: `eq ne gt gte lt lte like in between null`. `in` and `between` take comma-separated values |
| `q` | Free-text search over the endpoint's searchable fields |

```json
{
  "data": [ { "id": "01a220c3-…", "email": "…", "status": "SUBSCRIBED" } ],
  "meta": { "page": 0, "size": 20, "totalElements": 125000, "totalPages": 6250 },
  "traceId": "96d8eacb-…"
}
```

Each endpoint declares what it allows with `@QuerySpec(sortable = …, filterable = …, defaultSort = "createdAt,desc", searchable = true)`. Anything else gives `INVALID_QUERY`, naming the wrong field.

### 4.2 Rules

| Standard | Rule |
|---|---|
| Default page size | 20 |
| Maximum page size | 200 (UIs offer 10 / 20 / 50 / 100) |
| Default sort | Explicit and stable: add `id` when the sort field isn't unique |
| Very large or append-only data (events, activity, audit, notifications, sending logs) | Cursor paging (4.3) |
| Total count | Default for normal lists; optional where `COUNT(*)` is expensive (estimated count allowed for contacts above 1 million) |
| Filtering, sorting, search | In the database query, always |
| Export | Background job for large data (14) |

Filters combine with AND:

```
GET /api/v1/contacts?filter=status:in:SUBSCRIBED,PENDING&filter=createdAt:between:2026-01-01,2026-12-14&q=john
```

### 4.3 Cursor paging

```
GET /api/v1/campaigns/{id}/events?limit=50&cursor=eyJ0IjoiMjAyNi0xMi0xNFQwOTowMDowMFoiLCJpIjoiMDFhMi4uLiJ9
```

- The cursor is opaque: base64 of the last row's sort key.
- Sort on a stable indexed key such as `(occurred_at, id)`.
- The response returns `meta.nextCursor`.

### 4.4 Rules

1. Never fetch unbounded results, in an API or a job.
2. Never page only in React.
3. Never `SELECT *` on large tables. Select the needed columns.
4. Index commonly filtered and sorted columns, following real query patterns.
5. Filter in the database, never in Java after loading.
6. Reject page sizes above the maximum.
7. Avoid expensive `COUNT(*)` where it isn't needed.
8. Keyset paging for deep pages.
9. Records outside the user's scope never appear in totals, counts or search results.

---

## 5. API development

### 5.1 REST conventions

```
/api/v1/{area}/{resource}                 /api/v1/contacts, /api/v1/campaigns
/api/v1/{area}/{resource}/{id}
/api/v1/{area}/{resource}/{id}/{sub}      /api/v1/lists/{id}/members
POST /api/v1/{...}/{id}/actions/{verb}    /api/v1/campaigns/{id}/actions/schedule
```

- Plural nouns, kebab-case; verbs only under `/actions/`. JSON in camelCase. Ids are UUID v7 strings.
- Major version in the path (`/v1`). New optional fields are compatible; a breaking change is `/v2`, run alongside v1 for a while.

| Operation | Method | Success |
|---|---|---|
| Create | POST | 201 + body |
| List | GET | 200 + `data[]` + `meta` |
| Get | GET | 200 |
| Partial update | PATCH (send `version`) | 200 |
| Full replace (rare) | PUT | 200 |
| Delete (usually soft) | DELETE | 204 |
| Action / status change | POST `/actions/{verb}` | 200, or 202 when it runs in the background |

### 5.2 Response body

```json
{ "data": { "id": "01a220c3-f510-7523-9f06-dba9534598b5", "name": "Spring sale", "version": 1 }, "traceId": "…" }
```

Lists add `meta` (4.1). Errors follow 2.3. Use `ApiResponse.of(...)` and `ApiResponse.page(...)`; never build responses by hand.

### 5.3 Rules

- Correct status codes (2.1).
- Validate every body, path and query parameter (Bean Validation on request records, with messages a user can act on).
- **DTOs only.** Request and response records, never JPA entities. Accept only the fields the operation allows.
- **Optimistic locking.** Editable resources return `version`; PATCH sends it back; a stale version gives 409 `VERSION_CONFLICT`.
- **Idempotency.** Retry-sensitive POSTs (send campaign, start import, API contact create) accept an `Idempotency-Key` header and return the original result on a retry.
- Request size limits, timeouts on outgoing calls, rate limits at the gateway.
- Document every endpoint with springdoc OpenAPI (`@Tag`, `@Operation(summary = "… (module.md §n)")`).
- Return only what the screen needs.
- An id is never proof of access. Always check permission and scope.
- **Internal endpoints** (`/internal/**`) are never routed by the gateway. They are authenticated by service signatures, not user tokens.
- **Public endpoints** (tracking pixel, click redirect, unsubscribe, form submit, provider webhooks) are listed explicitly in the gateway, rate-limited, and verified by signed tokens or provider signatures.

### 5.4 API security

Authenticate every protected endpoint (the gateway and every service validate the JWT), and:
- check permissions with `@RequiresPermission`;
- apply the `OWN` scope (records the user created) where the permission is scoped;
- validate uploads; parameterized queries only (no SQL injection); no mass assignment; no IDOR;
- rate limits, a CORS allowlist, HTTPS only, and security headers (set by the gateway).

---

## 6. Database and transactions

PostgreSQL 17, **one database `mailpilot`, one schema**. Each service **owns** its tables: no service reads or writes another service's tables. It uses that service's API or events instead. An ArchUnit rule and review enforce this.

### 6.1 Table structure

| Column | Purpose |
|---|---|
| `id uuid` | UUID v7 primary key, made in the application |
| `created_at timestamptz`, `created_by uuid` | Creation time (UTC) and actor |
| `updated_at timestamptz`, `updated_by uuid` | Last change and actor |
| `version bigint` | Optimistic locking |
| `deleted_at timestamptz` | Soft delete, where the record's lifecycle needs it |

Entities extend `AuditedEntity`, which fills these columns.

**Table names** are singular snake_case. Because all services share one schema:
- **Infrastructure tables that every service has carry the service name as a prefix**: `identity_outbox_event`, `identity_processed_event`, `flyway_history_identity`, `campaign_scheduled_task`. The shared libraries take the prefix from `mailpilot.service-prefix`.
- Business tables use plain names (`contact`, `campaign`) and must be unique across services; a clash is solved by renaming before the migration is merged.
- Every table and its owning service is listed in `docs/database.md`.

### 6.2 Rules

1. Every table has a primary key. UTF-8 encoding.
2. Every schema change is a Flyway migration `V<n>__<what>.sql`. Each service has its own history table (`flyway_history_<service>`) and its own migration folder. Never edit a released migration; never change production by hand. Hibernate runs with `ddl-auto: validate`.
3. Foreign keys only between a service's own tables. Across services, store the id only.
4. Index commonly filtered and sorted columns. Composite indexes follow real queries. No duplicate indexes.
5. Constraints for integrity: `NOT NULL`, `UNIQUE`, `CHECK` for codes. Case-insensitive unique email: `UNIQUE (lower(email))`. Use partial indexes (`WHERE deleted_at IS NULL`) for soft-deleted tables.
6. No N+1 queries: fetch joins, batch fetching or projections.
7. HikariCP pool, sized per service. The total across services must stay under PostgreSQL `max_connections`.
8. Types:
   - money: `numeric(19,4)` plus a currency code, never float;
   - timestamps: `timestamptz` (UTC);
   - calendar dates: `date`;
   - codes: `varchar` with a `CHECK`;
   - flexible structures (segment rules, builder designs, event payloads): `jsonb`, with a version field inside.
9. Passwords and secrets only as hashes or encrypted values (`common-crypto`).
10. No cascading deletes on business data. Soft-delete important records.
11. Large append-only tables (email events, sending logs, activity, audit) are **partitioned by month** from their first migration.
12. Transactions for multi-step work.

### 6.3 Transactions

- `@Transactional` on application services only. Read-only methods use `@Transactional(readOnly = true)`.
- Events are written to the outbox **inside** the same transaction: a committed change always has its event, a rolled-back one never does.
- Side effects that can't be undone (sending email, calling a webhook) run **after commit**, from a job or the outbox.

Example, a campaign send:

```
resolve recipients → freeze them in send_message rows (batches of 1,000, one transaction each)
for each batch claimed with FOR UPDATE SKIP LOCKED:
    BEGIN
      check suppression again → render → hand to provider → store provider message id + status
    COMMIT   (on failure: mark the rows for retry with back-off; never resend a row already accepted)
record progress so the send can resume after a restart
```

Long work (imports, sends, exports) runs in **controlled, resumable batches**, never one transaction for the whole run.

### 6.4 Concurrency

- Optimistic locking (`version`) for user edits.
- `SELECT … FOR UPDATE` where needed; `FOR UPDATE SKIP LOCKED` for job tables.
- PostgreSQL advisory locks for "only one instance does this" work.
- Bounded retry on deadlocks and serialization failures.
- Unique constraints against duplicates; idempotency keys; no double submit in the UI.
- Default isolation (READ COMMITTED) unless a reason is written down.

Example: two users must never send the same campaign twice. The status change `SCHEDULED → PROCESSING` checks the current status and `version`; the second attempt gets 409.

---

## 7. Monitoring

**Mandatory in production.** Logs say what happened; monitoring says when something goes wrong.

### 7.1 Application

Every service exposes Actuator `health` (liveness and readiness), `info` and `prometheus`. Monitor:
- request count, error rate (4xx and 5xx separately) and latency (p50, p95, p99) per endpoint;
- JVM memory, GC, threads, CPU; availability.

### 7.2 Database

Active connections and pool exhaustion, slow queries (`pg_stat_statements`, `log_min_duration_statement`), deadlocks, lock waits, long transactions, table and index bloat, disk usage, autovacuum health.

### 7.3 Jobs, events and sending

- Jobs pending, running, completed, failed and retried, with durations; stuck jobs.
- Outbox backlog: PENDING count and oldest age per handler; any `DEAD` event.
- **Sending:** messages queued, sent per minute, provider errors, bounce rate, complaint rate, throttling.

### 7.4 Server

CPU, memory, **disk of the database and of `storage/`**, container restarts, certificate expiry, backup status.

### 7.5 Tools

OpenTelemetry (Java agent and browser SDK), Prometheus, Grafana, Grafana Loki (logs), Grafana Tempo (traces), Sentry (errors). Introduced step by step; Actuator and structured logs from step F-01.

### 7.6 Starting alert thresholds

| Metric | Alert when |
|---|---|
| API 5xx | Above 2% for 5 minutes |
| API latency | p95 above 1 s for 10 minutes |
| DB pool | Above 80% used |
| CPU / memory | Above 85% for 10 minutes |
| Disk (database or `storage/`) | Above 80% |
| Outbox backlog | Oldest PENDING event older than 5 minutes |
| DEAD events | Any |
| Sending stalled | A campaign in SENDING with no progress for 10 minutes |
| Complaint rate | Above 0.1% on a campaign (Gmail/Yahoo limit is 0.3%) |
| Hard bounce rate | Above 2% on a campaign |
| Backup | Any failed backup |

### 7.7 Tracing

Every request is traceable through one `traceId` (W3C `traceparent`): browser → gateway → service → PostgreSQL, and through the outbox to other services.

---

## 8. Performance

### 8.1 API

- Avoid needless calls; small payloads.
- Virtual threads for I/O-bound work.
- Connect and read timeouts on every outgoing call.
- `EXPLAIN ANALYZE` on every new list or report query.
- Rate limits per user and per API key.

### 8.2 Caching

- **No Redis.** Local Caffeine caches only, for reference data: permission catalog, settings, custom field definitions, verified senders.
- Short expiry (minutes) plus invalidation by event when the data changes.
- Never cache contact personal data.

### 8.3 Background processing

| Operation | Approach |
|---|---|
| Contact import (up to millions of rows) | Background job, streaming parse, batches, progress, error report |
| Large export | Background job, then a download link |
| Campaign send | Job tables, batches, throttled per provider (6.3) |
| Segment counts on large data | Computed in SQL, cached with a short expiry |
| Reports | Summary tables updated by jobs; never scan raw events for a dashboard |
| Platform emails (invitations, resets) | After commit, through the notification service |

Idempotent jobs, bounded retries with exponential back-off, a `DEAD` state and status tracking (14).

### 8.4 Load testing

k6 scenarios before release: 1 million contacts; import of 500,000 rows; campaign of 1 million recipients; 200 tracking hits per second; 50 concurrent users. These are test targets (`project_plan.md` Q-07), not promised capacity.

---

## 9. Security and privacy

MailPilot holds contact personal data, consent records and the company's sending reputation.

### 9.1 Authentication (identity-service)

- BCrypt via a delegating encoder (can move to Argon2id later).
- Password policy: 12–72 characters, not the user's name or email, not a common password.
- Access tokens last 15 minutes. Browser apps use authorization code + PKCE; tokens stay in memory.
- 5 failures lock the account for 15 minutes. Unknown email and wrong password give the same answer.
- One-time links (invitation, reset) are single use, expire, and only their hash is stored.
- Sessions in PostgreSQL; ended on sign-out; secure, http-only cookies.
- MFA (TOTP) and Google/Microsoft sign-in come in steps X-05 and X-06.

### 9.2 Authorization

- Roles plus user-level GRANT/DENY, with permissions `module.submodule.action` (catalog in `docs/permission-catalog.md`), checked on the server for every request.
- Scopes `ALL` and `OWN`.
- Hiding a button is never the security control.

### 9.3 Data security

- HTTPS everywhere; database and backups encrypted at rest (disk encryption on the server).
- Provider credentials, SMTP passwords, DKIM private keys and API key secrets encrypted with `common-crypto`.
- Files only on the server disk, outside the web root, served by the API (13).
- Secrets come from environment variables or a secrets file outside git, never from code or images.
- The `local-dev-…` secrets, development `MASTER_KEY`, default first-admin password and account-link logging in `application.yml` are for local development only. With `MAILPILOT_ENVIRONMENT` set to anything but `local`, every service refuses to start while one of them is still in use (`DevelopmentDefaultsGuard`, common-web).
- Mask secrets in the UI (show the last 4 characters).

### 9.4 Personal data and consent (GDPR, India DPDP Act 2023, CAN-SPAM)

- Contact data is personal data. Collect only what campaigns need, and record each contact's source and consent (how, when, which form or import).
- Support access, correction and erasure requests: erasing a contact removes its personal data but keeps a hashed suppression entry, so it is never emailed again.
- Unsubscribe and consent choices are honoured at once (18).
- Never use real contact data in development or tests without anonymizing it.

### 9.5 Security testing

Test for:
- SQL injection, XSS (especially in email HTML, templates and landing pages), CSRF;
- broken access control and IDOR, including direct file access;
- mass assignment, JWT misuse (algorithm, issuer, expiry);
- brute-force sign-in and rate-limit bypass;
- **open redirects in click tracking**, forged unsubscribe and tracking links, server-side request forgery in webhooks and image URLs.

Baselines: OWASP ASVS and the OWASP API Security Top 10.

---

## 10. Code quality and architecture

### 10.1 Backend service structure

Copy identity-service when creating a service.

```
backend/services/<name>-service/
 ├── pom.xml
 └── src/main/java/com/mailpilot/<name>/
      ├── <Name>ServiceApplication.java
      └── <context>/                    e.g. contact/, list/, group/, segment/
           ├── api/             REST controllers, request records
           ├── application/     use-case services (@Transactional), views, ports, @ConfigurationProperties
           ├── domain/          entities, value objects, repositories, pure business rules
           └── infrastructure/  adapters: security config, event handlers, provider clients
    src/main/resources/  application.yml · db/migration/<service>/V<n>__*.sql · templates/ (identity only)
    src/test/java/       unit · integration · ArchitectureTest
```

Layer rules (ArchUnit; a violation fails the build):
- `api` → `application` → `domain`; `api` never uses `domain` directly.
- `infrastructure` is used only by Spring.
- Constructor injection only.
- No `System.out`, no `java.util.logging`.
- No service touches another service's tables.

### 10.2 Frontend structure

```
frontend/src/
 ├── app/          providers, theme, router, shell (layout + navigation)
 ├── shared/       api/ (one client), auth/, ui/ (PageHeader, states, …), hooks/
 ├── features/<module>/   api.ts (types + calls), pages, dialogs, logic, tests
 ├── pages/        app pages (home, sign-in, not found)
 └── test/         setup and helpers
```

Details in [`ui-library.md`](ui-library.md).

### 10.3 Naming

| Item | Convention | Example |
|---|---|---|
| Java packages | lower case, by context | `com.mailpilot.audience.contact.application` |
| Java classes | PascalCase; `XxxService`, `XxxController`, `XxxRepository` | `ContactService` |
| Methods and fields | camelCase | `importContacts`, `defaultSender` |
| Constants and error codes | UPPER_SNAKE_CASE | `SENDER_NOT_VERIFIED` |
| REST paths | plural, kebab-case | `/api/v1/sending-domains` |
| JSON fields | camelCase | `totalElements` |
| Tables and columns | snake_case, singular tables | `contact_list.member_count` |
| Migrations | `V<n>__<what>.sql` | `V3__contact_import.sql` |
| Events | `<service>.<aggregate>.<event>.v<n>` | `audience.contact.unsubscribed.v1` |
| Permissions | `<module>.<submodule>.<action>` | `audience.contact.view` |
| React components | PascalCase file and name | `CampaignDetailPage.tsx` |
| TS functions and hooks | camelCase; hooks start with `use` | `useApiQuery` |
| Tests | `*Test.java`, `*IntegrationTest.java`, `*.test.ts(x)`, `*.spec.ts` (Playwright) | `ContactApiIntegrationTest` |

### 10.4 Quality rules

1. Automatic formatting: Spotless (Palantir Java Format) for Java, Prettier for TS/CSS.
2. Meaningful names; no abbreviations.
3. Small methods with one reason to change.
4. No duplicate code; shared concerns go into `platform-libs` or `frontend/src/shared`.
5. SOLID where it helps; no speculative abstraction.
6. No business logic in controllers; no queries in business rules.
7. Constructor injection; `@ConfigurationProperties` records; every external value `${ENV:default}`.
8. Strict types: records and enums in Java, TypeScript `strict`. No `any` without a comment.
9. Comments explain **why** for important rules; code says what.
10. No unused code, imports or commented-out blocks.
11. No circular dependencies.
12. Secrets outside git (`.env`, keys and `.tools/` are ignored).
13. Checkstyle, ArchUnit, ESLint and TypeScript must pass.
14. Every change reviewed against section 20.
15. Never suppress an exception or a lint rule without a written reason.

---

## 11. Testing

### 11.1 Types

| Type | Checks | Where |
|---|---|---|
| Unit | Rules and pure logic | JUnit 5 / Vitest |
| Integration | Database, repositories, transactions, events on **real PostgreSQL** | `@MailPilotIntegrationTest` (Testcontainers) |
| API | Requests, responses, status and error codes, permissions | MockMvc |
| Architecture | Layers, table ownership, banned APIs | ArchUnit |
| Component | Screens with a fake backend | Vitest + Testing Library |
| End-to-end | Whole workflows in a real browser | Playwright |
| Email | Rendered HTML, headers, unsubscribe links | Integration tests against Mailpit |
| Security | Sign-in, permissions, OWASP issues | Tests + OWASP ZAP |
| Load | Latency, throughput, limits | k6 |
| Devices | Desktop, tablet, 390 px phone | Playwright |
| Accessibility | Keyboard, screen reader, contrast (WCAG 2.1 AA) | axe + manual checks |

### 11.2 Tools

JUnit 5, AssertJ, Spring Boot Test / MockMvc, Testcontainers (PostgreSQL, Mailpit), ArchUnit; Vitest, Testing Library, Playwright; k6; OWASP ZAP, Dependabot.

### 11.3 Every API is tested for

1. Valid request.
2. Invalid request.
3. Missing required fields.
4. Wrong types and formats.
5. Not signed in (401).
6. Missing permission (403), and the refusal appears in the access log.
7. **Outside the user's `OWN` scope (404, nothing leaks).**
8. Duplicates (409).
9. Not found.
10. Database failure.
11. Concurrent update (409 on a stale version).
12. Large data and page-size limits.
13. Empty results.
14. Boundary values.
15. Unexpected exceptions mapped to 500 with no internal detail.

**Every screen** also checks: loading, empty and error states; validation messages; server errors on the right field; no double submit; permission-based actions; phone layout; dark mode.

### 11.4 Coverage

| Area | Target |
|---|---|
| Critical business logic (recipient resolution, suppression, consent, sending) | 90%+ |
| Backend overall | 80%+ |
| Critical API workflows | 100% have integration tests |
| Authorization paths | 100% of defined scenarios |

Coverage alone proves nothing. Test real scenarios with meaningful assertions.

---

## 12. Frontend

Full guide: [`ui-library.md`](ui-library.md).

### 12.1 API

- **One API client** (`src/shared/api/client.ts`) for every call: token, expired-session handling, timeouts, cancellation, typed `ApiError` (kind, code, field details, traceId), network failures.
- 401, 403, 404, 409, 422, 429 and 5xx handled separately.
- Each module keeps its types and calls in `features/<module>/api.ts`.
- Tokens in memory, never in localStorage.

### 12.2 States

Every data screen has: loading skeletons; an empty state with a next action; an error state with **retry** and the trace reference; success messages; export progress. **A loader never runs forever.**

### 12.3 Forms

- Validation rules mirror the backend, from one shared module per feature.
- Field-level messages; server errors mapped to the exact field.
- No double submit; unsaved-changes warning; clear and reset.
- Ant Design `Form` with `noValidate`.

### 12.4 Tables

Server-side paging, filtering, sorting and search; numbered pagination, rows per page, jump to page and "x–y of N"; state in the URL; debounced search; column chooser; fewer columns on phones; empty and loading states; export; permission-based row actions.

### 12.5 UI system and accessibility

- **Ant Design 6** for every component, with the shared theme (light and dark), page header, states and status tags. No hand-made tables, dialogs or pagination.
- WCAG 2.1 AA: labelled inputs, keyboard access, visible focus, enough contrast, status never shown by colour alone.
- Text kept ready for translation; dates, numbers and times formatted for the user's locale and time zone.

### 12.6 Performance

Lazy-load module routes; split large bundles (the email builder, automation builder and charts load only on their pages); avoid needless re-renders; virtualize very large lists; debounce search; cancel outdated requests; never keep contact data in browser storage.

---

## 13. Files

Uploads (images, import files) and generated files (exports, reports) live in the **self-hosted MinIO bucket** (each service under its own prefix), or on local disk in development. The layout below is the same in both.

### 13.1 Storage layout

```
${mailpilot.storage.root}/
 ├── media/{yyyy}/{mm}/{uuid}.{ext}        email and landing page images (public)
 ├── imports/{yyyy}/{mm}/{uuid}            uploaded contact files (private, deleted after 30 days)
 ├── exports/{yyyy}/{mm}/{uuid}            exports and reports (private, deleted after 7 days)
 └── tmp/                                  work files, cleaned daily
```

- Only `common-storage` (`FileStorage`) reads and writes these paths. No other code builds file paths.
- File names are generated ids, never the user's file name (kept as metadata only).
- The folder is outside the web root and owned by the application user.

### 13.2 Upload

1. Check the extension **and** the real content type (magic bytes).
2. Size limits per file type (413 when exceeded). Images: 5 MB. Imports: 100 MB.
3. Block executables, scripts and SVG with scripts; re-encode images.
4. Check the permission for the target feature.
5. Record metadata and audit history (who, when, size, type).

### 13.3 Download

- **Private files** (imports, exports, reports): only through an API that checks permission, streamed with the right `Content-Type` and `Content-Disposition`. Exports of contact data are audited.
- **Public files** (images inside emails and landing pages) must keep working for months after sending, so they are served from `/media/{uuid}.{ext}` with unguessable ids and no expiry. Only images may be public.
- Prevent path traversal: ids are validated as UUIDs before any path is built.

### 13.4 Large files

Never read a whole large file into memory: stream uploads to disk, parse imports row by row, stream downloads.

---

## 14. Background jobs and events

### 14.1 Jobs

| Job | Approach |
|---|---|
| Contact import / export | Job table, streaming, batches, progress, error file |
| Campaign send | `send_job` / `send_message` tables, `SKIP LOCKED` workers, throttled (6.3) |
| Scheduled campaigns, automation waits, scheduled reports | db-scheduler |
| Tracking and provider events | Stored first, processed by workers in batches |
| Analytics summaries | Scheduled jobs updating summary tables |
| Clean-up (files, old sessions, retention) | Scheduled jobs |

### 14.2 Rules for every job

- A unique job id, a status, and progress for long jobs.
- Retries with **exponential back-off** and a maximum number of attempts.
- **Idempotent**: running again never processes twice (never sends an email twice).
- Timeouts, failure logging and a `DEAD` state.
- Safe cancellation; duplicate-run prevention (advisory lock or a unique row per scope and period); worker health monitoring.

Lifecycle:

```
PENDING → PROCESSING → COMPLETED
              │
              └─ failure → RETRY (bounded, back-off) → … → DEAD → manual check
```

### 14.3 Events

- Publish domain events through the **transactional outbox**: `EventPublisher.publish(type, subject, data)` inside the business transaction.
- Type `<service>.<aggregate>.<event>.v<n>`. Adding fields is compatible; a breaking change is a new `.v2`.
- **Handlers are idempotent**: delivered at least once, effect exactly once through the `processed_event` table. Write handlers as "ensure", never blind inserts.
- **Between services:** a signed HTTP push to `/internal/events` (HMAC, timestamp window). Each subscriber has its own outbox handler with retries and a `DEAD` state.
- `DEAD` events are monitored (7.3) and can be re-queued after a fix.
- Events carry ids, not personal data, unless the consumer truly needs it.

---

## 15. Audit and business rules

### 15.1 Audit history (`common-audit`)

Record: who (user or service), what, which record, when; old and new values where useful (`@Sensitive` fields recorded as changed without values); trace id; source (UI, API, integration, job).

Audit events go through the outbox to the audit store in platform-service (append-only, partitioned by month). Audit records can't be changed or deleted.

Always audited: sign-in and sign-out, user, role and permission changes, campaign create/update/delete/send/schedule/cancel, contact create/update/delete/import/export, list and group changes, suppression changes, sending domain and provider changes, API key create and revoke, settings changes.

### 15.2 Integrity

- Unique and foreign-key constraints; **business rules checked on the backend**.
- One contact per email address (case-insensitive).
- Soft-delete important records (campaigns, templates, lists, groups); never hard-delete them.
- A campaign's frozen recipient set and its sending log are never changed after sending.

### 15.3 Business rule examples

| Area | Rule (checked in the domain or application layer, 422) |
|---|---|
| Contacts | A suppressed or unsubscribed contact can't be set back to SUBSCRIBED without new consent |
| Campaigns | Status changes only along allowed transitions (Draft → Scheduled → Processing → Sending → Sent, with Paused, Cancelled and Failed) |
| Campaigns | Can't leave Draft without a verified sender, a subject, content and at least one eligible recipient |
| Sending | A suppressed contact is never sent marketing email, even if it was eligible when the campaign was scheduled |
| Lists and groups | Deleting a list or group never deletes its contacts |
| Segments | A segment used by a scheduled campaign or an active automation can't be deleted |
| Automation | An active workflow can't be edited; pause it first |
| Roles | The last active Super Admin can't be disabled or lose the role |
| Domains | Sending from a domain requires SPF and DKIM to pass |

---

## 16. Deployment and CI

### 16.1 Environments

```
Local (developer, docker-compose) → Test → Production
```

Each environment has its own database, credentials, storage folder and secrets. Never use real contact data outside production without anonymizing it.

### 16.2 CI (GitHub Actions)

```
push / pull request
 → format check (Spotless, Prettier) → lint and static analysis (Checkstyle, ArchUnit, ESLint, tsc)
 → unit + integration + component tests → dependency and secret scan (Dependabot, gitleaks, Trivy)
 → build images tagged with the commit → deploy to Test → end-to-end tests → manual approval
 → Production → health checks and smoke tests
```

### 16.3 Rules

- One Docker image per service, built once and promoted unchanged.
- Configuration through environment variables; secrets from a protected file or the server's secret store.
- Flyway migrations run before the new version takes traffic, and stay **backward compatible** with the previous release (expand, then contract), so rollback is possible.
- Liveness and readiness checks on Actuator health.
- Keep a deployment history; check critical APIs after each release.

---

## 17. Backup and recovery

| Standard | Requirement |
|---|---|
| Database | Nightly `pg_basebackup` plus continuous WAL archiving (point-in-time recovery) |
| Files | Nightly copy of `storage/` (media, imports, exports) to another disk or machine |
| Encryption | All backups encrypted |
| Retention | 30 days of backups; logs 90 days; audit as long as policy requires |
| Restore test | At least every quarter, written down |
| Objectives | RPO ≤ 15 minutes, RTO ≤ 4 hours (to confirm with the deployment target) |
| Monitoring | Alert on any failed backup |
| Access | Restricted and audited |

---

## 18. Email sending and compliance

This section replaces HRMS's multi-tenant section. It applies to every feature that sends email.

1. **Consent first.** Marketing email goes only to `SUBSCRIBED` contacts who are not suppressed. Recipients are checked when the campaign resolves them **and again** just before each message is sent.
2. **Unsubscribe in every marketing email:** a visible link, plus `List-Unsubscribe` and `List-Unsubscribe-Post: List-Unsubscribe=One-Click` headers. An unsubscribe takes effect at once.
3. **Sender authentication.** Sending is allowed only from domains where SPF and DKIM pass; DMARC is checked and shown. A sender address must belong to a verified domain.
4. **Company postal address** in every marketing email footer (CAN-SPAM), taken from company settings.
5. **Bounces and complaints** suppress the address automatically: hard bounces at once, soft bounces after repeated failures, complaints at once.
6. **Throttling.** Respect each provider's rate limits; back off on throttling errors; never retry a message the provider has accepted.
7. **Tracking links** only redirect to URLs that were in the email (signed link ids), so they can't be used as open redirects.
8. **Test emails** go only to addresses typed by the user and are labelled as tests; they never change campaign statistics.
9. **Local development** sends only to Mailpit. Production provider credentials never appear in development configuration.
10. **Personalization** is sandboxed (Liquid with strict variables and HTML escaping); missing values use the fallback, never print template code.

---

## 19. Engineering tools

| Area | Tool |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Cloud Gateway |
| Build | Maven (wrapper) |
| Identity | Spring Authorization Server (OAuth 2.1 / OIDC, JWT, PKCE) |
| Database | PostgreSQL 17, Flyway, Hibernate 6 (JPA), JdbcClient |
| Sessions, rate limits, jobs | Spring Session JDBC, Bucket4j (PostgreSQL), db-scheduler |
| Validation | Jakarta Bean Validation |
| API docs | springdoc-openapi |
| Mapping | Java records; MapStruct where useful |
| Email | Jakarta Mail (SMTP), AWS SDK (SES), dnsjava, Liqp, MJML |
| Frontend | React 18, TypeScript, Vite, Ant Design 6, react-router |
| Backend tests | JUnit 5, AssertJ, MockMvc, Testcontainers, ArchUnit |
| Frontend tests | Vitest, Testing Library, Playwright |
| Load tests | k6 |
| Formatting and linting | Spotless (Palantir), Checkstyle; Prettier, ESLint, TypeScript strict |
| Coverage | JaCoCo |
| Security scanning | OWASP ZAP, Dependabot, gitleaks, Trivy |
| Logging, metrics, tracing | SLF4J + Logback, Micrometer + Prometheus / Grafana, OpenTelemetry + Tempo, Loki, Sentry |
| CI and runtime | GitHub Actions, Docker, docker-compose |
| Local email | Mailpit |

---

## 20. Pull-request checklist

**1. Errors**
- [ ] Central handler; correct status codes; stable error codes
- [ ] No raw exception or SQL detail exposed; rollbacks correct; external calls have timeouts

**2. Logging**
- [ ] Structured logs with traceId and user id via MDC
- [ ] Correct levels; **no contact personal data, tokens or secrets in logs**; each exception logged once

**3. API and paging**
- [ ] `data/meta/traceId` and the error body; camelCase; correct URLs
- [ ] Lists paged on the server with size limits, whitelisted sort and filter, stable sort
- [ ] Request validated; permission checked; OpenAPI documented

**4. Database**
- [ ] Flyway migration (backward compatible); indexes for new queries; constraints
- [ ] No N+1; transactions on application services; optimistic locking on editable data
- [ ] Events through the outbox inside the transaction; no access to other services' tables

**5. Security and privacy**
- [ ] Authentication and `@RequiresPermission`; `OWN` scope applied where it should be
- [ ] Input validated; files checked; secrets encrypted; no secrets in code
- [ ] Consent and suppression respected (section 18) if the change touches sending

**6. Performance**
- [ ] No unbounded loads or needless calls; large work in background jobs
- [ ] Timeouts set; tested with realistic volumes

**7. Testing**
- [ ] Unit, integration and API tests with the 11.3 scenarios
- [ ] UI component tests and Playwright end-to-end tests; loading, empty and error states checked
- [ ] Format, lint, ArchUnit, Checkstyle and type checks pass

**8. Frontend (if UI changed)**
- [ ] Ant Design and the shared theme; server-side tables; forms with field errors and no double submit
- [ ] Accessible; phone layout and dark mode checked

**9. Monitoring and deployment**
- [ ] Metrics and health exposed; jobs and outbox monitored
- [ ] Configuration through environment variables; rollback possible

---

## 21. Definition of done and non-negotiables

### 21.1 Where the standards live

```
docs/coding-standards.md        this document (rules)
docs/ui-library.md              Ant Design usage and screen patterns
docs/reference-guide.md         how to use the HRMS reference project
docs/permission-catalog.md      every permission (from step F-03)
docs/database.md                tables and their owning service (from step F-01)
project_plan.md                 decisions, build order, status
backend/config/checkstyle/      enforced Java style
.github/workflows/ci.yml        enforced pipeline
```

### 21.2 Definition of done (every step)

1. The `module.md` features of the step work as described in `project_plan.md`.
2. Backend: `mvnw verify` green (tests, ArchUnit, Checkstyle, Spotless).
3. Frontend: tests, type check, lint, format and build green, no console warnings.
4. Every new function checked end to end in a real browser (Playwright): desktop, phone, dark mode.
5. Docs updated (permission catalog, database tables, OpenAPI, plan status).
6. The section 20 checklist is complete.

### 21.3 Non-negotiables

1. Every API uses the central error handling and the standard error body.
2. Every API uses the standard response body.
3. Every list API pages on the server with enforced limits.
4. Every endpoint checks permissions on the server.
5. Every critical operation has audit history.
6. Every service has structured logs, metrics and health checks.
7. Every database change is a reviewed, backward-compatible migration, protected by constraints.
8. Every long task runs as an idempotent background job.
9. Every module has unit, integration and end-to-end tests.
10. **No marketing email ever reaches an unsubscribed, bounced, complained or suppressed address.**
11. Contact personal data is never logged, exposed or stored unprotected.
12. Every screen has loading, empty and error states, and works on phone and desktop.
