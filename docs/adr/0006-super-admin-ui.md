# 0006 — Super Admin UI in the same frontend

Status: Accepted (working default)

## Decision
The platform console lives in the same React codebase under `/platform/**` with its own shell
and its own OAuth client id (platform users only, MFA required). It can be served on a separate
host. Shared components, API client and design system are reused.

## Consequences
One build and dependency set; route-level code splitting keeps tenant bundles free of platform code.
