# 0009 — MySQL instead of PostgreSQL

Status: Accepted (product owner instruction, change request CR-001)

## Decision
MySQL 8.4 for every service database (`mp_<service>`). UUID v7 ids stored as `BINARY(16)`,
`DATETIME(6)` in UTC, `utf8mb4_0900_ai_ci`, InnoDB, Flyway with `flyway-mysql`.

## Consequences
- No row-level security: compensated by ADR 0003.
- No partial indexes or `jsonb`: JSON columns and composite indexes instead (plan 11.1.1).
- Partitioning by range on time columns for large event tables.
