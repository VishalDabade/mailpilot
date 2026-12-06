# 0001 — Coarse-grained services per capability domain

Status: Accepted (working default)

## Context
MailPilot has about 40 product modules. A single monolith would couple sending throughput to UI
traffic; fine-grained microservices would multiply operational cost for a small team.

## Decision
One service per capability domain (identity, platform, audit, audience, campaign, delivery,
engagement, notification, analytics, asset, render, and later ones; plan 6.2). Each service is
internally modular by feature (`<feature>/api|application|domain|infrastructure`), owns one MySQL
database and talks to others through REST (queries) and domain events (changes). ArchUnit tests
enforce the layering.

## Consequences
- Sending and tracking can scale independently from the UI-facing services.
- Cross-service reads need APIs or event-fed read models; no cross-database joins.
- New modules go into an existing service unless they have their own scaling or isolation need.
