# MailPilot — Module-by-Module Implementation Plan

| Item | Value |
|---|---|
| Product | MailPilot: multi-tenant, multi-user, subscription-based email marketing SaaS |
| Source of requirements | [`mailpilot_product_scope.md`](mailpilot_product_scope.md): 40 modules, 220 submodules |
| Architecture reference | [`project_strands_ref.md`](project_strands_ref.md) (read-only, never modified) |
| Architecture decisions | [`docs/adr/`](docs/adr/) (ADR 0001–0010) |
| Version | 1.5, 2026-12-06 |
| Status | Proposed for approval |

This plan replaces the earlier `project_plan.md`. Its content was cleared on 2026-12-06. The decisions it held are still in force; section 3 restates them, and the ADRs hold the detail.

---

## Contents

1. [How this plan works](#1-how-this-plan-works)
2. [Scope analysis](#2-scope-analysis) (incl. 2.4 tenancy and role model)
3. [Decisions in force](#3-decisions-in-force)
4. [Architecture and services](#4-architecture-and-services)
5. [Module catalogue: submodules, owners, dependencies, integrations](#5-module-catalogue)
6. [Dependency analysis](#6-dependency-analysis)
7. [External integrations and prerequisites](#7-external-integrations-and-prerequisites)
8. [Implementation sequence (the build order)](#8-implementation-sequence)
9. [Completion and validation gate for every step](#9-completion-and-validation-gate)
10. [Releases and stage exit criteria](#10-releases-and-stage-exit-criteria)
11. [Cross-module product rules and where they are enforced](#11-cross-module-product-rules)
12. [Open decisions and requirement gaps](#12-open-decisions-and-requirement-gaps)
13. [Risks](#13-risks)
14. [Current status and next step](#14-current-status-and-next-step)
15. [Change log](#15-change-log)
16. [Appendix A — Build queue: every submodule in order](#appendix-a--build-queue-every-submodule-in-order)

---

## 1. How this plan works

1. **One step at a time.** Section 8 lists every step in build order. A step is one module, or a group of submodules of one module that belong together.
2. **Dependencies first.** A step starts only when every step it depends on is **Done**. Sections 5 and 6 show the dependencies, and section 8 repeats them per step.
3. **Done means proven.** A step is Done only when it passes the gate in section 9: built, tested, validated live and documented. Partial work is marked **Partial**, with what is missing.
4. **No skipped requirements.** Every submodule of the scope appears in section 5 and is assigned to a step in section 8. Anything deferred says where it goes.
5. **External prerequisites are tracked.** Steps that need a provider, account or business decision list it. Section 7 says when the decision is needed so it never blocks the sequence unexpectedly.
6. **Status legend:** ✅ Done · 🟡 Partial · ▶ Next · ⏳ Pending · 🔒 Blocked by an external prerequisite.

## 2. Scope analysis

### 2.1 Size

| Area | Modules | Submodules |
|---|---|---|
| Platform foundation | 1–5 | 28 |
| Dashboard and audience | 6–10 | 30 |
| Email marketing | 11–16 | 45 |
| Engagement and growth | 17–21 | 29 |
| Insights | 22–24 | 19 |
| Platform capabilities | 25–31 | 30 |
| Operations and governance | 32–40 | 39 |
| **Total** | **40** | **220** |

The scope's overview groups modules differently from its headings (for example, "06–10 Audience" while Module 6 is the Dashboard). This plan follows the module headings and numbers (G-22).

### 2.2 What the scope asks for first

- Scope §5 recommends 11 phases.
- Scope §8 defines the first commercial release (MVP) as Phases 1–5. The core journey is: register, verify domain, import contacts, create groups and segments, build an email, test and approve, send in bulk, track opens, clicks, replies and bounces, manage replies, analyse.

This plan keeps that order and makes each phase a **stage** of module steps.

### 2.3 Key domain concepts kept separate (scope §3)

| Concept | Meaning | Owned by |
|---|---|---|
| Contact | One recipient | audience |
| Contact group (7.8) | Manually chosen contacts | audience |
| Contact list (8.2) | Organised collection, subscription-style | audience |
| Tag (8.3) | Label on a contact | audience |
| Static / dynamic segment (8.4) | Fixed snapshot / rule-based set | audience |
| Distribution group (8.7) | Combination of lists, groups and segments with includes and excludes | audience |
| Audience (8.1) | Not a separate entity (D-07): the workspace's contact base plus saved recipient sources | audience |
| Campaign (11) | Content and sending configuration | campaign |
| Bulk send (11.4) | Resolve sources → dedupe → remove ineligible → queue | campaign + delivery |

### 2.4 Tenancy and role model (who manages what)

**One registration = one company.** In MailPilot, *tenant* and *organisation* mean the same thing: one subscribing company. It is the isolation and billing boundary.

```
MailPilot platform ── Platform staff: Platform super admin · Platform operator · Platform finance
 │                    Console /platform (separate sign-in client). Manage ALL companies:
 │                    suspend/reactivate/close, change plan, plans, platform users, global settings.
 │
 ├── Tenant = Organisation "Acme Retail"        ← created when someone registers (B-04)
 │     ├── Owner  (the person who registered)    → manages everything inside Acme only
 │     ├── Admin                                 → as Owner, except ownership transfer and closing the account
 │     ├── Marketing manager · Campaign manager · Content designer · Analyst · Viewer · custom roles
 │     ├── Teams (groups of people)
 │     └── Workspaces: "Main" (created automatically) + more within the plan limit
 │            └── contacts, lists, groups, segments, campaigns, templates, assets, reports
 │
 └── Tenant "Blue Bakery" ── its own Owner, people and workspaces; fully separate from Acme
```

| Who | Where | Can | Cannot |
|---|---|---|---|
| **Owner** (company) | Company app | Everything inside their own company: profile and settings, workspaces, people and invitations, roles (default and custom), teams, security, subscription and usage, and every marketing feature as it is built. The Owner role holds every company permission, so new modules are covered automatically. | See or change any other company; change plan definitions; suspend companies |
| **Admin** (company) | Company app | Same as Owner | Transfer ownership, close the account (B-08 / Billing track); deactivate an Owner or reset an Owner's two-step sign-in |
| Other company roles | Company app | Only their role's permissions, optionally limited to workspaces (temporary access supported) | Anything outside their permissions |
| **Platform super admin** (MailPilot staff) | Platform console | All platform permissions: companies, plans, platform users, global settings, finance, risk | Act inside a company as one of its users (support access needs the company's consent: 34.4 / 36.4) |
| Platform operator | Platform console | Companies, plans, sending, risk, support access | Platform users, global settings |
| Platform finance | Platform console | Read companies; finance views and actions | Change companies or plans |

Rules that always hold:

- The person who registers becomes the company's **Owner**. A company always keeps at least one active Owner.
- "Super admin" refers only to MailPilot staff. Inside a company the top role is **Owner**, to avoid confusing the two.
- One sign-in address for everyone. Company people land in the company app, staff in the console (D-11). A staff account cannot use the company app, and a company account cannot use the console.
- Company boundaries are enforced in the database (`@TenantId`, SQL tenant guard) and on every request (tenant bound from the token), not only in the screens.
- MailPilot staff themselves have no company (`tenant_id` empty) and are invited from the console (1.4).

## 3. Decisions in force

These were approved earlier and are already implemented where the code exists. Changing one needs a new ADR and a change-log entry.

| Id | Topic | Decision |
|---|---|---|
| D-01 | Service granularity | Coarse-grained services per capability domain, each internally modular. Reference layout. |
| D-02 | Identity provider | Own Spring Authorization Server (OAuth2/OIDC, PKCE, JWT). |
| D-03 | Tenant isolation | Shared schema with `tenant_id` + Hibernate `@TenantId` + SQL tenant guard (MySQL has no row-level security). |
| D-04 | Messaging | RabbitMQ for work queues and domain events; outbox relay. Locally, a signed HTTP event transport replaces the broker. Kafka only if volume requires it. |
| D-05 | Heavy SQL | Spring Data JPA for CRUD; `JdbcClient` for segment resolution, bulk inserts and analytics. |
| D-06 | Email builder | GrapesJS (BSD) with the MJML plugin, wrapped in React; MJML compiled server-side by an internal render service. |
| D-07 | "Audience" entity | No separate entity (G-02). |
| D-08 | Personalisation | Liquid via Liqp (sandboxed, strict variables, auto-escaping). |
| D-09 | Payment gateway | Razorpay for INR/GST; Stripe if multi-currency global billing becomes a priority. **To confirm before the Billing track.** |
| D-10 | Analytics store | MySQL rollup tables (+ read replica) in Release 1; ClickHouse evaluated if event volume exceeds the design targets. |
| D-11 | Super Admin UI | Same frontend codebase, separate route tree `/platform/**`, separate OAuth client `mailpilot-admin`. One sign-in address: people are sent to the app that matches their account. |
| D-12 | Cloud provider | AWS (SES, RDS/Aurora MySQL, ElastiCache, Amazon MQ or self-managed RabbitMQ, S3, KMS). |
| D-13 | AI provider | Decided at Phase 9 entry; provider-agnostic `AiGateway` port. |
| D-14 | Public API keys | `Authorization: Bearer mp_live_<key>`; the gateway exchanges the key for a short-lived JWT, so services only see JWTs. |
| D-15 | E2E browser tests | Playwright (TypeScript). |
| CR-001 | Database | MySQL 8 (ADR 0009), `BINARY(16)` UUID v7 keys, Flyway migrations. |
| ADR 0010 | Field encryption | Envelope encryption (common-crypto) for secrets and sensitive fields. |
| CL-0.13 | MFA | TOTP MFA is built and tested but **switched off until the project end** (`MP_MFA_ENABLED`, `VITE_FEATURE_MFA`). It must be switched on before release: plan 9.1 requires MFA for platform operators. |

## 4. Architecture and services

### 4.1 Stack

| Layer | Technology |
|---|---|
| Frontend | React + TypeScript (Vite), Ant Design, oidc-client-ts |
| Backend | Java 21, Spring Boot 3.5, Spring Security, Spring Authorization Server, Thymeleaf (sign-in pages) |
| Database | MySQL 8 (one schema per service), Flyway |
| Cache / locks / rate limits | Redis |
| Messaging | RabbitMQ + transactional outbox (HTTP transport locally) |
| Email providers | Amazon SES first; SMTP; SendGrid and Mailgun as additional providers |
| File storage | S3-compatible (common-storage) |
| Observability | Micrometer, Prometheus, Grafana, structured JSON logs, trace ids |
| API docs | OpenAPI |
| Delivery | Docker, Kubernetes (Helm), Terraform; CI quality gates |

### 4.2 Services

| Service | Owns modules | Local port | Status |
|---|---|---|---|
| gateway | Routing, JWT validation, rate limits, entitlement checks, API-key exchange | 9080 | ✅ running |
| platform-service | 1, 2 (2.4 → delivery), 5, 35, 40 | 9082 | ✅ running |
| identity-service | 3, 4, 25.1 (API keys), 36 (policies) | 9083 | ✅ running |
| hello-service | Phase 0 sample endpoint | 9085 | ✅ running |
| notification-service | 28 (platform emails, in-app notifications) | 9090 | ✅ running |
| audit-service | 36.2 audit storage and search, 28.4 activity | 9091 | ✅ running |
| audience-service | 7, 8, 9, 39, suppression lists, recipient eligibility | assigned at creation | ⏳ |
| asset-service | 30 | assigned at creation | ⏳ |
| render-service | MJML → HTML, previews | assigned at creation | ⏳ |
| campaign-service | 11, 12, 13, 27, 37, 38 | assigned at creation | ⏳ |
| delivery-service | 14, 16, 20, 2.4 domains | assigned at creation | ⏳ |
| engagement-service | 15, 19, 9.2 pages | assigned at creation | ⏳ |
| analytics-service | 6, 22, 23, 10 (scores) | assigned at creation | ⏳ |
| forms-service | 18 | assigned at creation | ⏳ |
| automation-service | 17 | assigned at creation | ⏳ |
| integration-service | 25.2–25.4, 26 | assigned at creation | ⏳ |
| crm-service | 24 | assigned at creation | ⏳ |
| ai-service | 29 | assigned at creation | ⏳ |
| channel-service | 21 | assigned at creation | ⏳ |
| support-service | 34 | assigned at creation | ⏳ |

Every service follows the same internal layout: `api → application → domain`, enforced by architecture tests. The api layer never uses repositories.

## 5. Module catalogue

For each module: its submodules, the owning service, the modules it **depends on** (must exist first), the external **integrations** it needs, and the **step** in section 8 that builds each submodule.

### Module 1 — Platform Administration (Super Admin)
Service: platform, identity · Depends on: 3, 4, 5 · Integrations: none (1.6 uses the payment gateway)

| Sub | Name | Step | Status |
|---|---|---|---|
| 1.1 | Super Admin Dashboard | G-11 | ⏳ |
| 1.2 | Tenant Administration | B-07 | ✅ |
| 1.3 | Plan and Feature Management | B-07 | ✅ |
| 1.4 | Platform User Management | B-07 | ✅ |
| 1.5 | Global Configuration | B-07 · M-08 (maintenance mode, feature flags) | 🟡 (core done) |
| 1.6 | Revenue and Finance | C-04 | ⏳ |
| 1.7 | Abuse and Risk Management | F-07 (basic), M-09 (advanced) | ⏳ |

### Module 2 — Tenant and Organization Management
Service: platform (2.4 → delivery) · Depends on: 3

| Sub | Name | Step | Status |
|---|---|---|---|
| 2.1 | Organization Management | B-02 | ✅ |
| 2.2 | Workspace Management | B-02 | ✅ |
| 2.3 | Tenant Settings | B-08 (logo with the media library at E-01; sender address used once verified at F-01) | ✅ |
| 2.4 | Domain Management | F-01 | ⏳ |
| 2.5 | Tenant Usage Management | B-09 | ✅ |
| 2.6 | Multiple Brand Management | M-03 | ⏳ |

### Module 3 — Authentication and Security
Service: identity · Depends on: — · Integrations: CAPTCHA (sign-up), SSO IdPs (3.4)

| Sub | Name | Step | Status |
|---|---|---|---|
| 3.1 | Authentication | B-01 | ✅ (MFA built, switched off: CL-0.13) |
| 3.2 | Authorization | B-01 | ✅ |
| 3.3 | Security Management | B-01 · B-08 (active sessions, new-device sign-in alerts) | ✅ (MFA policy switched off until release) |
| 3.4 | Advanced Security (SSO, IP rules) | M-04 | ⏳ |

### Module 4 — User, Team and Permission Management
Service: identity · Depends on: 3

| Sub | Name | Step | Status |
|---|---|---|---|
| 4.1 | User Management | B-03 | ✅ |
| 4.2 | Default Roles | B-03 | ✅ |
| 4.3 | Permission Management | B-03 | ✅ |
| 4.4 | Team Management | B-03 | ✅ |
| 4.5 | Advanced Access Control | M-04 | ⏳ |

### Module 5 — Subscription, Billing and Payment
Service: platform · Depends on: 1, 2 · Integrations: payment gateway (D-09), GST invoicing rules (G-07)

| Sub | Name | Step | Status |
|---|---|---|---|
| 5.1 | Subscription Management | B-06 (trial, plan assignment) ✅ · C-01 (upgrade, renew, cancel, grace) | 🟡 |
| 5.2 | Billing Management | C-02 | ⏳ |
| 5.3 | Payment Management | C-03 | 🔒 D-09 |
| 5.4 | Usage-Based Billing | I-05 | ⏳ |
| 5.5 | Promotions | C-05 | ⏳ |
| 5.6 | Usage and Quota Enforcement | B-09 · D-01 (contacts) · E-01 (storage) · F-03 (emails sent) | ✅ (mechanism; each owner wires its metric) |

### Module 6 — Dashboard and Home
Service: analytics · Depends on: 15, 22

| Sub | Name | Step | Status |
|---|---|---|---|
| 6.1 | Marketing Dashboard | G-08 | ⏳ |
| 6.2 | Campaign Overview | G-08 | ⏳ |
| 6.3 | Audience Overview | G-08 | ⏳ |
| 6.4 | Analytics Widgets | H-06 | ⏳ |
| 6.5 | Dashboard Customization | H-06 | ⏳ |

### Module 7 — Contact Management
Service: audience · Depends on: 2, 4, 9 · Integrations: file storage; optional email-validation provider (7.7)

| Sub | Name | Step | Status |
|---|---|---|---|
| 7.1 | Contact Management | D-01 | ⏳ |
| 7.2 | Contact Import | D-04 | ⏳ |
| 7.3 | Contact Export | D-05 | ⏳ |
| 7.4 | Contact Attributes | D-01 | ⏳ |
| 7.5 | Contact Activity | D-09 (timeline frame), G-04 (engagement events) | ⏳ |
| 7.6 | Contact Lifecycle | D-09 | ⏳ |
| 7.7 | Contact Validation | D-03 | ⏳ |
| 7.8 | Contact Groups / Email Groups | D-06 | ⏳ |
| 7.9 | Contact Merge and Data Cleanup | H-10 | ⏳ |

### Module 8 — Audience, Lists, Tags and Segmentation
Service: audience · Depends on: 7

| Sub | Name | Step | Status |
|---|---|---|---|
| 8.1 | Audience Management (D-07: workspace contact base + statistics) | D-08 | ⏳ |
| 8.2 | Contact Lists | D-06 | ⏳ |
| 8.3 | Tags Management | D-06 | ⏳ |
| 8.4 | Segmentation | D-07 | ⏳ |
| 8.5 | Segment Conditions | D-07 (attributes, tags, lists, dates) · G-06 (opens, clicks, engagement) · J-04 (purchases, website, custom events) | ⏳ |
| 8.6 | Audience Insights | H-10 | ⏳ |
| 8.7 | Distribution Groups | D-08 | ⏳ |
| 8.8 | Audience Suppression and Exclusion | D-08 | ⏳ |

### Module 9 — Consent and Preference Management
Service: audience (9.2 pages: engagement) · Depends on: 7 (data model built together with D-01/D-02)

| Sub | Name | Step | Status |
|---|---|---|---|
| 9.1 | Consent Collection | D-02 | ⏳ |
| 9.2 | Subscription Center | G-05 | ⏳ |
| 9.3 | Unsubscribe Management | D-02 (records, global/list) · F-03 (one-click header and link) | ⏳ |
| 9.4 | Consent Validation | D-10 | ⏳ |

### Module 10 — Contact Intelligence and Data Enrichment
Service: analytics, audience · Depends on: 15, 22 · Integrations: permitted enrichment sources

| Sub | Name | Step | Status |
|---|---|---|---|
| 10.1 | Contact Scoring | K-04 | ⏳ |
| 10.2 | Contact Enrichment | K-04 | ⏳ |
| 10.3 | Behavioral Intelligence | K-04 | ⏳ |
| 10.4 | Lifecycle Intelligence | K-04 | ⏳ |

### Module 11 — Campaign Management
Service: campaign (+ delivery for 11.4) · Depends on: 8, 12, 16.1 (for real sending)

| Sub | Name | Step | Status |
|---|---|---|---|
| 11.1 | Campaign Creation | E-04 | ⏳ |
| 11.2 | Campaign Types | E-04 | ⏳ |
| 11.3 | Campaign Recipients | E-04 | ⏳ |
| 11.4 | Bulk Email and Group Sending | F-04 | ⏳ |
| 11.5 | Sender Configuration | E-03 | ⏳ |
| 11.6 | Email Configuration | E-04 | ⏳ |
| 11.7 | Campaign Scheduling | E-07 (now, scheduled, time zone) · H-07 (local time, recurring) · K-02 (best time) | ⏳ |
| 11.8 | Campaign Workflow | E-04 | ⏳ |
| 11.9 | Campaign Approval | E-05 | ⏳ |
| 11.10 | Campaign Testing | E-06 (preview, checks) · F-03 (real test send) | ⏳ |
| 11.11 | Campaign Cloning and Reuse | E-04 | ⏳ |

### Module 12 — Email Builder and Template Management
Service: campaign, render, asset · Depends on: 30.1 · Integrations: email-client preview service (12.7, G-10)

| Sub | Name | Step | Status |
|---|---|---|---|
| 12.1 | Drag-and-Drop Builder | E-02 | ⏳ |
| 12.2 | Content Blocks | E-02 | ⏳ |
| 12.3 | Design Settings | E-02 | ⏳ |
| 12.4 | Template Management | E-02 | ⏳ |
| 12.5 | HTML Editor | E-02 | ⏳ |
| 12.6 | Personalization | E-02 | ⏳ |
| 12.7 | Responsive Testing | H-08 | 🔒 G-10 |
| 12.8 | Reusable Content Blocks | H-08 | ⏳ |

### Module 13 — Campaign Testing and Optimization
Service: campaign · Depends on: 11, 15 · Integrations: spam-check engine (G-18)

| Sub | Name | Step | Status |
|---|---|---|---|
| 13.1 | A/B Testing | K-01 | ⏳ |
| 13.2 | Campaign Preflight | E-06 | ⏳ |
| 13.3 | Send-Time Optimization | K-02 | ⏳ |
| 13.4 | Campaign Experimentation | K-01 | ⏳ |

### Module 14 — Email Sending Engine
Service: delivery · Depends on: 11, 16.1, 5.6, 9 · Integrations: Amazon SES, SMTP, SendGrid, Mailgun

| Sub | Name | Step | Status |
|---|---|---|---|
| 14.1 | Sending Management | F-03 | ⏳ |
| 14.2 | Queue Management | F-03 | ⏳ |
| 14.3 | Email Worker Management | F-03 | ⏳ |
| 14.4 | Sending Optimization | F-03 | ⏳ |
| 14.5 | Email Provider Management | F-02 | ⏳ |
| 14.6 | Sending Logs | F-03 | ⏳ |
| 14.7 | Campaign Recovery | F-05 | ⏳ |
| 14.8 | Sending Infrastructure Controls | F-03 (quotas, domain limits, backpressure) · H-03 (IP pools, warm-up, failover) | ⏳ |

### Module 15 — Email Tracking and Recipient Engagement
Service: engagement · Depends on: 14 · Integrations: inbound mail (MX, G-12), TLS for custom tracking domains (G-13)

| Sub | Name | Step | Status |
|---|---|---|---|
| 15.1 | Email Open Tracking | G-01 | ⏳ |
| 15.2 | Link Click Tracking | G-01 | ⏳ |
| 15.3 | Reply Tracking | G-03 | 🔒 G-12 |
| 15.4 | Recipient Engagement | G-04 | ⏳ |
| 15.5 | Engagement Timeline | G-04 | ⏳ |
| 15.6 | Tracking Configuration | G-01 (custom tracking domain → H-03) | ⏳ |
| 15.7 | Tracking Accuracy and Filtering | G-02 | ⏳ |

### Module 16 — Email Deliverability and Sender Reputation
Service: delivery · Depends on: 2.4, 14 · Integrations: DNS lookups, provider bounce/complaint webhooks, blocklists, inbox-placement tools

| Sub | Name | Step | Status |
|---|---|---|---|
| 16.1 | Sending Domain | F-01 | ⏳ |
| 16.2 | Sender Reputation | H-03 | ⏳ |
| 16.3 | Bounce Management | F-06 | ⏳ |
| 16.4 | Spam Complaint Management | F-06 | ⏳ |
| 16.5 | Suppression Management | D-02 (lists) · F-06 (automatic from bounces and complaints) | ⏳ |
| 16.6 | Deliverability Testing | E-06 (content) · F-01 (DNS, authentication) | ⏳ |
| 16.7 | Advanced Deliverability | H-03 | ⏳ |

### Module 17 — Marketing Automation and Customer Journeys
Service: automation · Depends on: 14, 15, 8, 18

| Sub | Name | Step | Status |
|---|---|---|---|
| 17.1 | Automation Management | J-01 | ⏳ |
| 17.2 | Workflow Builder | J-01 | ⏳ |
| 17.3 | Triggers | J-01 | ⏳ |
| 17.4 | Conditions | J-01 | ⏳ |
| 17.5 | Actions | J-01 | ⏳ |
| 17.6 | Automation Templates | J-01 | ⏳ |
| 17.7 | Journey Analytics | J-01 | ⏳ |
| 17.8 | Automation Safety – Added | J-01 | ⏳ |

### Module 18 — Forms and Landing Pages
Service: forms · Depends on: 9, 30 · Integrations: CAPTCHA, custom domains (landing pages)

| Sub | Name | Step | Status |
|---|---|---|---|
| 18.1 | Form Builder | I-02 | ⏳ |
| 18.2 | Form Configuration | I-02 | ⏳ |
| 18.3 | Form Publishing | I-02 | ⏳ |
| 18.4 | Landing Page Builder | I-02 | ⏳ |
| 18.5 | Form Analytics | I-02 | ⏳ |

### Module 19 — Inbox and Reply Management
Service: engagement · Depends on: 15.3, 4.4

| Sub | Name | Step | Status |
|---|---|---|---|
| 19.1 | Shared Inbox | H-01 | ⏳ |
| 19.2 | Conversation Management | H-01 | ⏳ |
| 19.3 | Reply Assignment | H-01 | ⏳ |
| 19.4 | Reply Handling | H-01 | ⏳ |
| 19.5 | Automatic Classification | H-01 | ⏳ |
| 19.6 | Inbox Analytics | H-01 | ⏳ |

### Module 20 — Transactional Email Management
Service: delivery · Depends on: 14, 25.1 · Integrations: SMTP relay endpoint

| Sub | Name | Step | Status |
|---|---|---|---|
| 20.1 | Transactional Email | I-04 | ⏳ |
| 20.2 | SMTP Management | I-04 | ⏳ |
| 20.3 | Transactional API | I-04 | ⏳ |
| 20.4 | Transactional Templates | I-04 | ⏳ |
| 20.5 | Transactional Logs | I-04 | ⏳ |
| 20.6 | Transactional Webhooks – Added | I-04 | ⏳ |

### Module 21 — Multi-Channel Marketing
Service: channel · Depends on: 17, 9 · Integrations: SMS gateway + Indian DLT (G-20), WhatsApp Business API, push (FCM/APNs)

| Sub | Name | Step | Status |
|---|---|---|---|
| 21.1 | SMS Marketing | L-01 | 🔒 G-20 |
| 21.2 | WhatsApp Marketing | L-02 | 🔒 G-20 |
| 21.3 | Push Notifications | L-03 | ⏳ |
| 21.4 | Omnichannel Automation | L-04 | ⏳ |

### Module 22 — Analytics and Reporting
Service: analytics · Depends on: 15

| Sub | Name | Step | Status |
|---|---|---|---|
| 22.1 | Campaign Analytics | G-07 | ⏳ |
| 22.2 | Engagement Analytics | G-07 | ⏳ |
| 22.3 | Link Analytics | G-07 | ⏳ |
| 22.4 | Reply Analytics | G-07 | ⏳ |
| 22.5 | Geographic Analytics | G-07 | ⏳ |
| 22.6 | Device Analytics | G-07 | ⏳ |
| 22.7 | Revenue Analytics | M-01 | ⏳ |
| 22.8 | Reports | G-07 | ⏳ |
| 22.9 | Report Export | G-07 | ⏳ |
| 22.10 | Advanced Analytics | H-06 | ⏳ |

### Module 23 — Customer Journey and Attribution
Service: analytics · Depends on: 22, 18, 26, 21

| Sub | Name | Step | Status |
|---|---|---|---|
| 23.1 | Customer Journey | M-01 | ⏳ |
| 23.2 | Conversion Tracking | M-01 | ⏳ |
| 23.3 | Attribution | M-01 | ⏳ |
| 23.4 | Funnel Analysis | M-01 | ⏳ |

### Module 24 — CRM and Lead Management
Service: crm · Depends on: 7, 15

| Sub | Name | Step | Status |
|---|---|---|---|
| 24.1 | Customer Profiles | K-05 | ⏳ |
| 24.2 | Company Management | K-05 | ⏳ |
| 24.3 | Deal Management | K-05 | ⏳ |
| 24.4 | Customer Engagement | K-05 | ⏳ |
| 24.5 | Lead Management | K-05 | ⏳ |

### Module 25 — API, Webhooks and Developer Platform
Service: identity (keys), integration, gateway · Depends on: 3 and every public resource

| Sub | Name | Step | Status |
|---|---|---|---|
| 25.1 | API Management (keys, scopes, rate limits) | I-03 | ⏳ |
| 25.2 | Webhook Management | J-02 | ⏳ |
| 25.3 | Developer Tools (docs, sandbox, logs) | J-02 | ⏳ |
| 25.4 | API Reliability (idempotency keys, versioning) | J-02 | ⏳ |

### Module 26 — Third-Party Integrations
Service: integration · Depends on: 25 · Integrations: Shopify, WooCommerce, Magento, Salesforce, HubSpot, Zoho CRM, Microsoft Dynamics, WordPress, Google Sheets, Zapier, Make, Power Automate

| Sub | Name | Step | Status |
|---|---|---|---|
| 26.5 | Integration Management (OAuth connect, health, sync history) | J-03 | ⏳ |
| 26.4 | Data Synchronization (mapping, scheduled/real-time, errors) | J-03 | ⏳ |
| 26.3 | Productivity (Zapier, Google Sheets, WordPress, Make, Power Automate) | J-03 | ⏳ |
| 26.1 | E-commerce (Shopify, WooCommerce, Magento, custom) | J-04 | ⏳ |
| 26.2 | CRM (HubSpot, Zoho, Salesforce, Dynamics, custom) | M-02 | ⏳ |

### Module 27 — Team Collaboration and Campaign Approval
Service: campaign · Depends on: 11, 4

| Sub | Name | Step | Status |
|---|---|---|---|
| 27.1 | Collaboration (comments, mentions) | H-09 | ⏳ |
| 27.2 | Approval Workflow | E-05 | ⏳ |
| 27.3 | Content Versioning | E-05 | ⏳ |
| 27.4 | Shared Resources | H-09 | ⏳ |

### Module 28 — Notifications and Activity Center
Service: notification, audit · Depends on: 4

| Sub | Name | Step | Status |
|---|---|---|---|
| 28.1 | In-App Notifications | G-09 | ⏳ |
| 28.2 | Email Notifications | B-05 | ✅ (verification, invitation, password reset, MFA disabled; more per module) |
| 28.3 | Notification Settings | H-09 | ⏳ |
| 28.4 | Activity Management | H-09 | ⏳ |

### Module 29 — AI Marketing Assistant
Service: ai · Depends on: 12, 22 · Integrations: AI provider (D-13, G-19)

| Sub | Name | Step | Status |
|---|---|---|---|
| 29.1 | AI Content Generation | K-06 | 🔒 D-13 |
| 29.2 | AI Campaign Assistant | K-06 | 🔒 D-13 |
| 29.3 | AI Audience Intelligence | K-06 | 🔒 D-13 |
| 29.4 | AI Design Assistant | K-06 | 🔒 D-13 |
| 29.5 | AI Analytics Assistant | K-06 | 🔒 D-13 |
| 29.6 | AI Safety Controls | K-06 | 🔒 D-13 |

### Module 30 — Asset and Media Library
Service: asset · Depends on: 5.6 (storage quota) · Integrations: S3-compatible storage, image processing, CDN

| Sub | Name | Step | Status |
|---|---|---|---|
| 30.1 | Media Management | E-01 | ⏳ |
| 30.2 | Asset Organization | I-01 | ⏳ |
| 30.3 | Asset Optimization | I-01 | ⏳ |
| 30.4 | Shared Assets | I-01 | ⏳ |

### Module 31 — Localization and Internationalization
Service: all · Depends on: —

| Sub | Name | Step | Status |
|---|---|---|---|
| 31.1 | Language Management | A-01 (framework) ✅ · H-11 (languages, G-14) | 🟡 |
| 31.2 | Regional Settings (time zone, locale, currency) | B-02 / B-07 ✅ · H-11 (formats everywhere) | 🟡 |
| 31.3 | International Campaigns | M-07 | ⏳ |

### Module 32 — Compliance and Privacy
Service: audience, platform · Depends on: 9, 16.5

| Sub | Name | Step | Status |
|---|---|---|---|
| 32.1 | Consent Management | D-02 | ⏳ |
| 32.2 | Unsubscribe Management | D-02 · F-03 | ⏳ |
| 32.3 | Privacy Management (access, deletion, export requests) | H-12 | ⏳ |
| 32.4 | Compliance Records | H-12 | ⏳ |
| 32.5 | Marketing Compliance (sender address, footer, CAN-SPAM/GDPR/DPDP rules) | F-03 | ⏳ |
| 32.6 | Data Governance (retention, residency G-08/G-24) | M-06 | ⏳ |

### Module 33 — System Monitoring, Logging and Technical Operations
Service: all · Depends on: —

| Sub | Name | Step | Status |
|---|---|---|---|
| 33.1 | Application Monitoring | A-01 (baseline) · every step adds its metrics | 🟡 |
| 33.2 | Logging | A-01 (baseline) · every step adds its metrics | 🟡 |
| 33.3 | Exception Management | A-01 (baseline) · every step adds its metrics | 🟡 |
| 33.4 | Performance Monitoring | A-01 (baseline) · every step adds its metrics | 🟡 |
| 33.5 | Backup and Recovery | G-10 | ⏳ (RPO/RTO: G-16) |
| 33.6 | Operational Management (provider status, queue tools) | F-03 · G-10 | ⏳ |
| 33.7 | Observability (dashboards, alerts, tracing) | A-01 (baseline) · G-10 | 🟡 |
| 33.8 | Reliability and Capacity | G-10 (load tests before Release 1) | ⏳ |

### Module 34 — Customer Support and Help Center
Service: support, identity · Depends on: 4

| Sub | Name | Step | Status |
|---|---|---|---|
| 34.1 | Help Center | M-05 | ⏳ |
| 34.2 | Support Ticket Management | M-05 | ⏳ |
| 34.3 | Customer Feedback | M-05 | ⏳ |
| 34.4 | Support Diagnostics (consented support access) | H-12 | ⏳ |

### Module 35 — Product Onboarding and Customer Success
Service: platform · Depends on: 2, 7, 11, 16.1

| Sub | Name | Step | Status |
|---|---|---|---|
| 35.1 | Tenant Onboarding (sign-up → provisioning) | B-04 | ✅ |
| 35.2 | Setup Checklist | G-09 | ⏳ |
| 35.3 | Interactive Guidance | M-05 | ⏳ |
| 35.4 | Customer Success (health score, churn signals) | M-05 | ⏳ |

### Module 36 — Platform Governance and Enterprise Controls
Service: identity, platform, audit · Depends on: 3, 4, 2

| Sub | Name | Step | Status |
|---|---|---|---|
| 36.1 | Enterprise Policies | M-04 | ⏳ |
| 36.2 | Audit and Governance | B-10 (audit ingestion and log) ✅ · M-04 (compliance reports, retention) | 🟡 (log done; compliance reports at M-04) |
| 36.3 | Enterprise Administration | M-04 | ⏳ |
| 36.4 | Support and Access Governance | M-04 | ⏳ |

### Module 37 — Campaign Calendar and Marketing Planning
Service: campaign · Depends on: 11, 17

| Sub | Name | Step | Status |
|---|---|---|---|
| 37.1 | Marketing Calendar | H-07 | ⏳ |
| 37.2 | Campaign Planning | H-07 | ⏳ |
| 37.3 | Team Calendar | H-07 | ⏳ |

### Module 38 — Template Marketplace and Shared Resource Center
Service: campaign · Depends on: 12

| Sub | Name | Step | Status |
|---|---|---|---|
| 38.1 | Template Marketplace (starter templates) | E-02 | ⏳ |
| 38.2 | Template Sharing | M-07 | ⏳ |
| 38.3 | Resource Center | M-07 | ⏳ |

### Module 39 — Data Import, Export and Migration Center
Service: audience · Depends on: 7, 12

| Sub | Name | Step | Status |
|---|---|---|---|
| 39.1 | Migration Management (from other email tools) | M-07 | ⏳ |
| 39.2 | Import Processing | D-04 | ⏳ |
| 39.3 | Export Processing | D-05 | ⏳ |
| 39.4 | Migration Monitoring | M-07 | ⏳ |

### Module 40 — Platform Marketplace and Add-on Management
Service: platform · Depends on: 5, 26

| Sub | Name | Step | Status |
|---|---|---|---|
| 40.1 | Add-on Management | M-08 | ⏳ |
| 40.2 | Feature Marketplace | M-08 | ⏳ |
| 40.3 | Partner Ecosystem | M-08 | ⏳ |

## 6. Dependency analysis

### 6.1 Dependency levels

A module can be built once every module in the levels above it (that it depends on) is built.

```
Level 0  Foundation (Phase 0), 31 framework, 33 baseline
Level 1  3 Authentication ─► 4 Users/Teams ─► 2 Org/Workspaces ─► 1 Platform console
         5.1 trial ─► 5.6 entitlements/usage ─► 36.2 audit
Level 2  9 Consent + 16.5 suppression lists ─► 7 Contacts ─► 8 Lists/Tags/Groups/Segments/Distribution
Level 3  30.1 Media ─► 12 Builder/Templates ─► 11 Campaigns ─► 27.2 Approval ─► 13.2 Preflight
Level 4  2.4/16.1 Domains ─► 14.5 Providers ─► 14 Sending engine ─► 11.4 Bulk send ─► 16.3/16.4 Bounces/Complaints
Level 5  15 Tracking ─► 22 Analytics ─► 6 Dashboard · 9.2 Subscription center · 15.3 Replies
         ════ Release 1 (MVP) ════
Level 6  19 Inbox · 16.2/16.7 Reputation · 37 Calendar · 27.1 Collaboration · 28.1/28.3/28.4
Level 7  30.2–30.4 · 18 Forms/Landing · 25.1 API keys ─► 20 Transactional
Level 8  17 Automation · 25.2–25.4 Webhooks/Dev · 26 Integrations
Level 9  13.1/13.3/13.4 Optimisation · 10 Intelligence · 24 CRM · 29 AI
Level 10 21 Multi-channel
Level 11 23 Attribution · 22.7 Revenue · 3.4/4.5/36 Enterprise · 2.6 Brands · 34 · 35.3/35.4 · 38.2/38.3 · 39.1/39.4 · 40
Parallel after Level 1: Billing track (5.1 full, 5.2, 5.3, 5.5, 1.6)
```

### 6.2 Critical path to Release 1

`Auth → Users → Org → Entitlements → Consent/Suppression → Contacts → Lists/Groups/Segments → Media → Builder → Campaigns → Approval/Preflight → Domains → Providers → Sending engine → Bulk send → Bounces → Tracking → Analytics → Dashboard → Release gate`

The longest external lead times on this path start early, while code work is still upstream:

- SES production access and domain setup (needed at F-01/F-02): **request during Stage D**.
- Inbound MX for replies (G-12, needed at G-03): **decide during Stage E**.
- Payment gateway account and KYC (D-09, needed for the Billing track): **start now**.

### 6.3 Why this order (key reasons)

| Rule | Consequence for the order |
|---|---|
| Never send to unsubscribed, suppressed or ineligible recipients | Consent, unsubscribe records and suppression lists (D-02) exist before contacts can be imported, and the eligibility check (D-10) exists before any sending step. |
| Verify sender domains before production sending | Domains (F-01) come before the sending engine goes live (F-03). |
| Apply tenant quotas and entitlements | Entitlements and reservations (B-09) come before contacts, assets and sending, which consume them. |
| Campaigns need content | Media (E-01) and builder (E-02) come before campaigns (E-04). |
| Reports need events | Tracking (Stage G) comes before analytics and the dashboard. |
| Engagement-based segments need engagement data | Segment conditions on opens and clicks are added in G-06, not D-07. |
| Automation reacts to events and forms | Automation (J-01) comes after tracking (G), forms (I-02) and sending (F). |
| Integrations use the public API | API keys (I-03) and webhooks (J-02) come before integrations (J-03). |

## 7. External integrations and prerequisites

| # | Prerequisite | Needed by step | Decide / obtain by | Owner | Status |
|---|---|---|---|---|---|
| P-01 | Amazon SES account, production access, configuration sets | F-01, F-02 | Start of Stage D | Product owner + DevOps | ⏳ |
| P-02 | Sending domain DNS access for tests (SPF, DKIM, DMARC) | F-01 | Stage E | DevOps | ⏳ |
| P-03 | SMTP / SendGrid / Mailgun accounts (secondary providers) | F-02 (adapters), H-03 (failover) | Stage E | Product owner | ⏳ |
| P-04 | Inbound mail domain + MX + processing (SES inbound or other), G-06, G-12 | G-03 | Stage E | Product owner + DevOps | ⏳ |
| P-05 | Tracking domain + TLS (default), custom tracking domains (G-13) | G-01, H-03 | Stage F | DevOps | ⏳ |
| P-06 | Payment gateway (D-09) account, KYC, webhooks; GST invoice rules (G-07) | C-01…C-05 | Before the Billing track | Product owner + finance | 🔒 |
| P-07 | CAPTCHA keys (sign-up, forms) | B-04 ✅ (optional locally), I-02 | Before Release 1 | DevOps | 🟡 |
| P-08 | Object storage (S3 bucket, CDN) | D-04, E-01 | Stage D | DevOps | ⏳ |
| P-09 | Spam-content check engine (G-18), e.g. SpamAssassin | E-06 | Stage E | Engineering | ⏳ |
| P-10 | Email-client preview service (G-10), e.g. Litmus / Email on Acid | H-08 | Stage H | Product owner | ⏳ |
| P-11 | Email-validation provider for 7.7 (optional; syntax/MX checks built in) | D-03 | Stage D | Product owner | ⏳ |
| P-12 | AI provider and data-processing terms (D-13, G-19) | K-06 | Stage K | Product owner + legal | ⏳ |
| P-13 | SMS gateway with Indian DLT registration, WhatsApp Business API, push (G-20) | L-01…L-03 | Stage L | Product owner | ⏳ |
| P-14 | Partner apps: Shopify, WooCommerce, Magento, HubSpot, Zoho, Salesforce, Dynamics, Google, Zapier, Make, Power Automate | J-03, J-04, M-02 | Stage J | Product owner | ⏳ |
| P-15 | SSO identity providers for testing (SAML/OIDC: Okta, Azure AD) | M-04 | Stage M | Engineering | ⏳ |
| P-16 | Non-functional targets (G-01), retention (G-08), RPO/RTO (G-16), residency (G-24) | G-10, M-06 | Before Release 1 | Product owner | ⏳ |

## 8. Implementation sequence

Steps run strictly in this order within a stage. The Billing track (Stage C) runs in parallel once Stage B is done. Each step must pass section 9 before the next one starts.

### Stage A — Engineering foundation (Phase 0)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| A-01 | Maven parent and platform-libs (web, security, tenant + SQL guard, audit, events/outbox, crypto, storage, ratelimit, test), gateway, service skeletons, frontend app shell, auth module, API client, i18n framework (31.1), logging/tracing baseline (33), local stack, dev tokens | — | 🟡 Done for local development. Open: CI pipeline gates, container images/Helm, Terraform, Grafana dashboards, RabbitMQ path verified end to end (locally the HTTP transport is used) |

### Stage B — Platform foundation (Phase 1)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| B-01 | **3.1–3.3** sign-up, email verification, login, lockout, password reset, sessions, logout, RBAC claims, TOTP MFA (switched off) | A-01 | ✅ |
| B-02 | **2.1, 2.2** organisation profile, workspaces (plan-limited), time zone/locale | B-01 | ✅ |
| B-03 | **4.1–4.4** people, invitations, default roles, custom roles and permission matrix, teams | B-01 | ✅ |
| B-04 | **35.1** sign-up → tenant provisioning saga (trial tenant, default workspace, owner role) | B-02, B-03 | ✅ |
| B-05 | **28.2** platform emails (verification, invitation, password reset, MFA disabled) | B-01 | ✅ |
| B-06 | **5.1 (trial part)** plans, trial subscription, plan assignment | B-02 | ✅ |
| B-07 | **1.2–1.5** platform console: companies, plans/limits/features, platform users, global settings | B-03, B-06 | ✅ |
| B-08 | **2.3, 3.3 remainder** tenant settings (defaults, sender footer address, compliance contact), active sessions list and sign-out of other sessions | B-02 | ✅ |
| B-09 | **5.6 + 2.5** entitlements and quotas: usage counters per tenant and cycle, reservation API (reserve/confirm/release), feature checks at the gateway, user/workspace/contact/storage/email limits, usage page (tenant) and usage view (console) | B-06 | ✅ (users and workspaces enforced now; contacts, storage and emails use the same API from D-01, E-01, F-03) |
| B-10 | **36.2 (ingestion)** audit-service: consume `AuditableActionPerformed`, store, search; audit log page for tenant admins (own company) and platform staff (all companies) | B-09 | ✅ |
| B-11 | **Phase 1 gate:** sign-up → verify → trial → invite with custom role → switch workspace; operator manages companies and plans; quotas enforced at the gateway and through reservations; cross-tenant test suite green | B-01…B-10 | ✅ |

### Stage C — Billing track (parallel after B-11)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| C-01 | **5.1 (full)** upgrade, downgrade, proration rules, renew, cancel, auto-renew, PAST_DUE → GRACE → restricted | B-11, P-06 | 🔒 |
| C-02 | **5.2** billing profile, GST invoices, invoice numbering, PDF, history | C-01 | 🔒 |
| C-03 | **5.3** payment methods, checkout, gateway webhooks (idempotent), refunds | C-01, P-06 | 🔒 |
| C-04 | **1.6** platform finance: revenue, invoices, refunds, tax, reconciliation reports | C-02, C-03 | 🔒 |
| C-05 | **5.5** coupons and promotions (basic) | C-03 | 🔒 |

### Stage D — Audience (Phase 2)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| D-01 | **7.1, 7.4** audience-service; contacts CRUD, profile, status, source, owner, history; standard and custom attributes; contact limit via B-09 | B-11 | ▶ **Next** |
| D-02 | **9.1, 9.3 (records), 16.5 (lists), 32.1, 32.2** consent records (source, time, purpose, version, history), double opt-in flow, unsubscribe records (global/list/campaign), tenant and global suppression lists with import/export | D-01 | ⏳ |
| D-03 | **7.7** validation: syntax, duplicates, domain/MX, disposable detection, quality score | D-01 | ⏳ |
| D-04 | **7.2, 39.2** import: CSV/Excel upload to storage, column mapping, preview, validation, duplicate handling, consent attestation (G-04), async job, error report, history | D-02, D-03, P-08 | ⏳ |
| D-05 | **7.3, 39.3** export: selected/filtered/all, async job, permissions, history | D-01 | ⏳ |
| D-06 | **8.3, 8.2, 7.8** tags (categories, bulk tagging), lists (move, duplicate, stats), contact groups (members, bulk add/remove, CSV group import, permissions, history) | D-04 | ⏳ |
| D-07 | **8.4, 8.5 (attribute conditions)** static and dynamic segments; conditions on attributes, location, sign-up date, tags, lists; preview, count, export | D-06 | ⏳ |
| D-08 | **8.7, 8.8, 8.1** distribution groups (include/exclude lists, groups, segments; preview count), exclusions, audience statistics | D-07 | ⏳ |
| D-09 | **7.6, 7.5 (frame)** lifecycle stages and transitions; contact timeline framework (fed by later events) | D-01 | ⏳ |
| D-10 | **9.4** recipient eligibility service: consent valid, not unsubscribed, not suppressed, not bounced/complained, region rules (G-03); used by every send | D-02, D-08 | ⏳ |
| D-11 | **Phase 2 gate:** 100k-contact import within targets; dedupe across sources; ineligible contacts never resolved as recipients; cross-tenant suite extended | D-01…D-10 | ⏳ |

### Stage E — Content, campaigns, approval (Phase 3)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| E-01 | **30.1** asset-service: upload, folders, image metadata, storage quota (B-09), public CDN URLs | D-11, P-08 | ⏳ |
| E-02 | **12.1–12.6, 38.1** render-service (MJML); GrapesJS builder with blocks, design settings, autosave, undo/redo, version history; template library with categories and starter templates; HTML editor with CSS inlining and validation; Liquid personalisation with fallbacks and conditional content | E-01 | ⏳ |
| E-03 | **11.5** sender profiles (name, email, reply-to, domain reference; sending blocked until the domain is verified in F-01) | E-02 | ⏳ |
| E-04 | **11.1, 11.2, 11.3, 11.6, 11.8, 11.11** campaign-service: create, types, recipients from D-08 sources with live count, subject/preview text, unsubscribe link and footer, workflow states, clone and reuse | E-02, E-03, D-10 | ⏳ |
| E-05 | **11.9, 27.2, 27.3** approval: submit, reviewer, approve/reject with comments, locking, approval history; content versioning | E-04 | ⏳ |
| E-06 | **13.2, 11.10 (checks), 16.6 (content)** preflight: links, images, unsubscribe link, personalisation, HTML, spam score (P-09), sender domain status; desktop/mobile preview | E-05, P-09 | ⏳ |
| E-07 | **11.7 (basic)** send now / schedule / time-zone scheduling (execution in F-04) | E-04 | ⏳ |
| E-08 | **Phase 3 gate:** design → approve → preflight → schedule a campaign; versions preserved; personalisation sandboxed | E-01…E-07 | ⏳ |

### Stage F — Sending engine and deliverability foundation (Phase 4)

| Step | Builds | Depends on | Status |
|---|---|---|---|
| F-01 | **2.4, 16.1, 16.6 (DNS)** delivery-service; add domain, DNS record generation, SPF/DKIM/DMARC verification, domain health/status, periodic re-checks | E-08, P-01, P-02 | ⏳ |
| F-02 | **14.5** provider adapters: SES first, then SMTP, SendGrid, Mailgun; encrypted credentials; provider health | F-01 | ⏳ |
| F-03 | **14.1–14.4, 14.6, 14.8 (quotas), 9.3 (headers), 32.5, 11.10 (test send)** job creation, queues with priority and DLQ, workers, rate limiting and throttling, batching, idempotent send (no duplicates), backoff, sending windows, tenant/domain quotas via reservations (first SERVICE token: client-credentials issuance in identity-service), `List-Unsubscribe` one-click, compliant footer, sending logs with search/export, real test emails | F-02, B-09 | ⏳ |
| F-04 | **11.4** bulk/group send: resolve sources → dedupe → eligibility (D-10) → exclusions → final count → queue; progress; per-group results; executes schedules from E-07 | F-03 | ⏳ |
| F-05 | **14.7** pause, resume, cancel, retry failed recipients, recover interrupted jobs, reconcile provider events | F-04 | ⏳ |
| F-06 | **16.3, 16.4, 16.5 (automatic)** provider webhooks (authenticated, idempotent): bounce classification, complaints, automatic suppression, reports | F-03 | ⏳ |
| F-07 | **1.7 (basic)** probation limits for new tenants, bounce/complaint thresholds, automatic pause, operator review (G-05) | F-06 | ⏳ |
| F-08 | **Phase 4 gate:** 100k-recipient campaign sent without duplicates; kill a worker mid-send → resumes cleanly; suppressed and unverified-domain sends refused; quotas enforced | F-01…F-07 | ⏳ |

### Stage G — Tracking, replies, reports, dashboard (Phase 5) → Release 1

| Step | Builds | Depends on | Status |
|---|---|---|---|
| G-01 | **15.1, 15.2, 15.6** engagement-service: open pixel, signed click redirects, tracking on/off per campaign, tracking parameters, retention setting | F-08, P-05 | ⏳ |
| G-02 | **15.7** bot/scanner filtering, automated-open detection, event dedupe, provider reconciliation | G-01 | ⏳ |
| G-03 | **15.3** unique reply-to addresses, inbound processing, threading, auto-reply detection, attachments | G-01, P-04 | 🔒 |
| G-04 | **15.4, 15.5, 7.5** recipient status (sent … failed), engagement timeline, contact activity fed from events | G-02 | ⏳ |
| G-05 | **9.2** subscription center (preferences by category, confirmation) | G-04 | ⏳ |
| G-06 | **8.5 (engagement conditions)** segments on opens, clicks and campaign engagement | G-04 | ⏳ |
| G-07 | **22.1–22.6, 22.8, 22.9** analytics-service: rollups (D-10), campaign/engagement/link/reply/geo/device analytics, reports, export | G-04 | ⏳ |
| G-08 | **6.1–6.3** marketing dashboard, campaign and audience overviews | G-07 | ⏳ |
| G-09 | **28.1, 35.2** in-app notifications; onboarding setup checklist | G-08 | ⏳ |
| G-10 | **33.5, 33.6, 33.7, 33.8** backups and restore drill, operations tools, dashboards and alerts, load tests against targets (G-01, G-16) | G-09, P-16 | ⏳ |
| G-11 | **1.1** super admin dashboard (tenants, sending volume, health, risk) | G-07 | ⏳ |
| G-12 | **Release 1 gate:** the full scope §8 journey on staging; security review; **MFA switched on** (CL-0.13); E2E suite (Playwright) green | G-01…G-11 | ⏳ |

### Stage H — Engagement and insight expansion (Phase 6)

| Step | Builds | Depends on |
|---|---|---|
| H-01 | **19.1–19.6** shared inbox, conversations, assignment, handling, auto-classification, inbox analytics | G-12 |
| H-02 | **9.2 extended, 15.6** per-category preferences in campaigns | G-12 |
| H-03 | **16.2, 16.7, 14.8 (advanced), 15.6 (custom tracking domains)** reputation, warm-up, IP pools, dedicated IPs, failover, FBL, blocklists, incidents | G-12, P-03, P-05 |
| H-04 | Social sign-in (3.1 extension) | G-12 |
| H-05 | **11.7 extended** recipient-local-time and recurring campaigns (G-17) | G-12 |
| H-06 | **22.10, 6.4, 6.5** advanced analytics, widgets, dashboard customisation | G-12 |
| H-07 | **37.1–37.3** marketing calendar, planning, team calendar | H-05 |
| H-08 | **12.7, 12.8** client previews (P-10), reusable and brand blocks | G-12, P-10 |
| H-09 | **27.1, 27.4, 28.3, 28.4** collaboration, shared resources, notification settings, activity center | G-12 |
| H-10 | **7.9, 8.6** merge and cleanup, audience insights | G-12 |
| H-11 | **31.1, 31.2** additional languages (G-14) and regional formats | G-12 |
| H-12 | **32.3, 32.4, 34.4** privacy requests (access, deletion, export), compliance records, consented support access | G-12 |

### Stage I — Growth tools and transactional email (Phase 7)

| Step | Builds | Depends on |
|---|---|---|
| I-01 | **30.2–30.4** asset organisation, optimisation, shared assets | Stage H |
| I-02 | **18.1–18.5** forms and landing pages (consent capture, double opt-in, CAPTCHA) | I-01 |
| I-03 | **25.1** API keys, scopes, rate limits, key exchange at the gateway (D-14) | Stage H |
| I-04 | **20.1–20.6** transactional email: API, SMTP relay, templates, logs, webhooks; separate policy from marketing | I-03 |
| I-05 | **5.4** usage-based billing (credits, overage) | C-05, I-04 |

### Stage J — Automation, developer platform, integrations (Phase 8)

| Step | Builds | Depends on |
|---|---|---|
| J-01 | **17.1–17.8** automation: builder, triggers, conditions, actions, templates, journey analytics, safety limits | I-02 |
| J-02 | **25.2–25.4** webhooks (signed, retried), developer docs and logs, idempotency keys, versioning | I-03 |
| J-03 | **26.5, 26.4, 26.3** integration management, data sync, productivity connectors (Zapier, Google Sheets, WordPress, Make, Power Automate) | J-02, P-14 |
| J-04 | **26.1, 8.5 (purchase/web/custom events)** e-commerce connectors; segments on purchases and events | J-03 |

### Stage K — Optimisation, intelligence, AI, CRM (Phase 9)

| Step | Builds | Depends on |
|---|---|---|
| K-01 | **13.1, 13.4** A/B testing with automatic winner; experimentation | Stage J |
| K-02 | **13.3, 11.7 (best time)** send-time optimisation | K-01 |
| K-03 | **8.4 advanced** predictive and advanced segmentation | K-01 |
| K-04 | **10.1–10.4** scoring, enrichment (permitted sources), behavioural and lifecycle intelligence | K-03 |
| K-05 | **24.1–24.5** CRM: profiles, companies, deals, leads | K-04 |
| K-06 | **29.1–29.6** AI assistant with safety controls (D-13, P-12) | K-04, P-12 |

### Stage L — Multi-channel (Phase 10)

| Step | Builds | Depends on |
|---|---|---|
| L-01 | **21.1** SMS with DLT compliance | Stage K, P-13 |
| L-02 | **21.2** WhatsApp | L-01, P-13 |
| L-03 | **21.3** push notifications | L-01 |
| L-04 | **21.4** omnichannel automation | L-02, L-03, J-01 |

### Stage M — Enterprise, attribution, marketplaces, customer success (Phase 11)

| Step | Builds | Depends on |
|---|---|---|
| M-01 | **23.1–23.4, 22.7** journeys, conversions, attribution, funnels, revenue analytics | Stage L |
| M-02 | **26.2** CRM connectors (HubSpot, Zoho, Salesforce, Dynamics) | M-01 |
| M-03 | **2.6** multiple brands | Stage L |
| M-04 | **3.4, 4.5, 36.1, 36.2 (reports), 36.3, 36.4** SSO, IP rules, advanced access, enterprise policies and administration, access governance | Stage L, P-15 |
| M-05 | **34.1–34.3, 35.3, 35.4** help center, tickets, feedback, guidance, customer success | Stage L |
| M-06 | **32.6** data governance: retention jobs, residency (G-08, G-24) | Stage L |
| M-07 | **31.3, 38.2, 38.3, 39.1, 39.4** international campaigns, template sharing, resource center, migration from other tools | Stage L |
| M-08 | **40.1–40.3, 1.5 (maintenance mode, feature flags)** add-ons, feature marketplace, partner ecosystem | M-07 |
| M-09 | **1.7 (advanced)** abuse detection and risk scoring | Stage L |

## 9. Completion and validation gate

A step is **Done** only when every line below is true. The step's status and this plan's change log are updated in the same change.

| # | Check |
|---|---|
| 1 | Every submodule feature listed for the step in the scope is implemented, or explicitly moved to a named later step in this plan. |
| 2 | Backend: database migration, domain, application, API; `api → application → domain` layering holds (architecture test). |
| 3 | Tenant isolation: every tenant table is `@TenantId` or guard-listed; a cross-tenant test proves another company cannot read or change the data. |
| 4 | Permissions: each endpoint requires a catalogue permission; tests cover allowed and denied roles. |
| 5 | Validation and errors follow the standard envelope (code, message, field details, trace id). |
| 6 | Events: state changes publish through the outbox; consumers are idempotent (dedupe tested). Audit records for important actions. |
| 7 | Entitlements: anything that consumes a plan limit or feature checks it (B-09 onwards). |
| 8 | Frontend: pages, permission-aware actions, empty/loading/error states, accessibility basics; component tests. |
| 9 | Tests: unit + integration on real MySQL; frontend tests; `mvn verify`, `tsc`, `eslint` and `vitest` all green. |
| 10 | Live validation: services restarted, the step's main flow exercised through the gateway, and the result recorded in the change log. |
| 11 | Security: no secrets in code or logs; personal data minimised in logs; inputs validated; new external callbacks authenticated. |
| 12 | Observability: logs with trace ids; metrics for queues/jobs/providers where relevant. |
| 13 | Documentation: README run notes, API changes and events listed; ADR for any new decision. |

Stage gates (B-11, D-11, E-08, F-08, G-12) additionally run the full regression and cross-tenant suites, plus the stage's exit scenario end to end.

## 10. Releases and stage exit criteria

| Release | Stages | Customer outcome |
|---|---|---|
| Foundation | A, B | Companies sign up, manage people, roles, workspaces; staff run the platform console; plans and quotas enforced |
| Billing | C (parallel) | Companies pay, upgrade, downgrade, cancel; GST invoices |
| **Release 1 (MVP)** | D, E, F, G | Scope §8 journey: import contacts, build groups and segments, design, approve, send in bulk from a verified domain, track delivery, opens, clicks, replies, bounces; reports and dashboard |
| Release 2 | H, I | Shared inbox, reputation tools, calendar, forms and landing pages, transactional email, public API |
| Release 3 | J, K | Automation, webhooks, integrations, A/B tests, intelligence, CRM, AI |
| Release 4 | L, M | SMS, WhatsApp, push; attribution; enterprise controls; marketplaces; customer success |

## 11. Cross-module product rules

| Rule (scope §7) | Enforced where | Step |
|---|---|---|
| Never send promotional email to unsubscribed, suppressed or ineligible recipients | Eligibility service at recipient resolution, re-checked at dispatch | D-10, F-04 |
| Deduplicate recipients across groups, lists and segments | Recipient resolution | F-04 |
| Keep marketing and transactional policies separate | Separate streams, quotas and suppression handling | I-04 |
| Track open, click, reply, delivery and bounce independently | Separate event types and counters | G-01…G-04 |
| Sending resumable and safe against duplicates | Idempotency key per recipient-message; job checkpoints | F-03, F-05 |
| Verify sender domains before production sending | Delivery refuses unverified domains | F-01, F-03 |
| Apply tenant quotas and entitlements | Gateway + reservation API | B-09, F-03 |
| Keep consent and unsubscribe history | Append-only consent and unsubscribe records | D-02 |
| Prevent cross-tenant access | `@TenantId`, SQL guard, token tenant binding, cross-tenant tests | every step |
| Preserve campaign and template versions | Version tables | E-02, E-05 |
| Filter automated opens and clicks | Engagement filtering | G-02 |
| Handle replies, auto-replies, bounces and unsubscribe requests correctly | Inbound classification | G-03, F-06 |
| Provider callbacks authenticated, idempotent, retryable | Signed/verified webhooks, processed-event table | F-06, J-02 |

## 12. Open decisions and requirement gaps

| Id | Gap | Needed by |
|---|---|---|
| G-01 | Non-functional targets (contacts per tenant, sends per hour, tracking RPS, API latency, availability) | G-10 |
| G-03 | Consent basis per region (opt-in, soft opt-in, mandatory double opt-in) | D-02 |
| G-04 | Import consent attestation wording and storage | D-04 |
| G-05 | New-tenant abuse vetting (probation limits, manual review) | F-07 |
| G-06 | Do replies also reach the tenant's own mailbox? | G-03 |
| G-07 | Payment gateway, currencies, GST invoicing rules | C-01 |
| G-08 | Retention periods (events, logs, inbound mail, IPs) | G-01, M-06 |
| G-10 | Email-client rendering previews provider | H-08 |
| G-11 | IP and geolocation storage policy for opens/clicks | G-01 |
| G-12 | Inbound email infrastructure (MX for replies) | G-03 |
| G-13 | TLS for custom tracking domains | H-03 |
| G-14 | Languages to support | H-11 |
| G-16 | RPO/RTO for backup and recovery | G-10 |
| G-17 | Contact time zones for local-time sending | H-05 |
| G-18 | Spam-content check engine | E-06 |
| G-19 | AI provider and data-processing terms | K-06 |
| G-20 | SMS/WhatsApp providers and DLT | L-01 |
| G-21 | Browser support and accessibility level | G-12 |
| G-22 | Scope overview numbering differs from module headings (this plan follows the headings) | — |
| G-23 | Contact limit counting (per tenant or workspace; are unsubscribed contacts counted?) | D-01 |
| G-24 | Data residency (India/EU) | M-06 |

## 13. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Provider access delays (SES production, inbound MX, payment KYC) | Blocks Stage F, G or C | Start requests early (section 6.2); build against sandboxes and local fakes |
| Deliverability damage from abusive tenants | Platform-wide sending reputation | Probation limits, automatic pause on bounce/complaint thresholds (F-07), domain verification |
| Large imports and sends stress MySQL | Slow pages, timeouts | Batch writes with `JdbcClient`, async jobs, indexes, load tests at stage gates |
| Duplicate or lost sends on failures | Customer trust | Idempotency per recipient-message, checkpoints, reconciliation (F-03, F-05) |
| Open/click inflation by scanners and privacy proxies | Misleading reports | Filtering (G-02); metrics presented as signals (scope 15 note) |
| Scope size (220 submodules) | Delays | Strict step order, gates, MVP focus on Stages D–G |
| MFA switched off during development | Release with weaker staff security | Release gate G-12 requires MFA on (CL-0.13) |

## 14. Current status and next step

**Built and running locally:** Stage A (with open infrastructure items) and all of Stage B (B-01 to B-11). The Phase 1 gate passed: the Foundation release is complete.

| Done | |
|---|---|
| Authentication | Sign-up, verification, login, lockout, reset; MFA built but switched off |
| Sessions and sign-in safety | Each person sees where they are signed in (browser, address, last active), signs out one or all other sessions; a password reset or deactivation ends every session; a sign-in from a browser and address never seen on the account is audited and emailed to the person |
| Company settings | Time zone, language, currency, date format; default sender name, email and reply-to; email footer, postal address, privacy contact; brand colour. Field-by-field validation, edit conflicts refused, changes audited and announced (`CompanySettingsChanged`) |
| People and access | Invitations, default and custom roles, permissions, teams |
| Company | Organisation profile, workspaces |
| Platform console | Companies, plans, platform users, global settings |
| Plans | Trial subscription and plan assignment |
| Emails | Platform emails through notification-service |
| Sign-in | One address for everyone; staff are sent to the console |
| Audit log | audit-service stores every audited action once (append-only); companies search their own log (people, permissions, security, settings, subscription; by person and date), MailPilot staff appear to them only as "MailPilot staff"; staff search every company or platform-wide actions in the console |
| Phase 1 gate | Cross-tenant suite in every service (`@Tag("cross-tenant")`, run alone with `mvn test -Dgroups=cross-tenant`): every endpoint listed with how it is isolated, every table with `tenant_id` guarded or exempted with a reason, company B tries each by-id endpoint on company A's records, company accounts refused on staff endpoints and staff on company endpoints. Exit scenario `tools/e2e/phase1_gate.py` runs the whole journey on the live stack (32 checks) |
| Plan limits and usage | Plan announced to services (`EntitlementsChanged`); usage counters per company and billing period; reserve/confirm/release API for MailPilot services; users and workspaces limits enforced; plan features checked at the gateway (`FEATURE_NOT_IN_PLAN`); usage on the Subscription page and in the console |

**Next step: D-01, contacts (7.1, 7.4).** Start of Stage D (Audience) towards Release 1.

- New audience-service: contacts create, read, update, delete; profile, status, source, owner, history; standard and custom attributes.
- Contact limit through B-09 (the service reports its count). Needs decision G-23 first: how contacts count against the plan limit.

**Open from B-11:**

- The gateway's plan-feature refusal is proven by `GatewayIdentityTest` against a test service; the live run can show it once the first gated service exists (automation, Stage J).
- Live reservations need SERVICE tokens (F-03); until then the reservation API is proven by `UsageIntegrationTest` and the cross-tenant suite.
- Browser end-to-end tests with Playwright (ADR 0008) run after deployment; they are added with the deployment pipeline. Until then `tools/e2e/phase1_gate.py` drives the real pages and APIs over HTTP.
- On GitHub the secret scan (gitleaks) flagged a public TOTP test vector in the first push. It is marked as allowed (`.gitleaksignore`, inline comment); the next push clears it.

**Open from B-10:** compliance reports and audit retention (deleting old records) belong to M-04. User activity in the Activity Center (28.4) comes with Stage H.

**Open from B-09:**

- MailPilot services still have no way to get a SERVICE token (client credentials). The reservation API accepts only SERVICE tokens, so the first real caller arrives with F-03, which must add it.
- Contacts, storage and emails sent are not counted yet: their owners report them from D-01, E-01 and F-03.

**Decisions to start now (lead time):**

- P-06: payment gateway account (Billing track).
- P-01: SES production access (needed at F-01).
- G-23: how contacts count against the plan limit (needed at D-01).

## 15. Change log

| Version | Date | Change | Approved by |
|---|---|---|---|
| 1.0 | 2026-12-06 | New module-by-module plan from `mailpilot_product_scope.md`. It replaces the earlier plan, whose content was cleared. Covers all 40 modules and 220 submodules, with owners, dependencies, integrations, prerequisites, build order in stages A–M, a completion gate per step, and current status. Earlier decisions (D-01…D-15, CR-001 MySQL, ADR 0010, CL-0.13 MFA switched off) carried over in section 3; work built under the earlier plan is recorded as Done. | Pending: product owner |
| 1.1 | 2026-12-06 | Added 2.4 tenancy and role model: one registration creates one company (tenant = organisation); the registering person is its **Owner** and manages everything inside that company only; "super admin" is reserved for MailPilot staff in the platform console. Every one of the 220 scope submodules now has its own catalogue row (ranges expanded), checked by script against `mailpilot_product_scope.md`. Added Appendix A: the build queue listing all 220 submodules in build order. Step order fixed so no step depends on a later one (checked by script): B-06 is now trial plans and B-07 the platform console; I-03 is now API keys and I-04 transactional email. | Pending: product owner |
| 1.2 | 2026-12-06 | B-09 done (5.6, 2.5). platform-service publishes `EntitlementsChanged` at sign-up, plan change, trial extension and plan edit (to every company on the plan); keeps usage counters (stock metrics from `UsageReported`, per-cycle metrics through reservations held under a row lock, so concurrent callers cannot pass a HARD limit; SOFT limits warn). identity-service keeps a copy, enforces the users limit on invite and reactivation, reports the user count and adds `plan` and `features` to access tokens. The gateway refuses paths of features outside the plan with 403 `FEATURE_NOT_IN_PLAN`. Usage shown on the Subscription page and in the console. Contacts, storage and emails sent plug in at D-01, E-01 and F-03; G-23 moved to D-01; SERVICE tokens are needed at F-03. Next: B-10. | Pending: product owner |
| 1.3 | 2026-12-06 | B-10 done (36.2 audit log). New audit-service (local port 9091, route `/api/v1/audit/**`) stores each `AuditableActionPerformed` once, keyed by event id, in an append-only table (a trigger refuses updates) and sorts it into areas: people, permissions, security, configuration, subscription, company. `AuditRecorder` now also records the actor's name at the time. Companies search their own log with `audit.view`. Decision: MailPilot staff appear in a company's log only as "MailPilot staff", without name, IP or browser. Staff search every company, one company, or platform-wide actions with the new `platform.audit.view` (super admin, operator). Pages: Administration → Audit Log, console Audit log, and an Audit log tab on each company. Live check through the gateway: a profile change by a company admin appeared in both views, and the console endpoint refused the company token (403). Retention and compliance reports stay at M-04. Next: B-08. | Pending: product owner |
| 1.4 | 2026-12-06 | B-08 done (2.3 company settings, 3.3 remainder). platform-service: `company_settings` per company (existing companies filled from their default workspace and the platform currency; new companies at provisioning), `GET/PUT /api/v1/platform/company-settings` (`settings.view` / `settings.manage`), each field checked (time zone, language tag, ISO currency, four date formats, sender name without line breaks, emails, `#RRGGBB` colour), stale versions refused (409), changes audited (long texts noted only as "changed") and announced as `CompanySettingsChanged`. identity-service: `user_session` per sign-in; "Where you're signed in" on the Account page with sign-out of one or all other sessions; ended sessions cannot renew tokens; password reset and deactivation end all sessions; a sign-in from a browser and address never seen on the account is audited (`identity.session.new_device`) and emailed by notification-service ("New sign-in to your MailPilot account"). Session timeout: 8 hours idle. Refresh-token rotation: the web apps are public clients and get no refresh tokens; they renew silently through the identity session, which these controls end. Logo upload stays at E-01; the sender address is used for sending only after domain verification (F-01). Live check through the gateway: settings read, saved, stale save refused (409), invalid fields listed (400), sessions listed and others signed out, both visible in the audit log. Next: B-11. | Pending: product owner |
| 1.5 | 2026-12-06 | B-11 done: Phase 1 gate passed, Stage B complete. Cross-tenant suite added to every service (shared `CrossTenantChecks` in common-test, tag `cross-tenant`): endpoint inventory with isolation per endpoint (a new endpoint fails until classified), table protection (four more tables now guarded: `tenant_state`, `sign_in_event`, `brand`, `subscription_history`; `outbox_event`, `user_account`, `role` and `platform_email` exempted with written reasons), by-id probes from another company (all 404), staff/company separation. Found and fixed: a staff token on a company endpoint failed with 500 (no tenant); company permissions now need a company in the token (403 "available to company accounts only"). Found and fixed: companies created before B-09 never had their plan announced, so their tokens carried no plan and the users limit and feature checks did not apply to them; platform-service now announces such plans at startup (`EntitlementsBackfill`). Exit scenario `tools/e2e/phase1_gate.py` passed on the live stack (32 checks): sign-up, email verification, trial, custom role, invitation and acceptance with exactly the role's permissions, trial workspace limit (422), operator creates a plan and moves the company, new features and limits reach the token, second workspace and switching (outside workspace refused), users limit (422), suspend (sign-in refused) and reactivate, audit trail. Full regression: backend 203 tests, frontend 46 tests, tsc and eslint green. Next: D-01. | Pending: product owner |

---

## Appendix A — Build queue: every submodule in order

All 220 submodules of the scope, in the order they are built. **#** is the position in the queue. **Step** is the step that first builds the submodule. **Completed later in** lists the later steps that finish it, where the scope's features for one submodule are split by dependency (for example, engagement-based segment conditions need tracking data first). This list is generated from sections 5 and 8; when those change, regenerate it.

| # | Step | Submodule | Name (scope) | Completed later in | Status |
|---|---|---|---|---|---|
| 1 | A-01 | 31.1 | Language Management | H-11 | 🟡 |
| 2 | A-01 | 33.1 | Application Monitoring | — | 🟡 |
| 3 | A-01 | 33.2 | Logging | — | 🟡 |
| 4 | A-01 | 33.3 | Exception Management | — | 🟡 |
| 5 | A-01 | 33.4 | Performance Monitoring | — | 🟡 |
| 6 | A-01 | 33.7 | Observability – Added | G-10 | 🟡 |
| 7 | B-01 | 3.1 | Authentication | — | ✅ |
| 8 | B-01 | 3.2 | Authorization | — | ✅ |
| 9 | B-01 | 3.3 | Security Management | B-08 | ✅ |
| 10 | B-02 | 2.1 | Organization Management | — | ✅ |
| 11 | B-02 | 2.2 | Workspace Management | — | ✅ |
| 12 | B-02 | 31.2 | Regional Settings | B-07, H-11 | 🟡 |
| 13 | B-03 | 4.1 | User Management | — | ✅ |
| 14 | B-03 | 4.2 | Default Roles | — | ✅ |
| 15 | B-03 | 4.3 | Permission Management | — | ✅ |
| 16 | B-03 | 4.4 | Team Management | — | ✅ |
| 17 | B-04 | 35.1 | Tenant Onboarding | — | ✅ |
| 18 | B-05 | 28.2 | Email Notifications | — | ✅ |
| 19 | B-06 | 5.1 | Subscription Management | C-01 | 🟡 |
| 20 | B-07 | 1.2 | Tenant Administration | — | ✅ |
| 21 | B-07 | 1.3 | Plan and Feature Management | — | ✅ |
| 22 | B-07 | 1.4 | Platform User Management | — | ✅ |
| 23 | B-07 | 1.5 | Global Configuration | M-08 | 🟡 |
| 24 | B-08 | 2.3 | Tenant Settings | E-01, F-01 | ✅ |
| 25 | B-09 | 2.5 | Tenant Usage Management | — | ✅ |
| 26 | B-09 | 5.6 | Usage and Quota Enforcement – Additional | — | ✅ |
| 27 | B-10 | 36.2 | Audit and Governance | M-04 | 🟡 (log ✅, reports at M-04) |
| 28 | C-02 | 5.2 | Billing Management | — | ⏳ |
| 29 | C-03 | 5.3 | Payment Management | — | 🔒 |
| 30 | C-04 | 1.6 | Revenue and Finance | — | ⏳ |
| 31 | C-05 | 5.5 | Promotions | — | ⏳ |
| 32 | D-01 | 7.1 | Contact Management | — | ⏳ |
| 33 | D-01 | 7.4 | Contact Attributes | — | ⏳ |
| 34 | D-02 | 9.1 | Consent Collection | — | ⏳ |
| 35 | D-02 | 9.3 | Unsubscribe Management | F-03 | ⏳ |
| 36 | D-02 | 16.5 | Suppression Management | F-06 | ⏳ |
| 37 | D-02 | 32.1 | Consent Management | — | ⏳ |
| 38 | D-02 | 32.2 | Unsubscribe Management | F-03 | ⏳ |
| 39 | D-03 | 7.7 | Contact Validation | — | ⏳ |
| 40 | D-04 | 7.2 | Contact Import | — | ⏳ |
| 41 | D-04 | 39.2 | Import Processing | — | ⏳ |
| 42 | D-05 | 7.3 | Contact Export | — | ⏳ |
| 43 | D-05 | 39.3 | Export Processing | — | ⏳ |
| 44 | D-06 | 7.8 | Contact Groups / Email Groups – Added | — | ⏳ |
| 45 | D-06 | 8.2 | Contact Lists | — | ⏳ |
| 46 | D-06 | 8.3 | Tags Management | — | ⏳ |
| 47 | D-07 | 8.4 | Segmentation | — | ⏳ |
| 48 | D-07 | 8.5 | Segment Conditions | G-06, J-04 | ⏳ |
| 49 | D-08 | 8.1 | Audience Management | — | ⏳ |
| 50 | D-08 | 8.7 | Distribution Groups – Added | — | ⏳ |
| 51 | D-08 | 8.8 | Audience Suppression and Exclusion | — | ⏳ |
| 52 | D-09 | 7.5 | Contact Activity | G-04 | ⏳ |
| 53 | D-09 | 7.6 | Contact Lifecycle | — | ⏳ |
| 54 | D-10 | 9.4 | Consent Validation | — | ⏳ |
| 55 | E-01 | 30.1 | Media Management | — | ⏳ |
| 56 | E-02 | 12.1 | Drag-and-Drop Builder | — | ⏳ |
| 57 | E-02 | 12.2 | Content Blocks | — | ⏳ |
| 58 | E-02 | 12.3 | Design Settings | — | ⏳ |
| 59 | E-02 | 12.4 | Template Management | — | ⏳ |
| 60 | E-02 | 12.5 | HTML Editor | — | ⏳ |
| 61 | E-02 | 12.6 | Personalization | — | ⏳ |
| 62 | E-02 | 38.1 | Template Marketplace | — | ⏳ |
| 63 | E-03 | 11.5 | Sender Configuration | — | ⏳ |
| 64 | E-04 | 11.1 | Campaign Creation | — | ⏳ |
| 65 | E-04 | 11.2 | Campaign Types | — | ⏳ |
| 66 | E-04 | 11.3 | Campaign Recipients | — | ⏳ |
| 67 | E-04 | 11.6 | Email Configuration | — | ⏳ |
| 68 | E-04 | 11.8 | Campaign Workflow | — | ⏳ |
| 69 | E-04 | 11.11 | Campaign Cloning and Reuse | — | ⏳ |
| 70 | E-05 | 11.9 | Campaign Approval | — | ⏳ |
| 71 | E-05 | 27.2 | Approval Workflow | — | ⏳ |
| 72 | E-05 | 27.3 | Content Versioning | — | ⏳ |
| 73 | E-06 | 11.10 | Campaign Testing | F-03 | ⏳ |
| 74 | E-06 | 13.2 | Campaign Preflight | — | ⏳ |
| 75 | E-06 | 16.6 | Deliverability Testing | F-01 | ⏳ |
| 76 | E-07 | 11.7 | Campaign Scheduling | H-07, K-02 | ⏳ |
| 77 | F-01 | 2.4 | Domain Management | — | ⏳ |
| 78 | F-01 | 16.1 | Sending Domain | — | ⏳ |
| 79 | F-02 | 14.5 | Email Provider Management | — | ⏳ |
| 80 | F-03 | 14.1 | Sending Management | — | ⏳ |
| 81 | F-03 | 14.2 | Queue Management | — | ⏳ |
| 82 | F-03 | 14.3 | Email Worker Management | — | ⏳ |
| 83 | F-03 | 14.4 | Sending Optimization | — | ⏳ |
| 84 | F-03 | 14.6 | Sending Logs | — | ⏳ |
| 85 | F-03 | 14.8 | Sending Infrastructure Controls – Added | H-03 | ⏳ |
| 86 | F-03 | 32.5 | Marketing Compliance | — | ⏳ |
| 87 | F-03 | 33.6 | Operational Management | G-10 | ⏳ |
| 88 | F-04 | 11.4 | Bulk Email and Group Sending – Added | — | ⏳ |
| 89 | F-05 | 14.7 | Campaign Recovery | — | ⏳ |
| 90 | F-06 | 16.3 | Bounce Management | — | ⏳ |
| 91 | F-06 | 16.4 | Spam Complaint Management | — | ⏳ |
| 92 | F-07 | 1.7 | Abuse and Risk Management | M-09 | ⏳ |
| 93 | G-01 | 15.1 | Email Open Tracking | — | ⏳ |
| 94 | G-01 | 15.2 | Link Click Tracking | — | ⏳ |
| 95 | G-01 | 15.6 | Tracking Configuration | H-03 | ⏳ |
| 96 | G-02 | 15.7 | Tracking Accuracy and Filtering – Added | — | ⏳ |
| 97 | G-03 | 15.3 | Reply Tracking | — | 🔒 |
| 98 | G-04 | 15.4 | Recipient Engagement | — | ⏳ |
| 99 | G-04 | 15.5 | Engagement Timeline | — | ⏳ |
| 100 | G-05 | 9.2 | Subscription Center | — | ⏳ |
| 101 | G-07 | 22.1 | Campaign Analytics | — | ⏳ |
| 102 | G-07 | 22.2 | Engagement Analytics | — | ⏳ |
| 103 | G-07 | 22.3 | Link Analytics | — | ⏳ |
| 104 | G-07 | 22.4 | Reply Analytics | — | ⏳ |
| 105 | G-07 | 22.5 | Geographic Analytics | — | ⏳ |
| 106 | G-07 | 22.6 | Device Analytics | — | ⏳ |
| 107 | G-07 | 22.8 | Reports | — | ⏳ |
| 108 | G-07 | 22.9 | Report Export | — | ⏳ |
| 109 | G-08 | 6.1 | Marketing Dashboard | — | ⏳ |
| 110 | G-08 | 6.2 | Campaign Overview | — | ⏳ |
| 111 | G-08 | 6.3 | Audience Overview | — | ⏳ |
| 112 | G-09 | 28.1 | In-App Notifications | — | ⏳ |
| 113 | G-09 | 35.2 | Setup Checklist | — | ⏳ |
| 114 | G-10 | 33.5 | Backup and Recovery | — | ⏳ |
| 115 | G-10 | 33.8 | Reliability and Capacity – Added | — | ⏳ |
| 116 | G-11 | 1.1 | Super Admin Dashboard | — | ⏳ |
| 117 | H-01 | 19.1 | Shared Inbox | — | ⏳ |
| 118 | H-01 | 19.2 | Conversation Management | — | ⏳ |
| 119 | H-01 | 19.3 | Reply Assignment | — | ⏳ |
| 120 | H-01 | 19.4 | Reply Handling | — | ⏳ |
| 121 | H-01 | 19.5 | Automatic Classification | — | ⏳ |
| 122 | H-01 | 19.6 | Inbox Analytics | — | ⏳ |
| 123 | H-03 | 16.2 | Sender Reputation | — | ⏳ |
| 124 | H-03 | 16.7 | Advanced Deliverability – Added | — | ⏳ |
| 125 | H-06 | 6.4 | Analytics Widgets | — | ⏳ |
| 126 | H-06 | 6.5 | Dashboard Customization | — | ⏳ |
| 127 | H-06 | 22.10 | Advanced Analytics – Added | — | ⏳ |
| 128 | H-07 | 37.1 | Marketing Calendar | — | ⏳ |
| 129 | H-07 | 37.2 | Campaign Planning | — | ⏳ |
| 130 | H-07 | 37.3 | Team Calendar | — | ⏳ |
| 131 | H-08 | 12.7 | Responsive Testing | — | 🔒 |
| 132 | H-08 | 12.8 | Reusable Content Blocks – Added | — | ⏳ |
| 133 | H-09 | 27.1 | Collaboration | — | ⏳ |
| 134 | H-09 | 27.4 | Shared Resources | — | ⏳ |
| 135 | H-09 | 28.3 | Notification Settings | — | ⏳ |
| 136 | H-09 | 28.4 | Activity Management | — | ⏳ |
| 137 | H-10 | 7.9 | Contact Merge and Data Cleanup – Added | — | ⏳ |
| 138 | H-10 | 8.6 | Audience Insights | — | ⏳ |
| 139 | H-12 | 32.3 | Privacy Management | — | ⏳ |
| 140 | H-12 | 32.4 | Compliance Records | — | ⏳ |
| 141 | H-12 | 34.4 | Support Diagnostics | — | ⏳ |
| 142 | I-01 | 30.2 | Asset Organization | — | ⏳ |
| 143 | I-01 | 30.3 | Asset Optimization | — | ⏳ |
| 144 | I-01 | 30.4 | Shared Assets | — | ⏳ |
| 145 | I-02 | 18.1 | Form Builder | — | ⏳ |
| 146 | I-02 | 18.2 | Form Configuration | — | ⏳ |
| 147 | I-02 | 18.3 | Form Publishing | — | ⏳ |
| 148 | I-02 | 18.4 | Landing Page Builder | — | ⏳ |
| 149 | I-02 | 18.5 | Form Analytics | — | ⏳ |
| 150 | I-03 | 25.1 | API Management | — | ⏳ |
| 151 | I-04 | 20.1 | Transactional Email | — | ⏳ |
| 152 | I-04 | 20.2 | SMTP Management | — | ⏳ |
| 153 | I-04 | 20.3 | Transactional API | — | ⏳ |
| 154 | I-04 | 20.4 | Transactional Templates | — | ⏳ |
| 155 | I-04 | 20.5 | Transactional Logs | — | ⏳ |
| 156 | I-04 | 20.6 | Transactional Webhooks – Added | — | ⏳ |
| 157 | I-05 | 5.4 | Usage-Based Billing | — | ⏳ |
| 158 | J-01 | 17.1 | Automation Management | — | ⏳ |
| 159 | J-01 | 17.2 | Workflow Builder | — | ⏳ |
| 160 | J-01 | 17.3 | Triggers | — | ⏳ |
| 161 | J-01 | 17.4 | Conditions | — | ⏳ |
| 162 | J-01 | 17.5 | Actions | — | ⏳ |
| 163 | J-01 | 17.6 | Automation Templates | — | ⏳ |
| 164 | J-01 | 17.7 | Journey Analytics | — | ⏳ |
| 165 | J-01 | 17.8 | Automation Safety – Added | — | ⏳ |
| 166 | J-02 | 25.2 | Webhook Management | — | ⏳ |
| 167 | J-02 | 25.3 | Developer Tools | — | ⏳ |
| 168 | J-02 | 25.4 | API Reliability – Added | — | ⏳ |
| 169 | J-03 | 26.3 | Productivity | — | ⏳ |
| 170 | J-03 | 26.4 | Data Synchronization | — | ⏳ |
| 171 | J-03 | 26.5 | Integration Management – Added | — | ⏳ |
| 172 | J-04 | 26.1 | E-commerce | — | ⏳ |
| 173 | K-01 | 13.1 | A/B Testing | — | ⏳ |
| 174 | K-01 | 13.4 | Campaign Experimentation | — | ⏳ |
| 175 | K-02 | 13.3 | Send-Time Optimization | — | ⏳ |
| 176 | K-04 | 10.1 | Contact Scoring | — | ⏳ |
| 177 | K-04 | 10.2 | Contact Enrichment | — | ⏳ |
| 178 | K-04 | 10.3 | Behavioral Intelligence | — | ⏳ |
| 179 | K-04 | 10.4 | Lifecycle Intelligence | — | ⏳ |
| 180 | K-05 | 24.1 | Customer Profiles | — | ⏳ |
| 181 | K-05 | 24.2 | Company Management | — | ⏳ |
| 182 | K-05 | 24.3 | Deal Management | — | ⏳ |
| 183 | K-05 | 24.4 | Customer Engagement | — | ⏳ |
| 184 | K-05 | 24.5 | Lead Management | — | ⏳ |
| 185 | K-06 | 29.1 | AI Content Generation | — | 🔒 |
| 186 | K-06 | 29.2 | AI Campaign Assistant | — | 🔒 |
| 187 | K-06 | 29.3 | AI Audience Intelligence | — | 🔒 |
| 188 | K-06 | 29.4 | AI Design Assistant | — | 🔒 |
| 189 | K-06 | 29.5 | AI Analytics Assistant | — | 🔒 |
| 190 | K-06 | 29.6 | AI Safety Controls | — | 🔒 |
| 191 | L-01 | 21.1 | SMS Marketing | — | 🔒 |
| 192 | L-02 | 21.2 | WhatsApp Marketing | — | 🔒 |
| 193 | L-03 | 21.3 | Push Notifications | — | ⏳ |
| 194 | L-04 | 21.4 | Omnichannel Automation | — | ⏳ |
| 195 | M-01 | 22.7 | Revenue Analytics | — | ⏳ |
| 196 | M-01 | 23.1 | Customer Journey | — | ⏳ |
| 197 | M-01 | 23.2 | Conversion Tracking | — | ⏳ |
| 198 | M-01 | 23.3 | Attribution | — | ⏳ |
| 199 | M-01 | 23.4 | Funnel Analysis | — | ⏳ |
| 200 | M-02 | 26.2 | CRM | — | ⏳ |
| 201 | M-03 | 2.6 | Multiple Brand Management – Additional | — | ⏳ |
| 202 | M-04 | 3.4 | Advanced Security | — | ⏳ |
| 203 | M-04 | 4.5 | Advanced Access Control | — | ⏳ |
| 204 | M-04 | 36.1 | Enterprise Policies | — | ⏳ |
| 205 | M-04 | 36.3 | Enterprise Administration | — | ⏳ |
| 206 | M-04 | 36.4 | Support and Access Governance | — | ⏳ |
| 207 | M-05 | 34.1 | Help Center | — | ⏳ |
| 208 | M-05 | 34.2 | Support Ticket Management | — | ⏳ |
| 209 | M-05 | 34.3 | Customer Feedback | — | ⏳ |
| 210 | M-05 | 35.3 | Interactive Guidance | — | ⏳ |
| 211 | M-05 | 35.4 | Customer Success | — | ⏳ |
| 212 | M-06 | 32.6 | Data Governance – Added | — | ⏳ |
| 213 | M-07 | 31.3 | International Campaigns | — | ⏳ |
| 214 | M-07 | 38.2 | Template Sharing | — | ⏳ |
| 215 | M-07 | 38.3 | Resource Center | — | ⏳ |
| 216 | M-07 | 39.1 | Migration Management | — | ⏳ |
| 217 | M-07 | 39.4 | Migration Monitoring | — | ⏳ |
| 218 | M-08 | 40.1 | Add-on Management | — | ⏳ |
| 219 | M-08 | 40.2 | Feature Marketplace | — | ⏳ |
| 220 | M-08 | 40.3 | Partner Ecosystem | — | ⏳ |
