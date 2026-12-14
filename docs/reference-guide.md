# MailPilot — Reference Guide (using HRMS)

| | |
|---|---|
| Version | 1.0, 2026-12-14 |
| Reference project | `D:\new-hrms\HRMS-SaaS` (read only: never change it from MailPilot work) |
| Second source | Branch `archive/phase1-full` in this repository (earlier MailPilot, MySQL + multi-tenant) |
| Rules | [`coding-standards.md`](coding-standards.md) · [`ui-library.md`](ui-library.md) · [`../project_plan.md`](../project_plan.md) |

HRMS already has a working sign-in, roles and permissions, gateway, shared libraries, API contract, frontend shell and Ant Design screens. MailPilot reuses that work instead of inventing new patterns. This guide says **what to read, what to copy, what to change, and what to leave out**.

---

## 1. What to read first

| Order | HRMS file | Why |
|---|---|---|
| 1 | `docs/architecture/login-flow.md` | Full sign-in flow: PKCE, sign-in page, tokens, silent renewal, sign-out, gateway and service checks, tables |
| 2 | `docs/architecture/permission-catalog.md` | Permission format, catalog, default roles |
| 3 | `coding strands.md` | The standards MailPilot's [`coding-standards.md`](coding-standards.md) is based on |
| 4 | `docs/adr/0004-api-standard.md` | Response, error and paging contract |
| 5 | `docs/adr/0003-event-driven-communication.md` | Outbox + signed HTTP push, no broker |
| 6 | `docs/adr/0009-authentication-hrms-issued-tokens.md` | Why the app issues its own tokens |
| 7 | `docs/claude-notes/frontend-ui-standard.md` | The expected UI quality (Ant Design 6, server-side tables, browser testing) |
| 8 | `docs/claude-notes/local-dev-gotchas.md` | Local setup problems already solved |
| 9 | `docs/design/table-template.sql` | Table template (convert to PostgreSQL, section 5) |

---

## 2. Where each MailPilot piece comes from

### 2.1 Backend

| MailPilot | Copy from HRMS | Action |
|---|---|---|
| `backend/pom.xml`, `mvnw`, `config/checkstyle` | `backend/pom.xml`, `backend/mvnw*`, `backend/config/checkstyle` | Copy; rename group to `com.mailpilot`; swap the MySQL driver for PostgreSQL; remove modules MailPilot doesn't have |
| `platform-libs/common-web` | `platform-libs/common-web` | Copy; rename packages; keep `ApiResponse`, errors, `@QuerySpec`, `UuidV7`, `CorrelationIdFilter`, `TraceIds`; translate PostgreSQL error codes (`23505`, `40P01`, `40001`) |
| `platform-libs/common-security` | `platform-libs/common-security` | Copy; **remove** tenant and support-access parts (`X-Tenant-Id`, `TENANT_MISMATCH`, `platform.*` user-type rule); keep JWT converter, `IdentityConsistencyFilter` (user only), `@RequiresPermission`, `PermissionInterceptor`; add the `OWN` scope helper and access-denied logging |
| `platform-libs/common-audit` | `platform-libs/common-audit` | Copy; use `AuditedEntity` only (drop `TenantAuditedEntity`) |
| `platform-libs/common-events` | `platform-libs/common-events` | Copy; convert the outbox SQL to PostgreSQL; claim rows with `FOR UPDATE SKIP LOCKED`; remove tenant context from events |
| `platform-libs/common-test` | `platform-libs/common-test` | Copy; Testcontainers PostgreSQL instead of local MySQL; `@MailPilotIntegrationTest`; drop tenant helpers and the cross-tenant rule |
| `platform-libs/common-storage` | not in HRMS (HRMS uses S3) | **New**: `FileStorage` on local disk ([`coding-standards.md`](coding-standards.md) section 13) |
| `platform-libs/common-crypto` | `archive/phase1-full: backend/platform-libs/common-crypto` | Copy from the archive branch |
| — | `platform-libs/common-tenant` | **Do not copy** |
| `gateway` | `backend/gateway` | Copy `config/`, `error/`, `filter/` (`CorrelationIdFilter`, `AccessLogFilter`, `IdentityHeaderFilter` without the tenant header), `ratelimit/` (swap `InMemoryRateLimitStore` for Bucket4j on PostgreSQL). **Do not copy** `entitlements/` |
| `services/identity-service` | `services/identity-service` | Copy `authserver/infrastructure` (`AuthorizationServerConfig`, `LoginConfig`, `SessionMaxAgeFilter`, `SigningKeys`) and `account/` (`AccountService`, `UserAdminService`, `RoleService`, `InvitationService`, `PasswordResetService`, `SignInHistory`, `PermissionCatalog`, `RoleTemplates`, controllers, Thymeleaf templates). Changes in section 3 |
| `services/platform-service` | `services/platform-service` (settings parts), `services/audit-service`, `services/notification-service` | Copy settings, audit storage and notification patterns; **leave out** tenants, plans, subscriptions, billing |
| Other services (audience, content, campaign, delivery, …) | Shape of any HRMS service | New code, created by copying identity-service's structure ([`coding-standards.md`](coding-standards.md) 10.1) |
| `tools/dev-stack`, `tools/dev-mail`, `tools/dev-token` | `tools/dev-stack`, `tools/dev-mail`, `tools/dev-token` | Copy the idea; MailPilot uses docker-compose with PostgreSQL and Mailpit |
| `.github/workflows/ci.yml` | `.github/workflows/ci.yml` | Copy; PostgreSQL service instead of MySQL |

