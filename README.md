# MailPilot

Multi-tenant email marketing SaaS. Plan: [project_plan.md](project_plan.md) · Scope:
[mailpilot_product_scope.md](mailpilot_product_scope.md) · Reference architecture:
[project_strands_ref.md](project_strands_ref.md).

**Status:** Phase 0 (engineering foundation) in progress.

## Prerequisites (local)

| Tool | Version | Note |
|---|---|---|
| JDK | 21 | Local copy in `.tools/jdk-21` (git-ignored) |
| Maven | 3.8+ | Set `JAVA_HOME` to the JDK 21 folder |
| MySQL | 8.0 on `localhost:3306` | Local dev user `root` / `root` (override with `MP_DB_USERNAME`, `MP_DB_PASSWORD`). Databases `mp_*` are created on first start. |
| Node.js | 22+ | Frontend |

## Local ports (local profile = plan port + 1000)

| App | Port |
|---|---|
| gateway | 9080 |
| platform-service | 9082 |
| identity-service (sign-in, sign-up, issuer) | 9083 |
| notification-service (platform emails) | 9090 |
| hello-service (Phase 0 sample) | 9085 |
| frontend (Vite) | 5174 |

## Build and test

```bash
cd backend
JAVA_HOME="<repo>/.tools/jdk-21" mvn verify          # tests, ArchUnit, MySQL integration tests, Spotless check
JAVA_HOME="<repo>/.tools/jdk-21" mvn spotless:apply  # fix Java formatting

cd frontend
npm run lint && npm run typecheck && npm test && npm run build
```

On Windows, stop a running service before `mvn verify`: its jar is locked and repackaging fails.

Optional infrastructure (RabbitMQ, Redis; MySQL with `--profile mysql`): `docker compose up -d`.
Events stay in each service's `outbox_event` table until RabbitMQ is connected
(`mailpilot.messaging.enabled=true`, `spring.rabbitmq.publisher-confirm-type=correlated`).

## Run locally

```bash
# 1. dev signing keys (once) — written to .tools/dev-keys (git-ignored)
.tools/jdk-21/bin/java tools/dev-token/DevToken.java keys

# 2. start services (each from its module folder so relative key paths resolve)
cd backend/services/identity-service && java -jar target/identity-service-0.1.0-SNAPSHOT.jar
cd backend/services/platform-service && java -jar target/platform-service-0.1.0-SNAPSHOT.jar
cd backend/services/notification-service && java -jar target/notification-service-0.1.0-SNAPSHOT.jar
cd backend/services/audit-service    && java -jar target/audit-service-0.1.0-SNAPSHOT.jar   # port 9091
cd backend/services/hello-service    && java -jar target/hello-service-0.1.0-SNAPSHOT.jar
cd backend/gateway                   && java -jar target/gateway-0.1.0-SNAPSHOT.jar
cd frontend                          && npm run dev     # http://localhost:5174 → sign-in page

# Local sign-in (seeded by the local profile only):
#   tenant app      owner@demo.local      / Owner#Local2026   (demo tenant "Demo company" on the trial plan, one workspace)
#   platform admin  admin@mailpilot.local / Admin#Local2026   (console: http://localhost:5174/platform)

# 3. call through the gateway with a dev token
TOKEN=$(.tools/jdk-21/bin/java tools/dev-token/DevToken.java token \
  --tenant 0193a0aa-0000-7000-8000-000000000001 --perms hello.greeting.create,hello.greeting.view)
curl -H "Authorization: Bearer $TOKEN" http://localhost:9080/api/v1/hello/greetings
```

Sign-up: open http://localhost:9083/signup (or "Create a company account" on the app's sign-in card).
Locally there is no SMTP server, so notification-service writes each email as an `.eml` file to
`.tools/mail/` (git-ignored); open the newest one and follow the "Verify email" link. Without RabbitMQ,
the local profile pushes events between identity, platform and notification over signed HTTP
(`mailpilot.events.http.*`, `POST /internal/events`); start all three for sign-up to complete.

Team & Permissions: in the app open Administration → Team & Permissions to invite people, change roles
and manage teams. Invitation and password-reset emails land in `.tools/mail/` too; the invitation link
opens `/invite` on identity-service, and "Forgot password?" on the sign-in page starts a reset.

Audit log: identity and platform send every audited action to audit-service (start it, or the events wait
in their outbox). Company Owners and Admins see it under Administration → Audit Log; staff see every company in
the console (Audit log, or the tab on a company).

Company settings: Administration → Settings has "Defaults and email footer" (time zone, language, currency,
date format, default sender, footer, postal address, privacy contact, brand colour). Your account page lists
where you are signed in and can sign out other browsers. A sign-in from a browser and address never seen on
the account sends a "New sign-in" email (in `.tools/mail/` locally).

Phase 1 checks: `mvn test -Dgroups=cross-tenant` (in `backend/`) runs only the cross-tenant suite. With all
services running, `python tools/e2e/phase1_gate.py` runs the whole Phase 1 journey against the live stack
(sign-up to suspension; standard library only, reads verification and invitation links from `.tools/mail/`).

Two-step sign-in (MFA) is built but **switched off until the project end**. To switch it on, set
`MP_MFA_ENABLED=true` for identity-service and `VITE_FEATURE_MFA=true` for the app; platform admins then must
use it and a company Owner can require it (Settings → Security). Outside the local profile identity-service
needs `MP_CRYPTO_MASTER_KEY_1` (32 random bytes, base64) to encrypt the authenticator secrets.
Locally the key is read from `.tools/local-secrets.yml` (git-ignored). On a fresh clone create it with a
key of your own, for example from `openssl rand -base64 32`:

```yaml
mailpilot:
  crypto:
    master-keys:
      k1: <your base64 key>
```

identity-service signs real tokens with the same local dev key, so dev tokens and real tokens both work. Never use dev keys or `root` credentials
outside a developer machine.

## Layout

```
backend/   Maven multi-module: platform-libs (common-web, common-tenant, common-security, common-events,
           common-messaging, common-crypto, common-audit, common-test), gateway, services/*
docs/adr/  architecture decision records
.github/   CI workflow
frontend/  React + TypeScript + Vite + Ant Design
tools/     dev-token (local JWTs)
```
