# MailPilot

Multi-tenant email marketing SaaS. Plan: [project_plan.md](project_plan.md) · Scope:
[mailpilot_product_scope.md](mailpilot_product_scope.md) · Reference architecture:
[project_strands_ref.md](project_strands_ref.md).

**Status:** restarted on 2026-12-07 from the sign-in process only (see plan section 14). The earlier
full Phase 1 is kept on the branch `archive/phase1-full`.

## What is here

- **identity-service** (port 9083 locally): the sign-in page, OAuth2/OIDC authorization server
  (authorization code + PKCE, client `mailpilot-web`), access and ID tokens, sign-out, and lockout after
  5 wrong passwords for 15 minutes. Database `mp_identity`, created on first start (Flyway `V1__identity.sql`).
- **frontend** (port 5174): sign-in card, OIDC callback, and a home page showing who is signed in, with
  a Sign out button.

## Prerequisites (local)

| Tool | Version | Note |
|---|---|---|
| JDK | 21 | Local copy in `.tools/jdk-21` (git-ignored) |
| Maven | 3.8+ | Set `JAVA_HOME` to the JDK 21 folder |
| MySQL | 8.0+ on `localhost:3306` | Local dev user `root` / `root` (override with `MP_DB_USERNAME`, `MP_DB_PASSWORD`). Or `docker compose up -d`. |
| Node.js | 22+ | Frontend |

## Build and test

```bash
cd backend
JAVA_HOME="<repo>/.tools/jdk-21" mvn verify          # tests (MySQL integration), ArchUnit, Spotless check
JAVA_HOME="<repo>/.tools/jdk-21" mvn spotless:apply  # fix Java formatting

cd frontend
npm run lint && npm run typecheck && npm test && npm run build
```

On Windows, stop a running identity-service before `mvn verify`: its jar is locked and repackaging fails.

## Run locally

```bash
# 1. dev signing keys (once), written to .tools/dev-keys (git-ignored)
mkdir -p .tools/dev-keys
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out .tools/dev-keys/jwt-private.pem
openssl pkey -in .tools/dev-keys/jwt-private.pem -pubout -out .tools/dev-keys/jwt-public.pem

# 2. identity-service (from its module folder so the relative key paths resolve)
cd backend/services/identity-service && java -jar target/identity-service-0.1.0-SNAPSHOT.jar

# 3. frontend
cd frontend && npm install && npm run dev     # http://localhost:5174 → Sign in
```

Local accounts (seeded by the local profile only):

| Account | Email | Password |
|---|---|---|
| MailPilot staff admin | `admin@mailpilot.local` | `Admin#Local2026` |
| Demo company owner | `owner@demo.local` | `Owner#Local2026` |

Never use the dev keys, these passwords or `root` credentials outside a developer machine. Outside the
local profile identity-service needs `MP_IDENTITY_ISSUER`, `MP_WEB_ORIGIN`, `MP_JWT_PRIVATE_KEY`,
`MP_JWT_PUBLIC_KEY`, `MP_DB_USERNAME`, `MP_DB_PASSWORD`, and optionally `MP_BOOTSTRAP_ADMIN_EMAIL` /
`MP_BOOTSTRAP_ADMIN_PASSWORD` for the first staff account.

## Layout

```
backend/   Maven parent and services/identity-service
frontend/  React + TypeScript + Vite + Ant Design (sign-in and home page)
docs/adr/  architecture decision records
.github/   CI workflow
```
