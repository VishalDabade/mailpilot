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
| D-05 | Files in self-hosted MinIO (changed 2026-12-20; was local disk) | Files go through the `FileStorage` interface. **2026-12-20, at the user's request:** stored in the company's own MinIO (S3-compatible; bucket `mailpilot`, each service under its own prefix: `content/`, `audience/`, `platform/`) with `mailpilot.storage.type=s3`, settings in `.env.local` (never committed). Local disk under `mailpilot.storage.root` is still available (`type=local`, used by the tests). Cloud S3 stays out. Files are served only through the API (permission-checked) or as signed public URLs for email images, never straight from MinIO. |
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
| Files | Self-hosted MinIO, or local disk (`FileStorage` interface, D-05) |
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
| S3-compatible object storage | Self-hosted MinIO, or local disk, through `FileStorage` (common-storage, D-05) |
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
| F-01 | Project skeleton, copied from HRMS and adapted (section 5): Maven parent with wrapper, Spotless and Checkstyle; platform-libs (common-web, common-security, common-audit, common-events with outbox + HTTP relay, common-storage on local disk, common-crypto, common-test); gateway; docker-compose with PostgreSQL 17 (one database `mailpilot`) and Mailpit; frontend shell from HRMS (Ant Design 6 theme, providers, shared UI, API client) with the module.md sidebar; CI. Follow `docs/reference-guide.md` section 2. **2026-12-14:** done; `mvn verify` passes against PostgreSQL 17 (125 tests, none skipped) and the frontend checks pass | — | ✅ |
| F-02 | Accounts and sign-in: seeded Super Admin, invitation, sign-in/sign-out, lockout, forgot/reset/change password, sessions (list, revoke), sign-in history. **2026-12-14:** done; backend `mvn verify` passes against PostgreSQL 17 (180 tests, none skipped, 65 in identity-service) and the frontend checks pass (61 tests). Deviations from section 9 are noted there | F-01 | ✅ |
| F-03 | Access control: permission catalog (with status), roles, role-permission matrix, user GRANT/DENY overrides, `ALL`/`OWN` scopes, enforcement in gateway, services and frontend, 401/403 handling, access log, Team & Roles screens. **2026-12-14:** built; backend `mvn verify` passes against PostgreSQL 17 (194 tests, none skipped, 79 in identity-service), frontend checks pass (74 tests). Open from 9.7: the Playwright walk-through, and the `OWN` scope test, which needs the first records with an owner (A-01) | F-02 | ▶ |
| F-04 | Company settings and preferences: company profile and logo, address, website, industry, time zone, language, date format; user profile. **2026-12-14:** built; new platform-service (port 9082). Logo PNG/JPEG/WebP up to 1 MB on local disk (no SVG); screens stay English, the language sets date and number conventions; each person may override time zone, language, date and time format; people change their own name, not their email. Backend `mvn verify` passes (211 tests, 15 in platform-service), frontend checks pass (81 tests). **Email configuration and invitation links (2026-12-16, at the user's request):** Company settings → Email configuration: From address and name, reply-to, SMTP server, port, security (STARTTLS, SSL/TLS, none), user name and password (stored encrypted with `MASTER_KEY`, never shown again; empty keeps it), a switch to use them, Send test email (to yourself, with the saved settings, also before switching on) with the last result kept (`company_email`, permission `settings.company.update`). Switched on, the company's emails to its people go out through its own server and From address instead of MailPilot's: invitations, password resets and password-changed notices (identity-service keeps a copy, `company_email_copy`, sent as the signed event `platform.company-email.changed.v1`) and notification emails (platform-service). Copy invitation link: after inviting, the dialog shows the emailed link with Copy link; on an invited user's page, Copy invitation link makes a new link without emailing (`POST /api/v1/identity/invitations/{id}/link`; earlier links, the emailed one too, stop working). The link is shown only to the admin who asked, never stored (only its hash) or logged. Built; platform-service and identity-service tests pass (with a fake SMTP server), frontend checks pass (203 tests). Open: the Playwright walk-through | F-03 | ▶ |
| F-05 | Audit log: services publish `AuditableAction` events; stored, searchable, filterable, exportable. **2026-12-14:** built in platform-service. Services push `audit.entity.changed.v1` over signed HTTP (outbox, no broker); stored once per event in `audit_entry`, which the database keeps from being changed; kept 730 days. Role, exception, role-assignment and permission-switch changes from identity are audited too; exports are themselves audited. API: list with filters (date, person, action, record type, record id, search), details, CSV export (max 50,000 rows, formula-safe). New permissions `audit.log.view` (Super Admin, Admin, Manager) and `audit.log.export` (Super Admin, Admin). Backend `mvn verify` passes (220 tests), frontend checks pass (86 tests). Open: the Playwright walk-through | F-03 | ▶ |
| F-06 | Notifications framework: in-app (read/unread) and email notifications, per-user preferences. **2026-12-14:** built in platform-service. Services ask for a notification with a `notification.user.requested.v1` event (outbox and signed HTTP, no broker); the catalog of kinds and their texts is in platform-service; times are shown in each person's own time zone and format. Email goes through SMTP from a retry queue in PostgreSQL (8 attempts with growing waits). The app polls the unread count every 60 s and on tab focus (no WebSockets). First kinds: password changed, account locked, access changed (security: cannot be switched off), invitation accepted, invitation expired. Read notifications kept 90 days, unread a year. Bell in the top bar, Notifications page, choices on My profile. Open: the Playwright walk-through | F-04 | ▶ |

### Phase 2 — Audience

| Step | What | Depends on | Status |
|---|---|---|---|
**2026-12-14:** A-01, A-03, A-04, A-05 and A-07 are built as one step, **Audience** (module.md 4, 5 and 6), in seven parts: 1 service, contacts, custom fields, tags, status, activity · 2 lists · 3 groups · 4 import · 5 export · 6 bulk actions, move and assign · 7 recipient picker (groups and lists, exclusions, count, preview, duplicates removed, unsubscribed/bounced/suppressed skipped) and group analytics (contact numbers; email rates come with T-03). Email events in the activity timeline come with D-02/T-01, automation activity with AU-01.

| Step | What | Depends on | Status |
|---|---|---|---|
| Audience part 1 | audience-service (9083). Contacts: add, view, edit, soft delete (restorable 30 days, then removed for good), standard attributes, status (only Subscribed ↔ Unsubscribed by hand, with a reason; subscribing needs consent), status history, owner and `OWN` scope, search (email, name, company), filters (status, tag, country, owner, dates, custom fields), sort, chosen columns. Custom fields (text, number, date, yes/no, choice; required; order; at most 100). Tags with colours. Activity timeline. **2026-12-14:** built; `mvn verify` for audience-service passes (16 tests), frontend checks pass (104 tests). Open: the Playwright walk-through, and reporting audience-service's refused requests to the access log in identity-service | F-03 | ▶ |
| Audience part 2 | Lists: create, rename, delete (restorable 30 days, then removed for good; contacts stay), `OWN` scope; add, take off and move contacts, up to 1,000 at a time; contacts and subscribed counts; the contact list filtered by list; "Add to list" from the contact table and the contact page; list activity. Permissions `audience.list.view/create/update/delete`. **2026-12-14:** built; audience-service tests pass (22), frontend checks pass (111 tests) | part 1 | ▶ |
| Audience part 3 | Groups: name, description, category (free text, suggested from those in use), colour, status (active, inactive), created by and date; create, edit, duplicate (with its contacts), delete (restorable 30 days; contacts stay), `OWN` scope; search and filter (category, status); add chosen contacts (up to 1,000), add every contact of up to 50 lists (at most 100,000), take out and move; contacts and subscribed counts; the contact list filtered by group; "Add to group" from the contact table and the contact page; group activity. Bulk member changes and their contact timelines are written by one statement each. Permissions `audience.group.view/create/update/delete`. **2026-12-14:** built; audience-service tests pass (29), frontend checks pass (118 tests) | part 2 | ▶ |
| Audience part 4 | Import: upload a .csv (UTF-8; comma, semicolon or tab) or .xlsx file up to 50 MB and 1,000,000 rows, kept in local storage; columns matched to fields (suggested from the column names; email required, required custom fields required); known addresses skipped or filled in (status never changed); new contacts subscribed (with consent) or unsubscribed; optional list, group and tags (and a tags column); runs in the background, 1,000 rows per transaction with progress saved, carries on after a restart; cancel; rejected-rows CSV report; one audit event and one notification per import; history. Sample files (CSV and Excel with a "How to fill" sheet) list every column the import matches by itself, custom fields included, with three example rows. Permission `audience.contact.import`. **2026-12-14:** built (sample files 2026-12-15); audience-service tests pass (36), frontend checks pass (123 tests) | part 3 | ▶ |
| Audience part 5 | Export: the contacts the contact list shows for its filters and search, chosen contacts (up to 1,000), or a list's or group's contacts; chosen columns (standard fields, tags, lists, groups, custom fields); CSV (UTF-8, formula-safe) or Excel; up to 1,000 contacts downloaded at once, larger ones written in the background (1,000 at a time, streamed) with a notification; files kept 7 days in local storage; history with downloads; each export and each download in the audit log; `OWN` scope exports only one's own contacts. Permission `audience.contact.export`. **2026-12-15:** built; audience-service tests pass (42), frontend checks pass (127 tests) | part 4 | ▶ |
| Contact form | Configurable Add / Edit contact form on Contacts → Fields & tags (Contact form tab): built-in and custom fields together, each shown or hidden, required or optional, in any order; Reset to defaults (all shown, first name required; email always). Required fields are checked by the server on create and edit, and on import (a column must be mapped; new rows need a value; known contacts keep theirs). Hidden fields stay in import, export, filters and the contact page. New attributes Job title and State (contact page, table columns, import, sample files, export). Changes in the audit log. Permission `audience.field.update`. **2026-12-15:** built; audience-service tests pass (47), frontend checks pass (130 tests) | part 5 | ▶ |
| Audience part 6 | Bulk actions on chosen contacts or on all N that match the filters (up to 100,000): change status (with a reason; subscribing needs consent; bounced, complained and suppressed contacts are skipped), add or remove tags (new tags created first), set or clear one field (checked like the contact form; required fields cannot be cleared), change owner, add to / take off / move between lists and groups, delete (typing the count above 1,000) and restore chosen deleted contacts. Up to 1,000 contacts change at once; more run in the background in batches of 1,000, with progress, cancel and a notification, one open action per person. All checks happen before the action starts, so there is no per-row failure report: only changed and skipped counts. One audit event per action plus timeline entries. Permissions `audience.contact.bulk_update` (OWN) and `audience.contact.assign` (Admin, Super Admin); delete also needs `audience.contact.delete`, lists `audience.list.update`, groups `audience.group.update`. **2026-12-15:** built; audience-service tests pass (51), frontend checks pass (134 tests) | contact form | ▶ |
| Audience part 7 | Recipient picker: lists and groups to send to and to leave out (up to 20 each); each contact counted once; contacts in an excluded list or group never receive; only subscribed contacts receive (unsubscribed, waiting for double opt-in, bounced, complained and suppressed are skipped); inactive groups cannot be sent to; the count shows each step (in the chosen lists and groups, duplicates, left out, not sent per status, will receive) with a searchable preview of the recipients; Contacts → Recipient check page, and Check recipients on each list and group. Campaigns reuse the picker and the server rules. `OWN` scope counts only one's own contacts. Overview tab on groups and lists: contacts, who would receive, contacts by status and by how they came in, growth (added and taken out per day for 30 or 90 days, per week for 12 months, from the timeline) with a table view; email rates come with T-03. Lists and Groups pages: "Will receive" column. No new tables. **2026-12-15:** built; audience-service tests pass (54), frontend checks pass (139 tests) | part 6 | ▶ |
| A-02 | Suppression: global list kept by lower-case address (a deleted and re-added contact stays blocked); reasons hard bounce, spam complaint, invalid, manual; how added (by hand, import, contact page, bulk action; bounce and complaint events come with T-01); note, date and who; history of every add and lift. Deliverability → Suppression list page: search, filter by reason and source, suppress pasted addresses (up to 1,000), lift with a required reason (one or many), history drawer, CSV export, file import (.csv/.xlsx up to 20 MB; Email column or first column; optional Reason column; small files at once, larger in the background with a notification; invalid rows counted with the first 20 shown). Contact status kept in step: hard bounce → Bounced, complaint → Complained, else Suppressed, with status history and timeline; contacts added, imported, edited or restored with a suppressed address get that status; lifting makes them Unsubscribed (resubscribe needs consent). Suppress button on the contact page and a Suppress bulk action. Recipient counts also check the list directly. Permissions `deliverability.suppression.view/create/delete/import/export`. Domain blocks not built. **2026-12-15:** built; audience-service tests pass (58), frontend checks pass (143 tests) | Audience | ▶ |
| A-06 | Segments: saved rules picking contacts, shared by everyone who may see segments. Conditions on contact details (email, name, phone, company, job title, status, source, owner), location (country, state, city), dates (added, last changed, status changed, consent, date of birth: on, before, after, between, in the last N days, more than N days ago; by day in UTC), custom fields by type (text, number, date, yes/no, choice) and list, group and tag membership; "is not" and "does not contain" include contacts with no value. ALL/ANY groups nested up to 3 levels, at most 50 conditions. Dynamic segments are worked out each time they are used; static ones keep the contacts that matched when saved, until refreshed (by hand). Segments page (search, filter by type, contacts and will-receive counts, copy, delete for good), editor with a live count and the first 10 matching contacts, detail page (contacts, conditions in words, activity); a condition on a deleted custom field matches no one and is flagged. Recipient check includes and excludes segments (campaigns use the same picker). Permissions `audience.segment.view/create/update/delete`. Activity and engagement conditions come with T-04. **2026-12-15:** built; audience-service tests pass, frontend checks pass (146 tests) | Audience | ▶ |

### Phase 3 — Content

| Step | What | Depends on | Status |
|---|---|---|---|
| C-01 | Media library on local disk (new content-service, port 9084): upload up to 20 JPG, PNG, GIF or WebP images at a time (10 MB each, at most 10,000 px a side and 40 megapixels; type checked from the file itself, SVG refused), each file accepted or refused on its own with the reason. Library page (thumbnails, search by name or alt text, filter by type, sort, count and space used), details drawer (preview, name, alt text, the link to copy, a smaller copy at a chosen width for JPG, PNG and still GIF), delete and restore. Links are signed (`/media/{id}/{o|t}/{signature}/{name}`), public, cached for a year and served through the gateway without the API rate limit, so email programs can load them. A deleted image leaves the library at once but still loads in sent emails for 30 days and can be restored; a nightly job then removes it for good. Permissions `design.media.view/create/update/delete`. **2026-12-15:** built; content-service tests pass, frontend checks pass (151 tests). **Part 2 (2026-12-15):** folders up to 3 levels (create, rename, delete: contents move up a level, no image is deleted; names unique per parent folder), upload into a folder, move images by menu, by selecting several or by dragging onto a folder (links never change), search across every folder showing each image's folder, pinned folders and images at the top (each person's own pins; pinning needs only view), select several images to move, pin or delete, grid or list view, rename from the menu, download the original; restored images go back to their folder. Built; content-service tests pass, frontend checks pass (155 tests) | F-03 | ▶ |
| C-02 | Email builder: GrapesJS + MJML, all blocks, styling, columns, responsive preview, personalization variables with fallbacks, conditional content, custom HTML, undo/redo, reusable sections, auto-save, validation. **Part 1 (2026-12-15):** templates list (search, filter by kind, sort, preview, copy, delete), two ways to start: drag-and-drop builder or own HTML (a code template stays code-only). Builder: full-screen page with blocks (heading, paragraph, image, button, divider, spacer, footer) and 8 column layouts, click or drag to add, content dropped outside a row gets its own row, layers, style and settings panels, images from the media library, undo/redo, desktop and mobile view, preview in a sandboxed frame, rename, email size with the Gmail 102 KB warning. Code editor: HTML beside a live preview, import an HTML file. Both auto-save (conflicts are detected) and keep a version history (every 10 minutes of editing and on Save and exit, last 30 kept) that can be previewed and restored. MJML is compiled to HTML in the browser; the server refuses scripts and javascript: links and HTML over 1 MB. Permissions `design.template.view/create/update/delete`. Built; content-service tests pass, frontend checks pass (161 tests), builder checked in a real browser. **Templates list update (2026-12-15):** a name is asked for when creating (from scratch or own HTML; an imported file's name is offered); rename, duplicate, preview, edit and delete from each row's menu; a thumbnail of each email (its saved HTML, scaled down in a sandboxed frame, loaded only when it scrolls into view through `GET /templates/{id}/html`); grid or list view (remembered). Builder: "Colors from your images", the main colors of the images in the email (read in the browser) as swatches that color the selected button, text, row or column, plus an eyedropper in Chrome and Edge. Frontend checks pass (165 tests). **Part 2 (2026-12-15):** personalization variables from the text toolbar (`{{first_name}}`, custom fields as `{{custom.<key>}}`) with fallbacks (`{{first_name | "there"}}`); rows shown only to, or hidden from, contacts with a tag, on a list or with a field value (outlined and labelled in the builder; in the HTML between `<!--mp:if RULE-->` and `<!--mp:endif-->`, RULE as base64url JSON, for sending to apply per contact); "Preview as" a contact (read-only); Custom HTML block (no scripts); reusable sections (save a row, add a copy from Blocks; shared, at most 200; `email_section`, `/api/v1/content/sections` with the template permissions); tablet view; copy, paste, duplicate and delete; "Check email" panel (missing unsubscribe link, unknown variables, empty or wrong links, image alt text, unchosen images, size) with Show to select the part. Built; content-service tests pass, frontend checks pass (175 tests), checked in a real browser. C-03 built; Send test works since D-02 | C-01 | ▶ |
| C-03 | Templates: create/edit/delete/duplicate, categories, search, preview, starter templates (blank, promotional, newsletter, welcome, transactional), shared and favorite. **Built (2026-12-15):** two tabs, "Your templates" and "Starter designs". Quick filters All, Mine, Shared (shared by others) and Favorites, plus category, kind and search filters. Five MailPilot starter designs (Blank, Promotional, Newsletter, Welcome with personalization, Transactional), each with a thumbnail and preview made in the browser with MJML. "Use this design" asks for a name and makes an editable builder copy, filed in its category (the category is created when missing, if the person may). Categories: one flat shared list, at most 50, names unique; add, rename or delete with `design.template.update` (`/api/v1/content/template-categories`). A template has at most one category, chosen when created from scratch or later with "Move to category"; deleting a category leaves its templates uncategorized. Sharing: "Shared with team" (default) or "Only me"; private templates are visible (and found) only by their maker and a Super Admin, and only they may change the setting. Favorites: a personal star, sorted first. Category and "Only me" badges in list and grid views. A copy keeps the category, belongs to whoever copied it and is shared. Moving, sharing and starring leave the version the builder saves with alone. Built; content-service tests pass, frontend checks pass (177 tests), checked in a real browser. Not included: folders, locked templates, export | C-02 | ▶ |

### Phase 4 — Sending

| Step | What | Depends on | Status |
|---|---|---|---|
| D-01 | Sending domains (SPF, DKIM, DMARC checks, setup instructions, status) and sender identities (verification); default sender and reply-to. **Built (2026-12-16), after D-02:** in delivery-service. Deliverability → Domains: add a domain (a pasted link or address is reduced to its domain; international names stored as xn--; mail-service domains such as gmail.com refused; at most 50); MailPilot makes an ownership token and a 2048-bit DKIM key pair (private key encrypted with `MASTER_KEY`, never returned). Domain page: the four TXT records with copy buttons (short host and full host): ownership `_mailpilot.<domain>` and DKIM `mailpilot._domainkey.<domain>` (required), SPF (one record; the suggestion keeps what is there and adds the default provider's include when MailPilot knows it: Amazon SES, Google, Microsoft 365, SendGrid, Brevo, Mailgun, Zoho, Postmark, Mailjet, SparkPost; several SPF records are merged into one) and DMARC (advised; p=none flagged), what was found, advice per record, how-to for common DNS hosts. Check now (JDK DNS client, no library; servers set by `DNS_SERVERS` or the computer's own) and a daily re-check at 04:20; status Pending → Verified (ownership and DKIM found) → Needs attention (a verified domain stops passing); a DNS failure keeps the last result and says why; the person who added it is notified when it becomes verified or needs attention (new notification category Deliverability). Deliverability → Senders: From name, address on a verified domain (exact domain), optional reply-to; one default (the first); senders of a domain that stops passing are marked Can't send; a domain with senders cannot be deleted. Send test picks a sender (the default first) or an address typed for the test. Permissions `deliverability.domain.view/create/delete`, `deliverability.sender.view/create/update/delete` (senders can also be listed with `design.template.test`). **Sending rules (2026-12-16, at the user's request):** domain verification for senders is a setting, **optional by default**: any address the email provider accepts can be a sender and send; made required (switch on the Senders page, permission `deliverability.settings.update`, with a warning naming the senders that would stop), only senders on verified domains can be added and send. Senders show their domain as Verified, Verifying or Not verified; a sender added before its domain is linked when the domain is added; while optional, deleting a domain keeps its senders. DKIM signing by MailPilot itself is not built yet (providers such as Hostinger, SES and SendGrid sign with their own keys). Built; delivery-service tests pass (with a fake DNS), frontend checks pass (187 tests), checked in a real browser **What to fix (2026-12-17, at the user's request, because emails went to spam):** each domain is judged against the email provider campaigns go through now, worked out when it is viewed (changing the provider changes the advice at once; the SPF tick is no longer stale). Provider guides (Microsoft 365, Google Workspace, Hostinger, Zoho, Amazon SES, SendGrid, Brevo, Mailgun, Postmark, Mailjet, SparkPost): SPF include, the DKIM selector names each usually signs with, and where to switch its DKIM on. The check also looks for those selectors (TXT key or CNAME; `provider_dkim_found`), and a selector name can be typed for providers whose names differ per account (`dkim_custom_selector`, `PUT …/domains/{id}/dkim-selector`). Items: SPF (missing, several, +all, does not name the provider: the record to copy, keeping what is there), DKIM (the provider's own signature, or one of another provider only), DMARC (missing; p=none a tip; quarantine or reject without a passing SPF or DKIM: spam or refused), and the account (a mailbox service such as Microsoft 365 signing in with a mailbox on another domain: SPF then passes for that domain, not this one). Verdict Good to send, May go to spam or Will go to spam, on the domain page ("What to fix" card) and the domain list; senders that do not fit the provider get a "Check delivery" warning. Built; delivery-service tests pass (33), frontend checks pass (206 tests). **Provider per domain and DKIM signing by MailPilot (2026-12-18, at the user's request, for 10+ domains):** each sending domain may send through its own email provider ("Sends through" on the domain page, `PUT …/domains/{id}/provider`, `sending_domain.provider_id`; empty: the default provider); campaigns and test emails from a sender on the domain go through it, and the What to fix advice (SPF include, DKIM, account) is judged against it. A provider sending for domains cannot be deleted (PROVIDER_IN_USE names the domains). MailPilot signs every email with the From domain's own key (RFC 6376 DKIM, rsa-sha256, relaxed/relaxed; `d=<domain>; s=mailpilot`; JDK only, no library) while the domain's MailPilot DKIM record is found in DNS, so DKIM passes for the From's domain whatever the provider; without the record nothing is signed. Built; delivery-service tests pass (38, the signature checked by a separately written verifier and end to end through a fake SMTP server), frontend checks pass (207 tests) | F-04 | ▶ |
| D-02 | Email providers: SMTP and Amazon SES adapters, encrypted credentials, connection test. **Built first, before D-01 (2026-12-15, the user's choice):** new delivery-service (port 9086, gateway route `/api/v1/delivery`). Deliverability, Email providers page: add SMTP servers (host, port, security None, STARTTLS or SSL/TLS, optional user name and password) or Amazon SES through its SMTP interface (region, SES SMTP credentials; host `email-smtp.<region>.amazonaws.com`, port 587, STARTTLS; no AWS SDK). Passwords stored encrypted (common-crypto envelope encryption, key `MASTER_KEY`) and never returned. Connection test (connects and signs in; failures in plain words: unknown host, refused, timeout, TLS, wrong password), run after every save and on demand, kept with the provider without changing its version. Sending limits per second, hour and day (kept by D-04). One default (the first added); the default cannot be turned off or deleted while others exist; turn others on or off; at most 20 providers. Test emails (`POST /api/v1/delivery/test-emails`, permission `design.template.test`): "Send test" in the builder and the code editor (variables filled in as for the sender) and "Send a test email" on the providers page; at most 5 addresses, "[Test]" before the subject, HTML and plain-text parts, 30 per person per hour, every try recorded. Permissions `deliverability.provider.view/create/update/delete`. Built; delivery-service tests pass (with a fake SMTP server), frontend checks pass (182 tests), checked in a real browser | F-04 | ▶ |
| D-03 | Campaigns: create/duplicate/delete/archive, sender, subject, preview text, recipients from lists, groups and segments with exclusions, recipient count and preview, duplicate and suppression removal. **Built (2026-12-16), workflow after the reference screenshots in `compaign for your reference/`:** new campaign-service (port 9085, gateway route `/api/v1/campaigns`). Campaigns page: name with the email's thumbnail and subject, date edited, status (draft shows x/5 ready; archived), analytics (after sending), send to (summary and recipient count when saved), owner; search name and subject, status filter (archived only with Archived), only mine, sort; "Finish your draft email" banner for the latest unfinished draft; Edit with Duplicate, Archive/Restore and Delete (drafts only); Drafts page; Create campaign starts a dated draft ("Email campaign · …") and opens it. Campaign page: "x/5 items complete" bar and five sections, each opened to edit with Save and Cancel: To (the audience recipient picker: lists, groups and segments to send to and to leave out, with the live count and preview; the count is kept for the list and taken again when sending), From (a verified sender, the default first; reply-to override), Subject and preview text (variables, length hints), Send time (Send now, or Schedule with date, time and time zone; kept for D-06), Content (choose one of your templates, a starter design or scratch: the campaign gets its own copy, an email that belongs to the campaign and stays out of the template list (`email_template.campaign_id`), edited in the same builder, which returns to the campaign; checks: unsubscribe link, placeholder images, size; Replace design; Save as template). Live preview beside them (inbox line with sender, subject and preview text; the email filled in as for the viewer, scaled to fit), Preview and Send a test email (from the campaign's sender). Rename with an internal description. Send stays off until D-04. Only drafts change; archived campaigns are read-only until restored. Permissions `campaign.campaign.view/create/update/delete` (OWN scope allowed: one's own campaigns only, others "not found"). Built; campaign-service and content-service tests pass, frontend checks pass (193 tests), checked in a real browser | A-06, C-03, D-01 | ▶ |
| D-04 | Sending engine: job tables, batching, throttling, rate limits, priorities, retries, failure handling, sending logs, sending limits; unsubscribe link and `List-Unsubscribe` one-click headers. **Built (2026-12-16):** Send on a finished draft (5/5, Send now; confirmation with recipients, From and subject) makes it Processing and publishes `campaign.campaign.send-requested.v1` to audience, content and delivery (signed events, no queue server). audience-service works out the recipients at that moment (subscribed, not suppressed, chosen and not left out; OWN-scoped senders only their own contacts) and hands them over in batches of 500 with what personalizing needs; content-service hands over the campaign email as it is then. delivery-service makes the send (`send_job`, `send_message`): From from the sender (rules checked again), the default provider; it fails with a reason when the sender cannot send, there is no provider, the email is gone, has a script or no unsubscribe link, or nobody receives it. A worker (every second, several instances safe with `FOR UPDATE SKIP LOCKED`, priority order) sends batches of up to 50 over one SMTP connection within the provider's per-second, hourly and daily limits; each email is personalized (variables with fallbacks, row rules, subject and preview text as a hidden first line), carries its own signed unsubscribe link and `List-Unsubscribe` / `List-Unsubscribe-Post: One-Click` headers, a Message-ID and X-MailPilot-Campaign / X-MailPilot-Message headers (for T-01), and a plain-text part. Outcomes: Sent (accepted by the provider), Bounced (address refused, 5xx), Failed (other 5xx), Deferred (4xx or connection lost; tried again after 1 min, 5 min, 30 min, 2 h, then Failed); a refused password stops the send. Progress back to campaign-service (`delivery.campaign-send.progressed.v1`): Sending with counts, then Sent or Failed, and the owner is notified (Campaigns notifications). Unsubscribe page `/unsubscribe/<token>` (audience-service through the gateway, no sign-in): GET shows one button (link scanners unsubscribe nobody), POST or one-click unsubscribes (status history and timeline). Campaign page: sending panel with progress, counts (sent, waiting, trying again, failed, bounced), provider, and the sending log (filter by status, search, the provider's answer or error), refreshed every 3 seconds while sending; list shows sent counts and when. Scheduled sending comes with D-06, pause and cancel too; DKIM signing by MailPilot is not built (providers sign). Built; tests pass in every service (delivery with a fake SMTP server), frontend checks pass (197 tests) | D-02, D-03 | ▶ |
| D-05 | Testing: test email, desktop/mobile preview, subject and sender checks, link validation, missing images, spam-content checks. **Built (2026-12-18):** the campaign editor has a Desktop/Mobile switch on its preview (test emails came with D-02) and a **Before you send** card. delivery-service (`POST /api/v1/delivery/pre-send-checks`, permission `campaign.campaign.update`) checks the subject and preview text (missing, length, capitals, !!!, fake Re:/Fwd:, emoji, spam phrases), the sender (its domain's inbox readiness through the provider the domain sends through; not one of your domains; free mailbox domains; no provider), the content (empty, unsubscribe link, scripts and other parts inboxes remove, size against Gmail's 102 KB), every link and image **opened from the server** (broken, unknown site, refused, not an image, over 1 MB; link shorteners, link text naming another site, no address) and spam signs (mostly images, capitals, exclamation marks, spam phrases). Links are opened with HEAD then GET, at most 5 redirects, 6 s each, 60 addresses per check, never on private, local or cloud-metadata addresses (each hop is checked); answers are kept 10 minutes in memory (no Redis); 20 checks a minute per person. Failures disable Send until fixed; warnings are shown on confirming; if the checks cannot run, sending is still allowed (delivery refuses emails without an unsubscribe link or with scripts when they go). Checks run again whenever the email, subject or sender changes. Built; delivery-service tests pass (53), frontend checks pass (209 tests) | D-04 | ▶ |
| D-06 | Scheduling and control: send now, schedule with time zone, reschedule, cancel, pause, all eight statuses. **Built (2026-12-16):** Schedule (the campaign's Send time: date, time, time zone; at least 5 minutes and at most a year ahead) makes a finished draft Scheduled; a timer in campaign-service (every 30 seconds, `FOR UPDATE SKIP LOCKED`) sends due campaigns through the same steps as Send, with the OWN contact scope of whoever scheduled it; the checks of sending run then and fail it with a reason. A scheduled campaign is read-only: Reschedule (new time and zone) or Unschedule (back to Draft). Pause (Processing or Sending: emails not sent yet wait, the worker leaves the send), Resume (goes on where it stopped), Cancel sending (unsent emails become Not sent, status Cancelled) through `campaign.campaign.send-control.v1` to delivery-service, which confirms in its progress; a report from before a pause or cancel does not undo it. Scheduled page (next first), list shows the time in its zone; the sending panel has Pause, Resume and Cancel sending. All eight statuses used: Draft, Scheduled, Processing, Sending, Paused, Sent, Cancelled, Failed. Built; campaign-service and delivery-service tests pass, frontend checks pass (198 tests) | D-04 | ▶ |

### Phase 5 — Tracking and analytics (MVP complete)

| Step | What | Depends on | Status |
|---|---|---|---|
| T-01 | Delivery events from providers (SES notifications, SMTP bounces): delivered, hard/soft bounce, complaint, deferred, blocked, failed; automatic suppression. **Part 1 built (2026-12-19):** bounces and complaints are recorded in `bounce_event` from two places. (1) Refused while sending: an address refused for good is a hard bounce (or Blocked when the server's answer is about spam or policy); other refusals that say spam or policy are Blocked. (2) **Bounce mailboxes** (Deliverability → Bounces; a list of its own, because bounces go back to each email's From address and there are many domains): read over IMAP **read-only** (nothing marked, moved or deleted) every 5 minutes and by Read now; the first read looks back 7 days, then only new emails (UID), up to 1,000 a read. Reports understood: standard delivery reports (RFC 3464, failed recipients only), complaint reports (ARF, abuse or fraud, from Outlook.com, Yahoo and others that send them) and plain "Undeliverable" emails that quote our X-MailPilot-Message header; the email is found by that header or our Message-ID, else the last email sent to the address in 30 days. Kinds by status code and wording: hard (address does not exist), soft (mailbox full, busy), blocked (spam, policy), complaint. Hard bounces and complaints suppress the address at once; soft after 3 on different sends within 30 days; blocked keeps the address (it is about the sender). Suppression goes to audience-service as `delivery.address.suppress-requested.v1` (contact becomes Bounced or Complained). The sending log shows Marked as spam and its count. The Bounces page lists mailboxes (status of the last read), each From domain's 30-day rates (bounces warn at 2% and too high at 5%, complaints 0.1% and 0.3%, blocked 2% and 5%) with advice, and the latest bounces and complaints (filter by kind, search); the domain page has the same rates, and Before you send warns when a domain's rates are high. Mailboxes use `deliverability.provider.*` permissions; the page `deliverability.domain.view`. Office 365 may refuse IMAP sign-in with a password (basic sign-in turned off); most hosts allow it. Delivered and opened events come with T-02. **Part 2 (not built):** webhooks from SendGrid, Mailgun, Amazon SES and similar services. Built; delivery-service tests pass (63), audience suppression tests pass, frontend checks pass (212 tests). **Replies (2026-12-19, at the user's request):** the same mailboxes (now "Mailboxes (bounces and replies)") also yield replies to campaign emails: an email that is not a report is kept (`reply`, V12) only when it answers an email MailPilot sent, found by In-Reply-To / References (our Message-ID `<send_message.id@domain>`) or else the last email sent to its address from the mailbox's address in 180 days; other mail is never copied. Kept: sender, subject, preview without the quoted part, text, HTML, attachment names and sizes (files stay in the mailbox), automatic replies flagged (Auto-Submitted, X-Autoreply, Precedence, "Automatic reply"), emails over 2 MB by headers only. Campaigns → **Replies** page: list (search, unread, campaign, mailbox, automatic replies hidden unless switched on) and reading pane (HTML in a sandboxed frame with no scripts, remote images blocked until Show images; plain text; Reply opens the person's mail program; Mark unread; links to the campaign and contact); a Replies button on a sent campaign's Metrics tab. New permission `campaign.reply.view` (OWN: replies to one's own campaigns; every default role). Built; delivery-service tests pass (75), identity (92), frontend checks pass (239 tests). **Microsoft 365 mailboxes (2026-12-19, at the user's request):** Microsoft no longer allows IMAP sign-in with a password, so a mailbox can sign in with Microsoft (OAuth 2.0 client credentials, app-only): Directory (tenant) ID, Application (client) ID and client secret (stored encrypted in place of the password; `bounce_mailbox.auth_method`, `ms_tenant`, `ms_client_id`, V13). MailPilot asks `login.microsoftonline.com/<tenant>/oauth2/v2.0/token` for scope `https://outlook.office365.com/.default` (JDK HTTP client, tokens reused until a minute before expiry, refusals explained by AADSTS code) and signs in to outlook.office365.com:993 with XOAUTH2. The dialog has the one-time admin steps (app registration, `IMAP.AccessAsApp` with admin consent, client secret, `New-ServicePrincipal` and `Add-MailboxPermission` in Exchange Online PowerShell). Built; delivery-service tests pass (79, the token request against a fake Entra), frontend checks pass (240 tests). **Replies, part 2 (2026-12-19, at the user's request):** (1) owners are told in the app about new replies (`campaign.replied`, one notice per campaign per mailbox read, automatic replies left out) and the Replies menu item shows the person's unread count; (2) each reply goes on the contact's timeline (Replied to …, `EMAIL_REPLIED` via `delivery.contact.engaged.v1` kind REPLY, counted as an open for segments) and reports, CSV and the dashboard show Replied and the reply rate (people who replied / delivered); (3) read or unread is each person's own (`reply_read`, V14); (4) matching: by header, else by subject among emails sent to the address ("Re: Winter sale" answers "Winter sale", merge tags match anything), else the last email; Wrong campaign? lets a person move it to another email sent to the same address (MANUAL); (5) Answer sends from MailPilot, from the mailbox's address through its domain's provider, In-Reply-To / References their reply, their reply quoted, every try kept (`reply_answer`); new permission `campaign.reply.send` (OWN; Super Admin, Admin, Manager, Campaign manager); emails over 2 MB keep their text and attachment names (files stay in the mailbox). Also: contact addresses are unique per owner for OWN-scoped people (another owner's contact is never revealed by a clash; someone who sees all contacts still gets the clash), campaigns email each address once (audience V14); the existing templates were made private (content V9). Built; tests pass: delivery 84, audience 68, identity 92, platform 33, content 17; frontend 243 **Sending account in one step (2026-12-19, at the user's request):** Email providers, Senders and Bounces have **Add sending account**, one form for (1) who sends (address, display name, reply-to), (2) the email host (Microsoft 365, Google Workspace, Zoho, Amazon SES, other SMTP; servers filled in, every field editable) and its sign-in, (3) the mailbox read for replies and bounces (same sign-in by default; Microsoft 365 by app sign-in). Test connection signs in for sending and to the mailbox and looks at the domain without saving; Save account creates the provider (named after the address; its domain, when added, sends through it), the sender and the mailbox in one transaction, or nothing, a refusal naming the part of the form; optionally the defaults. `POST /api/v1/delivery/sending-accounts` and `/test`; needs `deliverability.provider.create` and `deliverability.sender.create`. Built; delivery tests pass (87), frontend delivery and replies tests pass. **One page (2026-12-19, at the user's request):** Email providers, Senders and Bounces became one page, Deliverability → **Sending accounts** (`/deliverability/accounts`), with tabs Accounts, Senders, Bounces and complaints (`?tab=`; tabs shown by permission; the old addresses redirect to their tab). Duplicates removed: Add provider (Add sending account in the page header replaces it) and Add mailbox (an account without one gets it from its row: Read its inbox for replies and bounces, read at once); Add sender stays for more addresses on an account. Frontend 246 tests pass | D-04 | ▶ |
| T-02 | Open pixel and click redirect on a tracking host; device, browser and location where available; tracking preferences. **Built (2026-12-19):** each campaign email gets its own invisible open image and click links (`/t/o/<token>`, `/t/c/<token>` on delivery-service, through the gateway without signing in; tokens are signed, 40 characters, name the email and link). Links are numbered once per send (`track_link`); a click leads only to a link that was in the email, with its {{variables}} filled in for the person, at once (302). Left alone: mailto, tel, page anchors, the unsubscribe link and links marked `data-mp-notrack`. Each open and click is kept (`track_event`) with device, system, browser or email program, and country and city from a MaxMind DB file on the server (GeoLite2 City or DB-IP City Lite, `GEOIP_FILE`; read without a library, no outside service; the IP address is not kept). Machines are counted apart: Apple Mail Privacy Protection, security scanners, bots and programs, and anything within 3 seconds of sending; Gmail's and Yahoo's image proxies count as people (location unknown). A click also counts as an open. At most 100 events kept per email. Switches: per campaign (Tracking card in the editor, on by default) and for the company (Senders page, sending rules); a send tracks only when both are on, fixed when it is made. Each domain can have its own tracking host (domain page: such as track.example.com, a CNAME to the tracking address, checked with the domain's DNS; used once found; the server must serve it over HTTPS). Campaign page: opened and clicked people and rates, clicked after opening, totals, machines not counted, devices, browsers, countries and each link's people and clicks; the sending log shows opens and clicks per person. The contact timeline gets the first open of each email and the first click on each link (`delivery.contact.engaged.v1` to audience-service). Tracking only works for real recipients when the tracking address (`TRACKING_BASE_URL`, default the app address) is reachable from the internet. Built; tests pass in delivery (71), audience (63) and campaign (9), frontend checks pass (216 tests) | D-04 | ▶ |
| T-03 | Analytics: campaign, contact and group reports with summary tables; date and campaign filters; CSV export. **Built (2026-12-19):** Analytics → **Campaign reports** (delivery-service): for a period (last 7, 30 or 90 days, this month, or any range up to a year, days counted in the person's time zone) and optionally one campaign: recipients, sent, delivered, opened, clicked, click to open, bounced, unsubscribed and complaints, as numbers and rates (people, not machines; a rate shows a dash when there is nothing to divide by); a daily chart (sent as bars, opened and clicked as lines; hover for the day's numbers; table view) and a table per campaign (a campaign belongs to the period it started sending in; opens or clicks off are marked). Unsubscribes from a campaign email are told to delivery-service (`audience.contact.unsubscribed.v1`, kept in `campaign_unsubscribe`, once per person). **Contact reports** (audience-service): contacts now and by status, added, deleted, unsubscribed, bounced, complained and active (opened or clicked in the period), contacts per day, where new contacts came from; filters by source, list and group (contacts in them now); **Lists** and **Groups** tabs: members, added in the period, active members and rate, emails opened and links clicked. **Recipients of a campaign** (click a campaign in Campaign reports, or "Each recipient" on the campaign page): every email address with its status, sent time, bounce kind, opens and clicks (times and first time), each link it clicked (clicks, first and last time) and unsubscribe; filters (all, opened, clicked, did not open, bounced, unsubscribed, marked as spam), a clicked-link filter, search by email, and the email's links with people and clicks ("Who clicked"); CSV with one line per recipient and link. Charts are plain SVG (no chart library). CSV export of each report (`analytics.report.export`, formula-safe cells); viewing needs `analytics.report.view`. Comparison, PDF and scheduled reports come with X-04. Built; tests pass in delivery (72), audience (64) and identity (92), frontend checks pass (224 tests) | T-01, T-02 | ▶ |
| T-04 | Dashboard (section 1) and engagement conditions in segments. **Built (2026-12-19):** the home page is the **dashboard**: for the last 7, 30 or 90 days, tiles for contacts, campaigns, campaigns sent, emails delivered, and open, click, bounce and unsubscribe rates; charts of campaign performance (sent, people who opened and clicked each day) and contact growth (added, unsubscribed); campaigns coming up, drafts, failed ones and recent sending (campaign-service `GET /api/v1/campaigns/overview`, OWN scope kept, archived left out); the latest contact activity (sign-ups, status changes, opens, clicks; only with `audience.contact.view`, OWN scope kept); account usage (contacts, emails sent this month; plan limits wait for S-02, active automations for AU-01); quick **New campaign** and **Import contacts**. Figures come from delivery-service `GET /api/v1/delivery/dashboard` and audience-service `GET /api/v1/audience/dashboard`, both with the new permission `dashboard.overview.view` (every default role). **Segments** get an Engagement category: *Was sent*, *Opened*, *Clicked* (any of chosen campaigns; none of them, counting only contacts sent them; a campaign in / no campaign in the last N days; none of their last N campaigns; ever / never) and *Link clicked* (contains, is, never contains). Audience-service keeps its own record (`engagement_campaign`, `contact_campaign`, `contact_click`, V12): sends when it works out recipients, opens and clicks from `delivery.contact.engaged.v1`; earlier opens and clicks copied from contact timelines. Backend tests pass (delivery, audience, campaign, identity); frontend checks pass (230 tests) | T-03 | ▶ |
| T-05 | **MVP gate:** first-time setup (section 30) and campaign sending (section 31) work end to end on a real provider. **Prepared (2026-12-19):** the dashboard's **Getting started** list ticks off section 30 from real data (company details, tested provider, verified domain, optional unless required, sender, contacts, list or group, segment and template optional, test email, first campaign; delivery-service `GET /api/v1/delivery/dashboard/setup`, audience counts on its dashboard), hideable once done; warnings on the dashboard and in the checks before sending when the unsubscribe link or, with tracking on, open and click links start at an address contacts cannot reach (`UNSUBSCRIBE_BASE_URL`, `TRACKING_BASE_URL`, else `APP_URL`); `docs/mvp-check.md` holds the run checklist, how to get public addresses, the section 33 rules with the tests that cover them, and gaps found (postal address not added to emails). Tests pass (delivery 75, audience report, frontend 235). **Left:** the run itself on a real provider, by the user, recorded in `docs/mvp-check.md` | T-04, D-05, D-06 | ⏳ |

### Phase 6 — Growth

| Step | What | Depends on | Status |
|---|---|---|---|
| G-01 | Signup forms: builder, fields, validation, bot protection, consent, single/double opt-in, success message or redirect, embed code, hosted URL, submissions, analytics, connect to lists and groups. **Next (scope agreed 2026-12-19), in audience-service:** forms list (create, rename, copy, delete; Draft, Published, Paused; submissions per form); drag-and-drop builder (dnd-kit) with email (always required), names, phone, company and custom fields, each required or optional with label, placeholder and help text, colors, button text, layout, live desktop and phone preview; consent checkbox with own wording, privacy policy link, consent text and time stored on the contact; single opt-in or double opt-in (confirmation email through delivery-service with the default sender and provider; contact *Pending* until confirmed); success message or redirect URL; chosen lists and groups (existing contacts updated, unsubscribed ones never silently resubscribed); hosted page `/f/{form}` and embed code (script snippet and plain HTML); bot protection without external services (hidden field, minimum fill time, limits per address and per form in PostgreSQL), optional Cloudflare Turnstile or Google reCAPTCHA keys; server-side validation (format, required, types, lengths, common domain typos); submission history (data, source page, outcome, link to contact; CSV export); analytics (views, submissions, conversion rate, confirmed opt-ins, daily chart). Permissions `growth.form.view/create/update/delete/publish`. Also proposed with it: a `{{company_address}}` tag and the company postal address in email footers (gap found in T-05). Order: backend and public submit, builder and preview, hosted page and embed, submissions and analytics, tests and a live check | T-05 | ⏳ |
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
identity_session, identity_session_attributes                -- Spring Session JDBC (service prefix, rule 6.1)
oauth2_authorization, oauth2_authorization_consent         -- Spring Authorization Server
identity_outbox_event, identity_processed_event
```

Built in F-02: `user_account`, `role`, `role_permission`, `user_role`, `user_invitation`, `password_reset`, `sign_in_event` and the framework tables. Built in F-03: `permission`, `user_permission`, `access_event`, `permission_change`.

F-03 decisions (2026-12-14):
- **Nobody gives more than they have:** someone who is not Super Admin can only grant permissions (and scopes) they hold, and only give roles whose every permission they hold.
- A user's GRANT sets the scope exactly (it can narrow `ALL` to `OWN`); DENY beats every role.
- INACTIVE applies to everyone, Super Admin included. Permissions of the `access` module cannot be switched off.
- A role somebody holds cannot be deleted (409 `ROLE_IN_USE`, naming the holders). Default roles cannot be changed; copy them instead.
- The access log holds identity-service's refusals. Other services log theirs and report them to identity-service from their first build step (A-01).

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
| `GET /api/v1/identity/me/sessions`, `DELETE …/me/sessions/{id}`, `GET …/me/sign-ins` | signed in (own data) |
| Change password: identity-service page `/account/password` (F-02; replaces `PUT /me/password`, so the password never passes through the React app) | signed in |
| `GET/POST/PUT /api/v1/identity/users`, `POST …/users/{id}/deactivate` | `access.user.view/create/update/deactivate` |
| `POST /api/v1/identity/invitations`, `POST …/{id}/resend`, `POST …/{id}/link`, `DELETE …/{id}` | `access.user.invite` |
| `GET/POST/PUT/DELETE /api/v1/identity/roles` (`GET /roles` also for `access.user.invite` and `access.role.assign`, who choose from them) | `access.role.view/create/update/delete` |
| `PUT /api/v1/identity/users/{id}/roles` | `access.role.assign` |
| `GET/PUT /api/v1/identity/users/{id}/permissions` (roles, exceptions and resulting access) | `access.user_permission.view/assign` |
| `GET /api/v1/identity/permissions`, `PUT …/{code}/status` | `access.permission.view` / `access.permission.update` |
| `GET /api/v1/identity/sessions`, `DELETE …/{id}` | `access.session.view/revoke` |
| `GET /api/v1/identity/sign-ins` | `audit.sign_in.view` |
| `GET /api/v1/identity/access-events`, `GET …/permission-changes` | `audit.access.view` |

### 9.6 Screens

- Sign-in, forgot password, reset password, accept invitation (identity-service pages).
- My profile: change password, my sessions, my sign-in history.
- Team & Roles: users (invite, resend, deactivate, assign roles), user permission overrides, roles with a module × action matrix, permission catalog with status.
- Security log (Team & roles → Security log): sign-ins, refused requests, access changes.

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
| Super Admin | Every permission, on own records (OWN wherever the catalog allows it; 2026-12-20, see note below). System role; at least one active Super Admin must always exist |
| Admin | Everything except `system.*`, on own records |
| Manager | All of `dashboard`, `audience`, `campaign`, `design`, `automation`, `growth`, `analytics`, `deliverability`; `audit.log.view` |
| Campaign manager | `dashboard`, `campaign.*`, `design.*`, `analytics.report.view/export`; `audience.*.view/create/update` (no delete, no export) |
| Viewer | Every `*.view` outside `access`, `audit` and `system`, on own records (sees shared setup only, since a Viewer creates nothing) |

**Data isolation (user decision 2026-12-20):** every default role, Super Admin and Admin included, works on its own records only. Each person sees only the contacts, lists, groups, segments, campaigns, templates, media and reports they made. The role decides which features someone may use, not whose data they see. Company setup stays shared: tags, custom fields, sending accounts, senders, domains, suppression, company settings and templates marked as shared. Seeing everyone's records needs an explicit ALL scope in a custom role or a person's own permissions.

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
| Q-01 | Invite only, or open self-registration with a default role? | **Decided 2026-12-14: invite only.** No self-registration; an admin invites every user | F-02 |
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

*Updated 2026-12-19.*

**Done (built and committed):** F-01 to F-06 (skeleton, sign-in, access control, company settings, audit
log, notifications); Audience parts 1 to 7, A-02 suppression, A-06 segments; C-01 media library, C-02
email builder, C-03 templates; D-01 to D-06 (senders and domains, providers, campaigns, sending,
pre-send checks and DKIM, scheduling); T-01 part 1 (bounces and complaints, automatic suppression), T-02
open and click tracking, T-03 reports, T-04 dashboard and engagement conditions in segments. Last commit:
`d80e090`.

**In progress:**

| Step | What is left | Who |
|---|---|---|
| T-05 MVP gate | Prepared (Getting started list, public-address warnings, `docs/mvp-check.md`). Left: give MailPilot a public address (`APP_URL`, or `UNSUBSCRIBE_BASE_URL` and `TRACKING_BASE_URL`), then one campaign through a real provider to own test addresses, recorded in `docs/mvp-check.md` section 7 | The user runs it; fixes follow |
| T-01 part 2 | Bounce and complaint webhooks from SendGrid, Mailgun, Amazon SES and similar services | Can be built any time |

**Next:** G-01 signup forms (scope in the G-01 row of section 8), with the company postal address in
emails if agreed.

**Remaining, in order:**

| Phase | Steps |
|---|---|
| 5 Tracking (finish) | T-05 run, T-01 part 2 |
| 6 Growth | G-01 signup forms → G-02 preference center and unsubscribe pages → G-03 landing pages → G-04 gate: contact acquisition workflow |
| 7 Automation | AU-01 workflow engine and builder → AU-02 all triggers and actions → AU-03 monitoring → AU-04 gate: welcome automation from a form |
| 8 Integrations and API | I-01 API keys and public API → I-02 outgoing webhooks → I-03 Zapier and Make, I-04 WordPress, Shopify, WooCommerce, I-05 Salesforce, HubSpot, Google Analytics |
| 9 Administration | S-01 system admin → S-02 usage limits and alerts; S-03 deliverability monitoring |
| 10 Advanced and release | X-01 A/B testing, X-02 AI assistant (waits for Q-04), X-03 global search, X-04 reporting extras, X-05 account extras, X-06 two-factor (MFA off until release), X-07 release hardening |

**Known gaps to close:** company postal address not added to emails (planned with G-01); provider
webhooks (T-01 part 2); billing limits (S-02).

## 17. Change log

| Version | Date | Change |
|---|---|---|
| 2.2 | 2026-12-19 | Status section rewritten (done, in progress, next, remaining); G-01 scope agreed and written into its row; company postal address in emails added as a known gap |
| 2.1 | 2026-12-14 | One database (one schema) for all services; UI library and engineering standards taken from HRMS (Ant Design 6, `coding strands.md`); versions aligned with HRMS (Java 21, Spring Boot 3.5, React 18) |
| 2.0 | 2026-12-14 | New plan from `module.md`: single organization, PostgreSQL, no Redis/RabbitMQ/S3, auth and RBAC per HRMS, user-level permissions, permission status, 10 phases |
