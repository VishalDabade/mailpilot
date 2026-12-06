# Architecture decision records

One file per decision. Status values: Proposed, Accepted, Superseded by NNNN.
Decisions marked "Accepted (working default)" follow the recommendations in `project_plan.md`
section 5.3 and become final when the plan is signed off (section 0.3).

| ADR | Decision | Plan ref |
|---|---|---|
| [0001](0001-service-granularity.md) | Coarse-grained services per capability domain | D-01 |
| [0002](0002-identity-provider.md) | Own Spring Authorization Server | D-02 |
| [0003](0003-tenant-isolation-mysql.md) | Shared schema, `@TenantId`, SQL tenant guard | D-03 |
| [0004](0004-messaging-rabbitmq-outbox.md) | RabbitMQ with transactional outbox | D-04 |
| [0005](0005-heavy-sql-access.md) | JPA for CRUD, JdbcClient for bulk SQL | D-05 |
| [0006](0006-super-admin-ui.md) | Super Admin UI in the same frontend | D-11 |
| [0007](0007-cloud-provider.md) | AWS | D-12 |
| [0008](0008-e2e-test-tool.md) | Playwright for E2E | D-15 |
| [0009](0009-database-mysql.md) | MySQL instead of PostgreSQL | CR-001 |
| [0010](0010-field-encryption.md) | JDK AES-GCM envelope encryption behind a KMS interface | 9.6, 9.7 |
