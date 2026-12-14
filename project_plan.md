# MailPilot — Project Plan

| Item | Value |
|---|---|
| Product | MailPilot: email marketing application for **one organization** (no tenants) |
| Scope source | [`module.md`](module.md): 29 feature sections, 3 workflows, 15 functional rules |
| Auth and access reference | HRMS project at `D:\new-hrms\HRMS-SaaS` (`docs/architecture/login-flow.md`, `permission-catalog.md`), with its tenant parts removed |
| Engineering standards and UI library | HRMS `coding strands.md` and HRMS frontend (Ant Design 6), adapted: PostgreSQL, one database, no tenants, local file storage (section 5) |
| Code to reuse | HRMS first; branch `archive/phase1-full` (earlier MailPilot Phase 1, MySQL + multi-tenant: patterns only) |
| Version | 2.1, 2026-12-14 |
| Status | Proposed for approval |

Version 2.0 replaces plan v1.6 completely. The earlier plan was multi-tenant, used MySQL, Redis and RabbitMQ, and followed a 40-module scope; none of those still apply.

---

## Contents

1. [How this plan works](#1-how-this-plan-works)
2. [Decisions in force](#2-decisions-in-force)
3. [Technology stack](#3-technology-stack)
4. [Architecture](#4-architecture)
5. [Engineering standards](#5-engineering-standards)
6. [Domain model decisions](#6-domain-model-decisions)
7. [Scope map: every module.md section to a step](#7-scope-map)
8. [Build order](#8-build-order)
9. [Step 1 in detail: sign-in and access control](#9-step-1-in-detail-sign-in-and-access-control)
10. [Permission catalog and default roles](#10-permission-catalog-and-default-roles)
11. [Completion gate for every step](#11-completion-gate-for-every-step)
12. [Functional rules and where they are enforced](#12-functional-rules-and-where-they-are-enforced)
13. [Changed or removed scope](#13-changed-or-removed-scope)
14. [Open decisions](#14-open-decisions)
15. [Risks](#15-risks)
16. [Current status and next step](#16-current-status-and-next-step)
17. [Change log](#17-change-log)

---

## 1. How this plan works

1. **One step at a time.** Section 8 lists every step in build order. A step starts only when the steps it depends on are Done.
2. **Done means proven.** A step is Done only when it passes the gate in section 11. Unfinished work is marked Partial, with what is missing.
3. **Nothing is skipped silently.** Every section of `module.md` is mapped to a step in section 7. Anything changed or dropped is listed in section 13.
4. **Reuse before rewrite.** Before building a step, check `archive/phase1-full` and the HRMS reference for working code and adapt it.
5. **Status legend:** ✅ Done · 🟡 Partial · ▶ Next · ⏳ Pending · 🔒 Blocked by an outside decision.

## 2. Decisions in force

| Id | Topic | Decision |
|---|---|---|
| D-01 | Tenancy | **No tenants.** One organization per installation. No `tenant_id` columns, tenant guard, tenant header or tenant claim. One user type. |
| D-02 | Database | **PostgreSQL 17** is the only data store. **One database `mailpilot`, one schema (`public`)** shared by all services. Each service owns its own tables (no foreign keys or joins across services; other services' records are referenced by id only) and keeps its own Flyway history table (`flyway_history_<service>`). This differs from HRMS, which has one database per service. |
| D-03 | No Redis | Sessions in PostgreSQL (Spring Session JDBC); rate limits with Bucket4j on PostgreSQL; locks with PostgreSQL advisory locks. |
| D-04 | No RabbitMQ | Events between services: transactional **outbox table + HTTP delivery** (HRMS pattern). Work queues (sending, imports, automation): PostgreSQL job tables read with `FOR UPDATE SKIP LOCKED`. |
| D-05 | No S3 / cloud storage | Files on **local server disk** under `mailpilot.storage.root`, behind a `FileStorage` interface. Files are served only through the API (permission-checked) or as signed public URLs for email images. |
| D-06 | Identity | Own **Spring Authorization Server**: authorization code + PKCE, server-rendered sign-in page, RS256 JWT access tokens (15 min) kept in memory, silent renewal. Same flow as HRMS. |
| D-07 | Access control | Role-based plus user-level permissions. Permission codes `module.submodule.action`. Effective permissions = role grants + user GRANTs − user DENYs − INACTIVE permissions. Scope `ALL` or `OWN`. |
| D-08 | MFA | Not built now; added and switched on before release (step X-06). |
| D-09 | Accounts | **Assumption: invite only.** The first Super Admin is created at install; everyone else is invited. (Q-01) |
| D-10 | Workspaces | **Assumption: none.** Contacts, lists, groups and segments organize the data. (Q-02) |
| D-11 | Billing | **Assumption: dropped.** Replaced by admin-set usage limits. (Q-03) |
| D-12 | Email builder | GrapesJS + MJML plugin; MJML compiled to HTML on the server. |
| D-13 | Personalization | Liquid templates (Liqp), strict variables, fallbacks, auto-escaping. |
| D-14 | Email provider | Provider interface. **SMTP first** (works with any provider, Mailpit locally), **Amazon SES** second. |
| D-15 | AI | Provider-neutral `AiGateway` interface; provider chosen when step X-02 starts. |
| D-16 | UI library | **Ant Design 6** with the HRMS frontend setup: shared theme, `Providers`, shared UI pieces (`PageHeader`, loading/empty/error states, status tags) and one API client, all copied from HRMS. No hand-made tables, dialogs, forms or pagination. |
| D-17 | Standards | HRMS `coding strands.md` applies, adapted in [`docs/coding-standards.md`](docs/coding-standards.md): MySQL → PostgreSQL, one database, tenant rules removed, local file storage instead of object storage. UI rules in [`docs/ui-library.md`](docs/ui-library.md); how to reuse HRMS code in [`docs/reference-guide.md`](docs/reference-guide.md). Where HRMS code already does something, copy its pattern instead of inventing a new one. |
| D-18 | Versions | Same versions as HRMS so its code can be copied unchanged: Java 21, Spring Boot 3.5, React 18, Vite 6, antd 6.7. Upgrading is a separate, later decision (risk in section 15). |

## 3. Technology stack

| Layer | Choice |
|---|---|
| Frontend (as HRMS) | React 18.3, TypeScript 5.8 (strict), Vite 6, **Ant Design 6.7 + @ant-design/icons 6**, react-router-dom 6.30, dayjs; HRMS's own API client and `useApiQuery` hook; PKCE sign-in code from HRMS `shared/auth` (no extra OIDC library) |
| Frontend quality (as HRMS) | ESLint 9, Prettier, Vitest, Testing Library, jsdom, Playwright |
| Builders (not in HRMS; needed for MailPilot) | GrapesJS + MJML (emails), GrapesJS web preset (landing pages), React Flow (automation), dnd-kit (forms) |
| Charts (not in HRMS) | Apache ECharts |
| Backend (as HRMS) | Java 21, Spring Boot 3.5, Spring Cloud Gateway, Spring Security, Spring Authorization Server, Thymeleaf (sign-in pages only), Maven multi-module with wrapper |
| Backend quality (as HRMS) | Spotless (Palantir Java Format), Checkstyle, ArchUnit |
| Data access | Spring Data JPA / Hibernate 6 for screens (`ddl-auto: validate`); JdbcClient for imports, segment resolution, recipient resolution and reports |
| Database | PostgreSQL 17, one database, Flyway |
| Sessions | Spring Session JDBC |
| Rate limits | Bucket4j (PostgreSQL backend) |
| Background jobs | db-scheduler (PostgreSQL), job tables with `SKIP LOCKED` |
| Files | Local disk (`FileStorage` interface) |
| Import / export | FastExcel, Apache Commons CSV |
| Email | Jakarta Mail (SMTP), AWS SDK (SES), dnsjava (SPF/DKIM/DMARC checks), Mailpit locally |
| Reports | OpenPDF / OpenHTMLtoPDF |
| API docs | springdoc-openapi |
| Tests | JUnit 5, Testcontainers (PostgreSQL), ArchUnit, Vitest, Testing Library, Playwright, k6 (load) |
| Observability | Micrometer, OpenTelemetry, Prometheus, Grafana, JSON logs with trace ids |
| Delivery | Docker, docker-compose locally; CI on GitHub Actions (build, tests, gitleaks, Trivy, Dependabot) |

## 4. Architecture

### 4.1 Services

| Service | Port | Owns (module.md sections) |
|---|---|---|
| gateway | 9080 | Routing, JWT validation, header hygiene, rate limits, API-key exchange (19) |
| identity-service | 9081 | 2 Authentication, 21 Team & roles, permission catalog, sign-in and access logs |
| platform-service | 9082 | 3 Company settings, 22 Settings, 23 Notifications, 24 Audit logs, 25 System admin, usage limits |
| audience-service | 9083 | 4 Contacts, 5 Lists, 6 Groups, 7 Segments, 18 Suppression, 14 Forms, 28 Preference center |
| content-service | 9084 | 9 Email builder, 10 Templates, media library, 15 Landing pages, MJML rendering |
| campaign-service | 9085 | 8 Campaigns, 27 A/B testing, recipient resolution |
| delivery-service | 9086 | 11 Sending, 12 Tracking and events, 17 Deliverability and domains |
| automation-service | 9087 | 13 Marketing automation |
| analytics-service | 9088 | 1 Dashboard, 16 Analytics & reporting, 29 Global search |
| integration-service | 9089 | 19 Integrations, webhooks, 26 AI assistant |

Services are added only when their first step starts. Step 1 needs only gateway and identity-service; platform-service comes with step F-04.

### 4.2 How the pieces talk

```
Browser (React :5173)
   │  sign-in redirect (PKCE)            ┌──────────────────────┐
   ├────────────────────────────────────►│ identity-service     │
   │                                     │ sign-in page, tokens │
   │  /api/** + Bearer token             └──────────────────────┘
   ▼
gateway :9080 ── validates JWT, strips client X-* headers, sets X-User-Id, rate limits
   │
   ▼
services ── validate JWT again, @RequiresPermission, write data + outbox row in one transaction
   │
   └── outbox relay ── HTTP POST (signed) ──► consuming services (idempotent, processed_event table)

PostgreSQL 17: one database "mailpilot", one schema; each service owns its tables and its Flyway history table
Local disk:   storage/ (media, imports, exports, reports)
```

### 4.3 Work queues without a broker

| Queue | Table | Worker |
|---|---|---|
| Email sending | `send_job`, `send_message` (delivery) | Pollers claim batches with `FOR UPDATE SKIP LOCKED`, respect provider rate limits |
| Contact import / export | `import_job`, `export_job` (audience) | Single job runner, progress stored per job |
| Scheduled campaigns, automation delays, scheduled reports | db-scheduler tables | Runs once across all instances |
| Domain events | `outbox_event` per service | Relay with retry and back-off; `processed_event` stops duplicates |

## 5. Engineering standards

MailPilot follows the HRMS standards (`D:\new-hrms\HRMS-SaaS\coding strands.md`). The full rules are in [`docs/coding-standards.md`](docs/coding-standards.md), the UI guide in [`docs/ui-library.md`](docs/ui-library.md), and the HRMS reuse guide in [`docs/reference-guide.md`](docs/reference-guide.md). This section is a summary; the changes from HRMS are:

| HRMS standard | MailPilot version |
|---|---|
| MySQL 8.4, one database and one user per service | PostgreSQL 17, one database, one schema, one application user |
| `BINARY(16)` ids, `DATETIME(6)`, utf8mb4 | `uuid` (UUID v7 made in the application), `timestamptz` in UTC, UTF-8 |
| `tenant_id` on tables, `TenantAuditedEntity`, common-tenant, §18 multi-tenant rules, cross-tenant tests | Removed (D-01). Entities extend `AuditedEntity` |
| S3-compatible object storage | Local disk through `FileStorage` (common-storage) |
| Kubernetes, Helm, Argo CD | One server with docker-compose until Q-06 is decided |
| HRMS names (`com.hrms`, `hrms-web`, `@HrmsIntegrationTest`) | `com.mailpilot`, `mailpilot-web`, `@MailPilotIntegrationTest` |

### 5.1 Backend (HRMS §10.1, §6)

- **Service shape:** `com.mailpilot.<service>.<context>/api → application → domain`, plus `infrastructure` for adapters. ArchUnit fails the build if `api` uses `domain` directly or a layer is skipped. Constructor injection only; settings through `@ConfigurationProperties` records and `${ENV:default}`.
- **Shared libraries (`backend/platform-libs`):** common-web (responses, errors, paging), common-security (token checks, `@RequiresPermission`), common-audit (base entities, audit trail), common-events (outbox, HTTP relay), common-storage (local files), common-crypto (encrypted secrets), common-test (test kit, architecture rules). Services use them; they never re-implement them.
- **Tables:** every table has `id`, `created_at`, `created_by`, `updated_at`, `updated_by`, `version`; `deleted_at` where records are soft-deleted. Singular snake_case names. Codes are `varchar` with a `CHECK` constraint. Foreign keys only between a service's own tables.
- **Migrations:** Flyway `V<n>__<what>.sql`, never edited after release; Hibernate `ddl-auto: validate`.
- **Transactions:** `@Transactional` on application services only; events written to the outbox in the same transaction; emails and external calls only after commit; long work in resumable batches.
- **Concurrency:** optimistic locking (`version`, 409 on a stale edit), `SKIP LOCKED` for job tables, unique constraints against duplicates, idempotency keys.

### 5.2 API contract (HRMS ADR 0004, §2, §4, §5)

- URLs `/api/v1/<area>/<plural-kebab-case>`, JSON in camelCase.
- Success: `{ "data": …, "meta": { "page", "size", "totalElements", "totalPages" }, "traceId": … }`.
- Error: `{ "error": { "code", "message", "details": [ { "field", "code", "message" } ] }, "traceId": … }`, from one `GlobalExceptionHandler`. Codes include `VALIDATION_FAILED`, `UNAUTHENTICATED`, `PERMISSION_DENIED`, `NOT_FOUND`, `CONFLICT`, `BUSINESS_RULE`, `INVALID_QUERY`. Errors never contain personal data.
- Lists: `page` (0-based), `size` (default 20, max 200), `sort=field,asc|desc`, `filter=field:op:value` (ops `eq ne gt gte lt lte like in between null`), `q` for search. Each endpoint declares allowed fields with `@QuerySpec`; anything else gives `INVALID_QUERY`. Stable sort with an `id` tie-breaker. Cursor paging for events, audit, activity and notifications.

### 5.3 Frontend (HRMS §10.2, §12, frontend UI standard)

- **Layout:** `src/app` (providers, theme, router, shell) · `src/shared` (`api/` one client, `auth/`, `ui/`, `hooks/`) · `src/features/<module>` (`api.ts`, pages, dialogs, tests) · `src/pages` · `src/test`.
- **Ant Design 6 only**, with the shared theme (light and dark) copied from HRMS.
- **Tables:** paging, filtering, sorting and search done on the server; numbered pagination, rows per page, jump to page, "x–y of N"; state kept in the URL; debounced search; column chooser; permission-based row actions.
- **Screens:** loading skeletons, empty state with a next action, error state with retry and the trace reference. A loader never runs forever.
- **Forms:** antd `Form` with `noValidate`; field-level errors, with server errors mapped to the right field; no double submit; unsaved-changes warning.
- **Client:** handles 401, 403, 404, 409, 422, 429 and 5xx separately; tokens kept in memory only.
- **Accessibility and devices:** WCAG 2.1 AA; works on desktop and a 390 px phone; dark mode.

### 5.4 Testing (HRMS §11)

Every API is tested for: valid request, invalid request, missing fields, wrong types and formats, 401, 403, duplicate (409), not found, database failure, concurrent update (409), large data and paging limits, empty results, boundary values, and unexpected errors mapped to 500 without internal detail. (HRMS's cross-tenant case is dropped.)

Coverage targets: critical business logic 90%+, backend overall 80%+, 100% of critical API workflows and of authorization paths.

Every function is also tested in a real browser with Playwright, on desktop, phone and dark mode, before the step is reported Done.

### 5.5 Other HRMS sections that apply unchanged

Logging (§3: structured, trace ids, no secrets or personal data), monitoring (§7), performance (§8), security and privacy (§9 without tenant parts), files (§13: type and size checks, served only through permission-checked APIs), background jobs and events (§14: retries, idempotency, monitoring), audit and data integrity (§15), backup (§17), the pull-request checklist (§20) and the definition of done (§21).

## 6. Domain model decisions

| Concept | Meaning |
|---|---|
| Contact | One recipient, unique by email. Has a **status**: `SUBSCRIBED`, `UNSUBSCRIBED`, `PENDING` (double opt-in not confirmed), `BOUNCED`, `COMPLAINED`, `SUPPRESSED`. Only `SUBSCRIBED` contacts receive marketing email. |
| Custom field | Admin-defined attribute (text, number, date, boolean, choice). |
| Tag | Free label on a contact; used by automation (add/remove tag) and segments. |
| List | Subscription-style audience. Contacts join through import, forms or opt-in; consent is recorded per list. |
| Group | Internal label set chosen by the team (name, category, colour, status). No consent meaning of its own. |
| Segment | Rule-based set of contacts. **Dynamic**: evaluated when used. **Static**: snapshot saved at a point in time. |
| Suppression | Email address that must never receive marketing email (global), with reason and date. Checked at send time, regardless of lists or groups. |
| Campaign recipients | Lists + groups + segments included, minus lists/groups/segments/contacts excluded → duplicates removed → non-`SUBSCRIBED` and suppressed contacts removed → frozen as the campaign's recipient set at send time. |

## 7. Scope map

Every `module.md` section and the steps that build it (step ids in section 8).

| § | Section | Steps |
|---|---|---|
| 1 | Dashboard | T-04 |
| 2 | Authentication & account management | F-02 (core), X-05 (Google/Microsoft login, device management, suspicious login detection, account deletion and recovery), X-06 (two-factor) |
| 3 | Organization / workspace | F-04 (becomes company settings, D-10) |
| 4 | Contact management | A-01 (contacts, attributes, fields, tags, status), A-03 (import/export), A-07 (activity) |
| 5 | Lists | A-04 |
| 6 | Groups | A-05 (management), D-03 (group-based sending), T-03 (group analytics) |
| 7 | Segmentation | A-06 (attribute, date, location, custom field), T-04 (engagement and activity conditions) |
| 8 | Campaign management | D-03, D-05, D-06 |
| 9 | Email builder | C-02 |
| 10 | Template management | C-03 |
| 11 | Sending infrastructure | D-02 (providers), D-04 (queue, batching, throttling, retries, logs), S-03 (reputation, dedicated IP, warm-up) |
| 12 | Tracking & events | T-01 (delivery, bounce, complaint, deferred, blocked, failed), T-02 (opens, clicks, device, browser, location), I-02 (event webhooks) |
| 13 | Marketing automation | AU-01, AU-02, AU-03 |
| 14 | Signup forms | G-01 |
| 15 | Landing pages | G-03 |
| 16 | Analytics & reporting | T-03 (campaign, contact, group), AU-03 (automation), X-04 (scheduled reports, PDF, comparison) |
| 17 | Deliverability & domains | D-01 (domains, SPF/DKIM/DMARC, senders), S-03 (monitoring, blacklist, alerts, health report) |
| 18 | Suppression & unsubscribe | A-02 (lists, manual, bulk), D-04 (unsubscribe link, one-click header), T-01 (automatic from bounces/complaints), G-02 (confirmation page, resubscribe) |
| 19 | Integrations & API | I-01 … I-05 |
| 20 | Billing & subscription | Replaced by S-02 usage limits (D-11) |
| 21 | Team & role management | F-03 |
| 22 | Settings & preferences | F-04 (profile, company, language, time zone, date format), D-01 (sender defaults), T-02 (tracking preferences), S-01 (data retention) |
| 23 | Notifications | F-06 (framework, in-app, email), events added by each later step |
| 24 | Audit logs | F-05 (store, search, export), entries added by each step |
| 25 | Super admin | S-01 (becomes System admin, D-01) |
| 26 | AI assistant | X-02 |
| 27 | A/B testing | X-01 |
| 28 | Preference center | G-02 |
| 29 | Global search | X-03 |
| 30 | First-time setup workflow | Gate of T-05 (steps 2–3 become company settings) |
| 31 | Campaign sending workflow | Gate of T-05 |
| 32 | Contact acquisition workflow | Gate of G-04 (1–7), AU-04 (8) |
| 33 | Global functional rules | Section 12 |

## 8. Build order

### Phase 1 — Foundation and access

| Step | What | Depends on | Status |
|---|---|---|---|
| F-01 | Project skeleton, copied from HRMS and adapted (section 5): Maven parent with wrapper, Spotless and Checkstyle; platform-libs (common-web, common-security, common-audit, common-events with outbox + HTTP relay, common-storage on local disk, common-crypto, common-test); gateway; docker-compose with PostgreSQL 17 (one database `mailpilot`) and Mailpit; frontend shell from HRMS (Ant Design 6 theme, providers, shared UI, API client) with the module.md sidebar; CI. Follow `docs/reference-guide.md` section 2 | — | ▶ |
| F-02 | Accounts and sign-in: seeded Super Admin, invitation, sign-in/sign-out, lockout, forgot/reset/change password, sessions (list, revoke), sign-in history | F-01 | ⏳ |
| F-03 | Access control: permission catalog (with status), roles, role-permission matrix, user GRANT/DENY overrides, `ALL`/`OWN` scopes, enforcement in gateway, services and frontend, 401/403 handling, access log, Team & Roles screens | F-02 | ⏳ |
| F-04 | Company settings and preferences: company profile and logo, address, website, industry, time zone, language, date format; user profile | F-03 | ⏳ |
| F-05 | Audit log: services publish `AuditableAction` events; stored, searchable, filterable, exportable | F-03 | ⏳ |
| F-06 | Notifications framework: in-app (read/unread) and email notifications, per-user preferences | F-04 | ⏳ |

### Phase 2 — Audience

| Step | What | Depends on | Status |
|---|---|---|---|
| A-01 | Contacts: create/view/edit/delete, standard attributes, custom fields, tags, status, search/filter/sort, bulk select/update/delete | F-03 | ⏳ |
| A-02 | Suppression: global list, manual and bulk import, reasons, history; contact status kept in step | A-01 | ⏳ |
| A-03 | Import (CSV/Excel, field mapping, duplicate and invalid detection, preview, history, failed-row report) and export (CSV/Excel, filtered, selected, custom fields) | A-01, A-02 | ⏳ |
| A-04 | Lists: create/edit/delete, members, bulk add/remove, move, counts, activity, import into list, export | A-03 | ⏳ |
| A-05 | Groups: create/edit/delete/duplicate, category, colour, status, members, add from lists, move, bulk assign, counts, activity, export | A-03 | ⏳ |
| A-06 | Segments: static and dynamic, AND/OR/nested conditions on attributes, custom fields, dates, location, list/group/tag membership; preview and count | A-04, A-05 | ⏳ |
| A-07 | Contact activity timeline (created, updated, list/group changes; email events added in T-01/T-02) | A-01 | ⏳ |

### Phase 3 — Content

| Step | What | Depends on | Status |
|---|---|---|---|
| C-01 | Media library on local disk: upload, list, resize, alt text, public signed URLs for email images | F-03 | ⏳ |
| C-02 | Email builder: GrapesJS + MJML, all blocks, styling, columns, responsive preview, personalization variables with fallbacks, conditional content, custom HTML, undo/redo, reusable sections, auto-save, validation | C-01 | ⏳ |
| C-03 | Templates: create/edit/delete/duplicate, categories, search, preview, starter templates (blank, promotional, newsletter, welcome, transactional), shared and favorite | C-02 | ⏳ |

### Phase 4 — Sending

| Step | What | Depends on | Status |
|---|---|---|---|
| D-01 | Sending domains (SPF, DKIM, DMARC checks, setup instructions, status) and sender identities (verification); default sender and reply-to | F-04 | ⏳ |
| D-02 | Email providers: SMTP and Amazon SES adapters, encrypted credentials, connection test | D-01 | ⏳ |
| D-03 | Campaigns: create/duplicate/delete/archive, sender, subject, preview text, recipients from lists, groups and segments with exclusions, recipient count and preview, duplicate and suppression removal | A-06, C-03, D-01 | ⏳ |
| D-04 | Sending engine: job tables, batching, throttling, rate limits, priorities, retries, failure handling, sending logs, sending limits; unsubscribe link and `List-Unsubscribe` one-click headers | D-02, D-03 | ⏳ |
| D-05 | Testing: test email, desktop/mobile preview, subject and sender checks, link validation, missing images, spam-content checks | D-04 | ⏳ |
| D-06 | Scheduling and control: send now, schedule with time zone, reschedule, cancel, pause, all eight statuses | D-04 | ⏳ |

### Phase 5 — Tracking and analytics (MVP complete)

| Step | What | Depends on | Status |
|---|---|---|---|
| T-01 | Delivery events from providers (SES notifications, SMTP bounces): delivered, hard/soft bounce, complaint, deferred, blocked, failed; automatic suppression | D-04 | ⏳ |
| T-02 | Open pixel and click redirect on a tracking host; device, browser and location where available; tracking preferences | D-04 | ⏳ |
| T-03 | Analytics: campaign, contact and group reports with summary tables; date and campaign filters; CSV export | T-01, T-02 | ⏳ |
| T-04 | Dashboard (section 1) and engagement conditions in segments | T-03 | ⏳ |
| T-05 | **MVP gate:** first-time setup (section 30) and campaign sending (section 31) work end to end on a real provider | T-04, D-05, D-06 | ⏳ |

### Phase 6 — Growth

| Step | What | Depends on | Status |
|---|---|---|---|
| G-01 | Signup forms: builder, fields, validation, bot protection, consent, single/double opt-in, success message or redirect, embed code, hosted URL, submissions, analytics, connect to lists and groups | T-05 | ⏳ |
| G-02 | Preference center and unsubscribe pages: categories, frequency, update details, unsubscribe from all, confirmation, history, resubscribe with consent | G-01 | ⏳ |
| G-03 | Landing pages: builder, sections, form integration, custom URL and domain, SEO, publish/unpublish, analytics, conversions | G-01 | ⏳ |
| G-04 | Gate: contact acquisition workflow (section 32, steps 1–7) | G-02, G-03 | ⏳ |

### Phase 7 — Automation

| Step | What | Depends on | Status |
|---|---|---|---|
| AU-01 | Workflow engine and visual builder: triggers, actions, conditions, delays; save, activate, pause, stop, duplicate | T-05 | ⏳ |
| AU-02 | All triggers (contact, list, group, attribute, form, open, click, date, custom event, purchase via integration) and actions (send email, list/group/tag changes, update contact, wait, webhook, notify team) | AU-01, G-01 | ⏳ |
| AU-03 | Monitoring and analytics: active/paused workflows, execution history, contact journey, failed steps, errors, performance | AU-02 | ⏳ |
| AU-04 | Gate: welcome automation runs from a form submission (section 32, step 8) | AU-03 | ⏳ |

### Phase 8 — Integrations and API

| Step | What | Depends on | Status |
|---|---|---|---|
| I-01 | API keys (create, revoke), public REST API for contacts, lists, groups, campaigns, templates, automations and events; API docs; rate limits; usage and error logs | AU-04 | ⏳ |
| I-02 | Outgoing webhooks: configuration, signed delivery, retries, delivery history | I-01 | ⏳ |
| I-03 | Zapier and Make apps | I-02 | ⏳ |
| I-04 | WordPress, Shopify, WooCommerce | I-02 | ⏳ |
| I-05 | Salesforce, HubSpot, Google Analytics (UTM tagging) | I-02 | ⏳ |

### Phase 9 — System administration and operations

| Step | What | Depends on | Status |
|---|---|---|---|
| S-01 | System admin: provider and sending-server management, global sending limits, queue and job monitoring, system and error logs, announcements, feature flags, maintenance mode, data retention | D-04 | ⏳ |
| S-02 | Usage limits and alerts (contacts, emails per day/month, automations), checked before restricted operations | S-01 | ⏳ |
| S-03 | Deliverability monitoring: domain/IP reputation, spam and bounce rates, blacklist checks, alerts, health report; dedicated IP and warm-up where the provider supports them | T-01 | ⏳ |

### Phase 10 — Advanced features and release

| Step | What | Depends on | Status |
|---|---|---|---|
| X-01 | A/B testing: subject, sender, content, CTA, design; split, duration, winner metric, automatic/manual winner, reports | T-05 | ⏳ |
| X-02 | AI assistant: subject lines, content, rewrite, grammar, CTA, preview text, tone, translation, ideas, insights, send-time and segment suggestions | T-05 | 🔒 Q-04 |
| X-03 | Global search across all records, filters, history, recent records | T-05 | ⏳ |
| X-04 | Reporting extras: campaign comparison, PDF export, scheduled reports | T-03 | ⏳ |
| X-05 | Account extras: Google and Microsoft sign-in, device management, suspicious sign-in detection, account deletion and recovery | F-03 | ⏳ |
| X-06 | Two-factor authentication (TOTP), switched on | F-03 | ⏳ |
| X-07 | Release hardening: load tests (k6), backup and restore runbook, security review, production deployment guide | all | ⏳ |

## 9. Step 1 in detail: sign-in and access control

Step 1 means F-01 + F-02 + F-03. It follows the HRMS approach (`login-flow.md`) without the tenant parts.

### 9.1 Sign-in flow

1. The React app shows a "Sign in" page with one button and starts the authorization code + PKCE flow.
2. identity-service shows the Thymeleaf sign-in page (email + password, CSRF-protected).
3. Checks in order: account exists → not disabled → not locked → BCrypt password match. Unknown email and wrong password give the same message.
4. 5 wrong passwords lock the account for 15 minutes. Every attempt is written to `sign_in_event`.
5. The app exchanges the code for a 15-minute RS256 access token and an ID token, kept in memory only. Renewal is silent (`prompt=none`).
6. Token claims: `sub` (user id), `name`, `email`, `roles`, `perms`, `perm_scopes`. They are rebuilt on every renewal, so a disabled user or a changed role takes effect within 15 minutes.
7. Sign-out ends the server session (OIDC logout) and clears the app's memory.

### 9.2 Account flows

| Flow | Rule |
|---|---|
| First Super Admin | Created at first start from configuration; must change password on first sign-in |
| Invitation | Admin invites by email and chooses roles; link valid 72 hours; token stored as SHA-256 hash; the invited person sets their password |
| Forgot / reset password | Link valid 1 hour, single use, hashed token; all sessions ended after reset |
| Change password | Current password required; other sessions ended |
| Password policy | At least 12 characters, at most 72 (BCrypt limit), not equal to email, checked against a common-password list |
| Sessions | Stored in PostgreSQL (Spring Session JDBC); 8 hours idle, 30 days maximum; users see and end their own; admins with `access.session.revoke` end anyone's |

### 9.3 Database (identity-service tables in the `mailpilot` database)

```sql
user_account      (id uuid PK, email, name, password_hash, status INVITED|ACTIVE|DISABLED,
                   must_change_password, failed_attempts, locked_until, last_login_at,
                   created_at, created_by, updated_at, updated_by, version, deleted_at)
                   UNIQUE (lower(email))
role              (id, code UNIQUE, name, description, system_role, audit columns)
permission        (code PK, module, submodule, action, name, description,
                   status ACTIVE|INACTIVE, sort_order)       -- synced from the code catalog at startup
role_permission   (role_id, permission_code, scope ALL|OWN)
user_role         (user_id, role_id)
user_permission   (user_id, permission_code, effect GRANT|DENY, scope, granted_by, granted_at)
user_invitation   (id, user_id, token_hash, expires_at, accepted_at, revoked_at)
password_reset    (id, user_id, token_hash, expires_at, used_at)
sign_in_event     (id, user_id, occurred_at, outcome SUCCESS|WRONG_PASSWORD|LOCKED|DISABLED|SIGN_OUT, ip, user_agent)
access_event      (id, user_id, occurred_at, method, path, permission, outcome DENIED|UNAUTHENTICATED, ip)
permission_change (id, actor_id, occurred_at, target_type ROLE|USER, target_id, permission_code, change ADDED|REMOVED, detail)
spring_session, spring_session_attributes, oauth2_authorization   -- framework tables
outbox_event, processed_event
```

### 9.4 Enforcement

| Layer | What it does |
|---|---|
| Gateway | Validates the JWT, removes any `X-User-Id` sent by the browser, sets it from the token, rate-limits |
| Every service | Validates the JWT again, checks `X-User-Id` = `sub`, `@RequiresPermission("audience.contact.delete")` on each endpoint; `OWN` scope filters by `created_by` |
| Errors | 401 `UNAUTHENTICATED`, 403 `PERMISSION_DENIED` in the standard error format; each one written to `access_event` |
| Frontend | `RequireAuth` on every route, `RequirePermission` on pages and buttons, sidebar shows only permitted modules, a "No access" page. Only hides UI; the backend always decides |

### 9.5 APIs

| Method and path | Permission |
|---|---|
| `GET /api/v1/identity/me` | signed in |
| `GET/PUT /api/v1/identity/me/password`, `GET/DELETE /api/v1/identity/me/sessions/{id}` | signed in (own data) |
| `GET/POST/PUT /api/v1/identity/users`, `POST …/users/{id}/deactivate` | `access.user.view/create/update/deactivate` |
| `POST /api/v1/identity/invitations`, `POST …/{id}/resend`, `DELETE …/{id}` | `access.user.invite` |
| `GET/POST/PUT/DELETE /api/v1/identity/roles` | `access.role.view/create/update/delete` |
| `PUT /api/v1/identity/users/{id}/roles` | `access.role.assign` |
| `GET/PUT /api/v1/identity/users/{id}/permissions` | `access.user_permission.view/assign` |
| `GET /api/v1/identity/permissions`, `PUT …/{code}/status` | `access.permission.view` / `access.permission.update` |
| `GET /api/v1/identity/sessions`, `DELETE …/{id}` | `access.session.view/revoke` |
| `GET /api/v1/identity/sign-ins`, `GET …/access-events`, `GET …/permission-changes` | `audit.sign_in.view`, `audit.access.view` |

### 9.6 Screens

- Sign-in, forgot password, reset password, accept invitation (identity-service pages).
- My profile: change password, my sessions, my sign-in history.
- Team & Roles: users (invite, resend, deactivate, assign roles), user permission overrides, roles with a module × action matrix, permission catalog with status.
- Security: sign-in log, access log, permission change history.

### 9.7 Done when

- Testcontainers integration tests pass for every flow, including: lockout and unlock; disabled user refused at sign-in and at token renewal; DENY beats a role grant; INACTIVE permission absent from the token; `OWN` scope hides other users' records; forged `X-User-Id` refused.
- Playwright: Super Admin signs in → invites a Viewer → Viewer accepts and signs in → Viewer sees only view pages → Viewer's delete call gets 403 and appears in the access log.
- `docs/permission-catalog.md` published and matching the code catalog (a test fails if they differ).

## 10. Permission catalog and default roles

Format `module.submodule.action`. Standard actions: `view`, `create`, `update`, `delete`; extra actions where listed. Scopes: `ALL` (every record) or `OWN` (records the user created), on permissions where `OWN` makes sense. Each permission is added to the catalog in the step that builds its feature; the full list is kept in `docs/permission-catalog.md`.

| Module | Submodule → actions | Step |
|---|---|---|
| `dashboard` | overview: view | T-04 |
| `audience` | contact: CRUD, import, export, bulk_update · field: CRUD · tag: CRUD · list: CRUD, manage_members, import, export · group: CRUD, manage_members, import, export · segment: CRUD | A-01…A-06 |
| `campaign` | campaign: CRUD, test_send, send, schedule, pause, cancel, archive · abtest: CRUD, select_winner | D-03…D-06, X-01 |
| `design` | template: CRUD, share · media: CRUD | C-01…C-03 |
| `automation` | workflow: CRUD, activate, pause · execution: view | AU-01…AU-03 |
| `growth` | form: CRUD, publish · landing_page: CRUD, publish · preference_center: view, update | G-01…G-03 |
| `analytics` | report: view, export, schedule | T-03, X-04 |
| `deliverability` | domain: CRUD, verify · sender: CRUD, verify · suppression: CRUD, import, export | A-02, D-01 |
| `integration` | app: view, configure · api_key: view, create, revoke · webhook: CRUD | I-01…I-05 |
| `access` | user: CRUD, invite, deactivate · role: CRUD, assign · user_permission: view, assign · permission: view, update · session: view, revoke | F-02, F-03 |
| `settings` | company: view, update | F-04 |
| `audit` | log: view, export · sign_in: view · access: view | F-03, F-05 |
| `ai` | assistant: use | X-02 |
| `system` | provider: configure · sending_limit: configure · usage_limit: configure · monitoring: view · log: view · announcement: create · feature_flag: configure · maintenance: configure · config: configure | S-01, S-02 |

Signed-in users need no permission for their own profile, password, sessions and notifications. Global search returns only records the user may view.

| Role | Grants |
|---|---|
| Super Admin | Every permission. System role; at least one active Super Admin must always exist |
| Admin | Everything except `system.*` |
| Manager | All of `dashboard`, `audience`, `campaign`, `design`, `automation`, `growth`, `analytics`, `deliverability`; `audit.log.view` |
| Campaign manager | `dashboard`, `campaign.*`, `design.*`, `analytics.report.view/export`; `audience.*.view/create/update` (no delete, no export) |
| Viewer | Every `*.view` outside `access`, `audit` and `system` |

Admins can create custom roles (or clone the defaults) and give single users extra GRANTs or DENYs.

## 11. Completion gate for every step

A step is Done only when all of these hold (HRMS definition of done, §21.2, adapted):

1. Backend: `mvnw verify` is green: tests, ArchUnit, Checkstyle, Spotless. Flyway migrations included.
2. Frontend: tests, type check, lint, format and build are green, with no console warnings.
3. Every API has the section 5.4 test scenarios on real PostgreSQL (Testcontainers), including 401 and 403.
4. Every new endpoint has `@RequiresPermission`; new permissions are in the catalog code and `docs/permission-catalog.md`.
5. Critical actions write audit history (from F-05 on).
6. Screens follow section 5.3 (Ant Design, server-side tables, loading/empty/error states, field errors).
7. Every new function checked end to end in a real browser with Playwright: desktop, phone and dark mode, with screenshots reviewed.
8. The HRMS pull-request checklist (§20, without tenant items) is complete.
9. OpenAPI docs, this plan's status and the change log updated.

## 12. Functional rules and where they are enforced

| # | Rule (module.md §33) | Enforced by | Step |
|---|---|---|---|
| 1 | Organization data isolated | Not applicable: single organization (D-01) | — |
| 2 | Users access only permitted modules | Gateway + `@RequiresPermission` + frontend guards | F-03 |
| 3 | Contacts have a valid subscription status | `contact.status` NOT NULL with a check constraint | A-01 |
| 4 | Suppressed contacts get no marketing email | Recipient resolution + a second check in the sending worker | D-03, D-04 |
| 5 | Sender details validated before sending | Verified domain and sender required to move out of Draft | D-01, D-03 |
| 6 | Recipient eligibility validated | Recipient resolution rules (section 6) | D-03 |
| 7 | All campaign actions logged | Audit events from campaign-service | D-03…D-06 |
| 8 | Sending retries and handles failures | Job tables, retry with back-off, dead-letter state | D-04 |
| 9 | Schedules respect time zone | Schedules stored as `timestamptz` + zone id | D-06 |
| 10 | Imports validate and detect duplicates | Import preview and validation | A-03 |
| 11 | Critical operations audited | common audit events, audit-log step | F-05 |
| 12 | API respects authentication and rate limits | Gateway API-key exchange and Bucket4j limits | I-01 |
| 13 | Limits checked before restricted operations | Usage-limit check in the owning service | S-02 (sending limits from D-04) |
| 14 | Consent and unsubscribe respected | Contact status, suppression, one-click unsubscribe, preference center | A-02, D-04, G-02 |
| 15 | Reports separate sent, delivered, bounced, opened, clicked | Separate event types and counters | T-01…T-03 |

## 13. Changed or removed scope

| module.md item | Change | Reason |
|---|---|---|
| §3 Create/delete/switch workspace, workspace usage | Removed; company settings only | D-01, D-10 |
| §20 Billing & subscription | Removed; usage limits kept (S-02) | D-11 |
| §25 Total organizations, active subscriptions, revenue, subscription/plan/payment management, support tickets | Removed | Single organization, no billing |
| §25 remaining items | Become System admin (S-01) | D-01 |
| §2 User registration | Invitation only | D-09 |
| §33 rule 1 | Not applicable | D-01 |
| Tags | Added under Contacts (A-01) | Needed by automation and segments |
| Group triggers and actions in automation | Added (AU-02) | module.md says groups are included in workflows |

## 14. Open decisions

| Id | Question | Assumed now | Needed by |
|---|---|---|---|
| Q-01 | Invite only, or open self-registration with a default role? | Invite only | F-02 |
| Q-02 | Workspaces inside the company? | None | F-04 |
| Q-03 | Drop billing, or keep it for a later phase? | Dropped | S-02 |
| Q-04 | AI provider | Not chosen | X-02 |
| Q-05 | Production email provider: SES, another API provider, or own SMTP server? | SMTP first, SES second | D-02 |
| Q-06 | Deployment target: one server with docker-compose, or a cloud VM setup? Local file storage means a shared disk or a single node for content-service and audience-service | One server | X-07 |
| Q-07 | Design targets (assumed): 1 million contacts, 1 million emails per day, 50 concurrent users | As stated | D-04, T-03 |

## 15. Risks

| Risk | Effect | Response |
|---|---|---|
| Scope size (~600 features) | Long schedule | Hold to the MVP gate (T-05) before Phases 6–10 |
| Deliverability (Gmail/Yahoo bulk-sender rules) | Mail lands in spam or is rejected | SPF/DKIM/DMARC required before sending; one-click unsubscribe; keep complaints under 0.3% |
| PostgreSQL as queue and event store | Load on one database | `SKIP LOCKED` batches, summary tables for analytics, table partitioning for events, load tests in X-07 |
| Local disk storage | Files lost with the server; hard to run several instances | Backups in the runbook; `FileStorage` interface allows a shared disk later |
| Open-rate accuracy (Apple Mail Privacy Protection) | Inflated open rates | Mark machine opens where detectable; recommend clicks as the main metric |
| Reusing multi-tenant code | Hidden tenant logic left behind | Remove tenant code on purpose when copying; review each copied class |
| Copying HRMS code written for MySQL | MySQL-only SQL or types break on PostgreSQL | Testcontainers PostgreSQL tests from the first step; replace `BINARY(16)`, generated columns and MySQL functions when copying |
| One shared database for all services | Services start reading each other's tables, which makes them hard to change | Each service owns named tables; an ArchUnit rule and code review block cross-service queries |
| Spring Boot 3.5 open-source support has ended | No free security fixes for the framework | Kept for now to match HRMS (D-18); plan an upgrade to Spring Boot 4 before release (X-07) |

## 16. Current status and next step

- The working tree had every earlier file deleted (not yet committed). Only `module.md` and this plan are present. Earlier code is on `HEAD` and `archive/phase1-full`.
- **Next: F-01 project skeleton**, then F-02 and F-03 (step 1).

## 17. Change log

| Version | Date | Change |
|---|---|---|
| 2.1 | 2026-12-14 | One database (one schema) for all services; UI library and engineering standards taken from HRMS (Ant Design 6, `coding strands.md`); versions aligned with HRMS (Java 21, Spring Boot 3.5, React 18) |
| 2.0 | 2026-12-14 | New plan from `module.md`: single organization, PostgreSQL, no Redis/RabbitMQ/S3, auth and RBAC per HRMS, user-level permissions, permission status, 10 phases |
