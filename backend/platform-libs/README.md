# platform-libs

Shared libraries used by every MailPilot service. Each is a Spring Boot auto-configuration: add the
dependency and it switches on. MailPilot serves one organization, so there is no tenant library and
no tenant column anywhere.

| Module | Purpose |
|---|---|
| `common-web` | `ApiResponse<T>`, `ApiErrorResponse`, `MailPilotException` types, one `GlobalExceptionHandler` (PostgreSQL unique violation → 409 `DUPLICATE`, lock failure → 503), `PageQuery` + `@QuerySpec` (paging, sort, filter whitelist), UUIDv7 ids, correlation id |
| `common-security` | Every endpoint needs a valid JWT: `MailPilotPrincipal` (roles, permissions, `ALL`/`OWN` scopes), `@RequiresPermission("module.submodule.action")`, 401/403 in the standard envelope, every denial passed to an `AccessDeniedRecorder`, `X-User-Id` must match the token. Tests: `@Import(TestJwtConfiguration.class)` + `TestJwt.user()` (common-test) |
| `common-audit` | `AuditedEntity` (UUIDv7 id, created/updated at and by, `version`, `deleted_at`), `@SoftDeletable`, `@Sensitive` masking, field-level `AuditEvent`s stored through the outbox as `audit.entity.changed.v1` |
| `common-events` | `EventPublisher` (transactional outbox in PostgreSQL), `EventHandler` (in-service delivery, exactly once per handler, backoff retries, DEAD letters, `SKIP LOCKED`), signed HTTP push between services (`mailpilot.events.http.*`, HMAC-signed `POST /internal/events`) |
| `common-storage` | `FileStorage` on the local disk (no S3): `store(area, name, stream)` → `StoredFile(key, size, sha256)`, size limit, atomic writes, keys that can never leave the root |
| `common-crypto` | Envelope encryption for secrets (ESP keys, SMTP passwords, DKIM keys), signed tokens for tracking and unsubscribe links, hashing |
| `common-test` | `@MailPilotIntegrationTest` (real PostgreSQL, own database per suite, skipped if none), `MailPilotArchitectureRules`, `TestJwt`, `TestIds`. Use with `<scope>test</scope>` |

## One database, tables per service

All services share the PostgreSQL database `mailpilot` and its one schema. Each service owns its
tables (listed in `docs/database.md`) and never reads another service's tables.

Infrastructure tables carry the service prefix set in `mailpilot.service-prefix`:

| Setting `mailpilot.service-prefix: identity` gives | |
|---|---|
| `identity_outbox_event`, `identity_processed_event` | outbox and inbox (common-events) |
| `flyway_history_identity` | Flyway history (`spring.flyway.table`) |

Each service creates its outbox tables in its own first migration, from
`META-INF/mailpilot/events-schema.sql` with `${prefix}` replaced. At start-up `OutboxSchemaCheck`
fails fast if they are missing. Library tests set `mailpilot.events.create-schema=true` instead;
services never do.

## Using them in a service

```xml
<dependency>
    <groupId>com.mailpilot</groupId>
    <artifactId>common-security</artifactId>   <!-- brings common-web -->
    <version>${project.version}</version>
</dependency>
```

```java
@Entity
@Table(name = "contact")
@SoftDeletable
public class Contact extends AuditedEntity { ... }

@GetMapping
@RequiresPermission("audience.contact.view")
public ApiResponse<List<ContactDto>> list(
        @QuerySpec(sortable = {"email", "createdAt"}, filterable = {"status"}, defaultSort = "createdAt,desc")
        PageQuery query) { ... }

throw NotFoundException.of("Contact");                     // → 404 CONTACT_NOT_FOUND
```

Never add your own `@EnableJpaAuditing`; common-audit enables it.

Settings: `mailpilot.service-prefix` (required with common-events), `mailpilot.web.default-page-size`
(20), `mailpilot.web.max-page-size` (200), `mailpilot.storage.root` (`./storage`),
`mailpilot.storage.max-file-size` (25MB).

## Running the PostgreSQL integration tests

Annotate with `@MailPilotIntegrationTest(properties = "mailpilot.test.database=mailpilot_<module>_test")`.
The PostgreSQL server is, in order:

1. `MAILPILOT_TEST_DB_URL` / `MAILPILOT_TEST_DB_USER` / `MAILPILOT_TEST_DB_PASSWORD`: an existing
   server; the user needs `CREATEDB`;
2. Testcontainers (`postgres:17`) if Docker is available, as in CI;
3. otherwise the test is skipped.

Each suite gets its own database, created on demand, never the real `mailpilot` database.

```bash
export MAILPILOT_TEST_DB_URL="jdbc:postgresql://127.0.0.1:5432/postgres"
export MAILPILOT_TEST_DB_USER=postgres MAILPILOT_TEST_DB_PASSWORD=postgres
./mvnw verify
```
