# 0005 — JPA for CRUD, JdbcClient for heavy SQL

Status: Accepted (working default)

## Decision
Spring Data JPA for entity CRUD. Spring `JdbcClient` for segment resolution, bulk imports,
analytics and the outbox, written in repository classes that take the tenant as the first
parameter. All SQL passes the SQL tenant guard (ADR 0003).

## Consequences
Bulk paths avoid ORM overhead; hand-written SQL needs review and integration tests on MySQL.
