# MailPilot

Email marketing application for one organization: contacts, lists, groups and segments; an email
builder and templates; campaigns and sending; tracking and reports; automation; signup forms and
landing pages; integrations.

- Scope: [`module.md`](module.md)
- Plan, decisions and build order: [`project_plan.md`](project_plan.md)
- Coding standards: [`docs/coding-standards.md`](docs/coding-standards.md)
- UI library (Ant Design 6): [`docs/ui-library.md`](docs/ui-library.md)
- Reusing HRMS code: [`docs/reference-guide.md`](docs/reference-guide.md)
- Tables and their owners: [`docs/database.md`](docs/database.md)

## Stack

Java 21 · Spring Boot 3.5 · Spring Cloud Gateway · PostgreSQL 17 (one database, `mailpilot`) ·
local disk for files · React 18 · Ant Design 6 · Vite 6 · TypeScript. No Redis, no RabbitMQ, no
S3.

| Part | Port | Folder |
|---|---|---|
| gateway | 9080 | `backend/gateway` |
| identity-service | 9081 | `backend/services/identity-service` |
| platform-service | 9082 | `backend/services/platform-service` |
| audience-service | 9083 | `backend/services/audience-service` |
| content-service | 9084 | `backend/services/content-service` |
| campaign-service | 9085 | `backend/services/campaign-service` |
| delivery-service | 9086 | `backend/services/delivery-service` |
| frontend (dev server) | 5173 | `frontend` |
| PostgreSQL | 5432 | `docker-compose.yml` |
| Mailpit (catches all local email) | 1025 SMTP, 8025 web | `docker-compose.yml` |

The other services (campaign, delivery, automation, analytics, integration) are added by
their build steps; ports 9085 to 9089 are reserved for them. Uploaded files (such as
the company logo) are stored under `storage/` (`STORAGE_ROOT`), never in a cloud store.
Services send each other events over signed HTTP (`/internal/events`, never routed by the gateway);
the shared secrets have local defaults and must be set (`EVENTS_SECRET_IDENTITY`,
`EVENTS_SECRET_AUDIENCE`, `EVENTS_SECRET_CONTENT`, `EVENTS_SECRET_DELIVERY`, `EVENTS_SECRET_CAMPAIGN`) everywhere else.
Images in the media library are served from signed public links at `/media/...` so email programs can
load them; set `MEDIA_LINK_SECRET` and `MEDIA_PUBLIC_URL` (an address that passes `/media/{image id}/...` to the
gateway; `/media` and `/media/deleted` themselves are pages of the web app).
identity-service and platform-service send email over SMTP (`SMTP_HOST`, `SMTP_PORT`, `SMTP_SECURITY`,
`SMTP_USERNAME`, `SMTP_PASSWORD`, `MAIL_FROM`); links in emails lead to `APP_URL`. Locally that is Mailpit.

## Run locally

Portable tools live in the git-ignored `.tools` folder (JDK 21, Maven 3.9, Node 22).

```bash
# 1. Database and mail catcher (needs Docker)
cp .env.example .env
docker compose up -d

# 2. Development signing key for access tokens (once)
java tools/dev-token/DevToken.java --init

# 3. Backend: build and test
cd backend
./mvnw verify                         # Windows: mvnw.cmd verify

# 4. Run a service and the gateway (each in its own terminal)
./mvnw -pl services/identity-service spring-boot:run
./mvnw -pl services/platform-service spring-boot:run
./mvnw -pl services/audience-service spring-boot:run
./mvnw -pl services/content-service spring-boot:run
./mvnw -pl services/campaign-service spring-boot:run
./mvnw -pl services/delivery-service spring-boot:run
./mvnw -pl gateway spring-boot:run

# 5. Frontend
cd ../frontend
npm install
npm run dev                           # http://localhost:5173
```

### First sign-in

MailPilot is invite only. At its first start identity-service creates the roles and one Super Admin
from configuration:

| Setting | Default (development) |
|---|---|
| Email | `admin@mailpilot.local` |
| Password | `Change-me-now-2026` (`BOOTSTRAP_ADMIN_PASSWORD`) |

Open http://localhost:5173, sign in, and choose a new password when asked. Invite everyone else
from **Team & roles → Users**. Invitation and password reset links go to the mail catcher
(http://localhost:8025) and, while `LOG_ACCOUNT_LINKS` is true, to the identity-service log.
In production set `BOOTSTRAP_ADMIN_PASSWORD`, `LOG_ACCOUNT_LINKS=false` and
`SESSION_COOKIE_SECURE=true`. Also set `MAILPILOT_ENVIRONMENT=production` (or any name but `local`):
every service then refuses to start while a development value is still in use (the `local-dev-…`
secrets, the development `MASTER_KEY`, the default admin password or `LOG_ACCOUNT_LINKS=true`), and
its log names the settings to change.

Try the chain gateway → token → permission → service:

```bash
TOKEN=$(java tools/dev-token/DevToken.java --perms system.monitoring.view)
curl -H "Authorization: Bearer $TOKEN" http://localhost:9080/api/v1/identity/ping
```

Without Docker, `node tools/dev-mail/inbox.mjs` replaces Mailpit. The services read their database and
secrets from `.env.local` at the project root (never in git; see `.env.example`). For a local database
set `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER` and `DB_PASSWORD` there.

## Tests

- Backend: `./mvnw verify`. Integration tests need PostgreSQL: set `MAILPILOT_TEST_DB_URL`
  (see `backend/platform-libs/README.md`) or have Docker running; otherwise they are skipped.
- Frontend: `npm run lint`, `npm run typecheck`, `npm test`, `npm run build`.
- CI (`.github/workflows/ci.yml`) runs both, with a PostgreSQL 17 service so no test is skipped.