### 2.2 Frontend

| MailPilot | Copy from HRMS `frontend/` | Action |
|---|---|---|
| `package.json`, `vite.config.ts`, `tsconfig.json`, `eslint.config.js`, Prettier | same files | Copy; rename to `mailpilot-frontend`; add builder and chart packages later ([`ui-library.md`](ui-library.md) section 1) |
| `src/app/theme.ts`, `Providers.tsx`, `global.css` | same | Copy; `hrmsTheme` → `mailpilotTheme` |
| `src/app/shell/AppShell.tsx` | same | Copy; remove tenant, plan and support banners |
| `src/app/shell/navigation.ts` | same | Replace the items with the MailPilot sidebar ([`ui-library.md`](ui-library.md) section 5); remove `userType`, `module`, `needsEmployee` |
| `src/shared/api/client.ts`, `useApiQuery.ts` | same | Copy; remove the support-access event |
| `src/shared/auth/*` | same | Copy; client id `mailpilot-web`; remove `support.ts`, tenant and employee claims |
| `src/shared/ui/*`, `src/shared/hooks/*` | same | Copy; add MailPilot statuses to `StatusBadge` |
| `src/shared/settings/*` (locale, display settings) | same | Copy |
| — | `src/shared/entitlements/*`, `src/shared/branding/*` | **Do not copy** (plans and per-tenant branding) |
| `src/features/team/*` (users, roles, permissions) | `src/features/access/*` | Copy and adapt (section 3) |
| `src/features/audit/*` | `src/features/audit/*` | Copy and adapt |
| `src/features/settings/*` | `src/features/organization/*` (company profile), `src/features/settings/*` | Adapt the company profile screens |
| Every other feature | List and detail pages in `features/access` | Use as the pattern ([`ui-library.md`](ui-library.md) section 7) |

### 2.3 Earlier MailPilot code (`archive/phase1-full`)

Read with `git show archive/phase1-full:<path>`. Useful for: `common-crypto`, the MailPilot sign-in page styling, the frontend sign-in and home page, and earlier ADRs. Everything there is MySQL and multi-tenant, so apply sections 4 and 5 before using it.

---

## 3. Sign-in and access: HRMS vs MailPilot

| Area | HRMS | MailPilot |
|---|---|---|
| Users | `user_account` with `tenant_id`, `user_type` TENANT/PLATFORM, `employee_id` | No `tenant_id`, `user_type` or `employee_id`; adds `must_change_password` |
| Accounts | Tenant provisioning, invitations, joiner accounts | First Super Admin seeded at install; invitations only (`project_plan.md` D-09) |
| Roles | Per tenant (`tenant_key` generated column) | One set: `role.code` UNIQUE |
| Permissions | Code-only `PermissionCatalog` | Catalog in code **and** a `permission` table with status ACTIVE/INACTIVE, synced at startup |
| User-level permissions | None | `user_permission` with GRANT/DENY |
| Scopes | OWN, TEAM, DEPARTMENT, LOCATION, LEGAL_ENTITY, ALL | `OWN` and `ALL` |
| Token claims | `sub`, `user_type`, `tenant_id`, `employee_id`, `name`, `roles`, `perms`, `perm_scopes` | `sub`, `name`, `email`, `roles`, `perms`, `perm_scopes` |
| Sessions | Server session (in memory / database) | Spring Session JDBC in PostgreSQL; list and revoke |
| Logs | `sign_in_event` | `sign_in_event` + `access_event` (refused requests) + `permission_change` |
| Sign-in blocked when | User disabled or locked, tenant suspended | User disabled or locked |
| Support access | Platform staff into a tenant | Not needed |
| Gateway | Tenant header, entitlements, support filter | User header and rate limits only |

Steps F-02 and F-03 in [`../project_plan.md`](../project_plan.md) section 9 give the full MailPilot design.

---

## 4. Checklist: removing tenant code

Run this on **every** file copied from HRMS or the archive branch:

- [ ] No `tenant_id` / `tenantId` columns, fields, parameters, claims or headers.
- [ ] No `TenantContext`, `@TenantId`, `TenantAuditedEntity`, `@TenantSafeNativeQuery`, statement guard.
- [ ] No `X-Tenant-Id`, `TENANT_MISMATCH`, `TENANT_SUSPENDED`, `MODULE_NOT_ENTITLED`, `TENANT_READ_ONLY`.
- [ ] No `user_type` / `PLATFORM` vs `TENANT` branches; `platform.*` permissions become `system.*`.
- [ ] No entitlement or plan checks (usage limits come later in step S-02).
- [ ] No support-access code.
- [ ] Tests: cross-tenant cases removed; `OWN` scope cases added where the permission is scoped.
- [ ] Names: `hrms` → `mailpilot` everywhere (packages, properties `hrms.*` → `mailpilot.*`, client id, cookie and storage keys).

---

## 5. Checklist: MySQL to PostgreSQL

| MySQL (HRMS) | PostgreSQL (MailPilot) |
|---|---|
| `BINARY(16)` id | `uuid` |
| `DATETIME(6)` | `timestamptz` |
| `BOOLEAN` / `TINYINT(1)` | `boolean` |
| `DECIMAL(19,4)` | `numeric(19,4)` |
| `JSON` | `jsonb` |
| `TEXT` / `LONGTEXT`, `BLOB` | `text`, `bytea` |
| `ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 …` | remove |
| `UNIQUE KEY ux_name (col)` inside `CREATE TABLE` | `CONSTRAINT ux_name UNIQUE (col)` or `CREATE UNIQUE INDEX` |
| `KEY ix_name (col)` inside `CREATE TABLE` | separate `CREATE INDEX ix_name ON table (col)` |
| Generated column to make NULLs unique (`tenant_key`) | partial unique index (`WHERE … IS NULL`) or not needed |
| Case-insensitive collation for email | `CREATE UNIQUE INDEX … ON user_account (lower(email))` |
| `ON DUPLICATE KEY UPDATE` | `INSERT … ON CONFLICT (…) DO UPDATE` |
| `FOR UPDATE SKIP LOCKED` (MySQL 8) | same syntax |
| `NOW(6)`, `UTC_TIMESTAMP(6)` | `now()` (timestamptz) |
| `GET_LOCK()` | `pg_advisory_lock()` / `pg_try_advisory_xact_lock()` |
| Error 1062 duplicate | SQLSTATE `23505` |
| Error 1213 deadlock | SQLSTATE `40P01` |
| Hibernate `@JdbcTypeCode(SqlTypes.BINARY)` for UUID | plain `UUID` field (native `uuid`) |
| Spring Authorization Server MySQL schema | its PostgreSQL schema (`oauth2-authorization-schema.sql` with `text`/`bytea` columns) |
| `mysql-connector-j` | `org.postgresql:postgresql` |
| Testcontainers `MySQLContainer` | `PostgreSQLContainer("postgres:17")` |
| `spring.flyway` default history table | `spring.flyway.table: flyway_history_<service>`; one database for all services |

---

## 6. What not to copy at all

| HRMS part | Why |
|---|---|
| HR modules (core-hr, payroll, leave, attendance, recruitment, …) | Different product |
| `common-tenant`, entitlements, plans, subscriptions, billing, support access | No tenants, no billing |
| Keycloak data and `.tools/mysql*` folders | Not used |
| Kubernetes, Helm, Argo CD, Terraform (`deploy/`) | One server with docker-compose for now |
| SeaweedFS / S3 storage code | Local disk only |
| Any file under `.tools/` with keys, documents or personal data | Never copy data or secrets between projects |

---

## 7. How to work with the reference

1. **Before each step**, look up the HRMS (and archive) code for the same feature, using section 2 of this guide.
2. **Copy, then adapt** with the checklists in sections 4 and 5. Keep HRMS's structure and naming unless this guide says otherwise.
3. **Never edit HRMS** from MailPilot work. It is a reference only.
4. **Record new patterns.** If MailPilot needs something HRMS doesn't have (local storage, user-level permissions, email sending), add it to [`coding-standards.md`](coding-standards.md) or [`ui-library.md`](ui-library.md) so later steps follow it.
5. **Check the result** against the [`coding-standards.md`](coding-standards.md) section 20 checklist before calling a step Done.
