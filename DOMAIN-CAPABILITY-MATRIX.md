# Workforce Domain-Capability Matrix

This matrix is the ownership contract for `andalus-ai/numou-workforce`.
It distinguishes the capabilities hosted in this repository from shared
platform capabilities that Workforce consumes.

## Capability ownership

| Capability | Owns | Explicitly does not own | Integration boundary |
|---|---|---|---|
| Workforce | Worker lifecycle, employment, positions, assignments, workforce planning and payroll calculation orchestration | Canonical person/party identity, organization master data, payment ledger | Identity/Party references; Organization references; Finance settlement contract |
| Talent | Talent profile, qualifications, skills, career plans, recruitment and talent review | Canonical person identity; general-purpose social graph | Identity/Party references; versioned talent events |
| Leave | Leave policy, entitlement, accrual, balance, request and approval | Generic calendar/shift scheduling | Approved leave event or scheduling availability port |
| Attendee | Context-specific attendee profile and participation metadata | Canonical person, customer or employee master | Party/person reference; event/program reference |
| HRIS integration | Mapping and synchronization with external HR systems | Workforce source-of-truth rules or shared domain ownership | Explicit anti-corruption layer and idempotent sync contract |

## Shared capability ownership

| Shared repository/capability | Owner | Workforce usage |
|---|---|---|
| Identity | `numou-identity` | Resolve identity subject; never store credentials locally |
| Party / Customer | Ecosystem / CRM capability | Reference canonical person or organization |
| Tenancy | Numou Core | Establish trusted tenant scope for every operation |
| Security | `numou-security` | Authorization decisions and policy enforcement |
| Finance | `numou-finance` | Payroll settlement, wallet/payment and ledger operations |
| Organization | Organization/Company capability | Reference legal entity, unit, branch and cost center |
| Scheduling | Scheduling capability | Worker resource availability and shift coordination |
| Document | `numou-document` | Store/retrieve employment and qualification documents by reference |
| Asset | `numou-asset` | Optional assignment of equipment/assets to workers |
| Social | `numou-social` | Optional professional/community graph; not the employee master |

## Dependency rules

1. Workforce may depend on public domain/API artifacts of shared capabilities;
   it must not depend on their database schema, repositories or adapters.
2. Shared capabilities must not depend on Workforce to represent a person,
   organization, payment, document or schedule.
3. Cross-repository events must be versioned, tenant-scoped, traceable and safe
   for duplicate delivery.
4. A consumer must persist its own processing/idempotency state. Event delivery
   is at-least-once unless a stronger transport guarantee is explicitly proven.
5. Payroll run approval and settlement are separate transitions. A retry must
   not duplicate a payment request or ledger posting.
6. Effective-dated employment, position and compensation facts must preserve
   history; corrections should be auditable rather than destructive.
7. PII and payroll data require least-privilege access, data minimization,
   retention rules and redacted observability.

## M2 — Employment and compensation history integrity

Employment lifecycle, position and compensation records are effective-dated
facts. The domain and application layers enforce the following contracts:

- Suspension and termination reasons are required, trimmed, and limited to
  500 characters. Invalid lifecycle commands do not mutate state or events.
- Termination is terminal; duplicate termination and position changes after
  termination are rejected. No-op position updates do not advance versions.
- Position assignments use immutable inclusive date intervals. Changes close
  the prior interval on the preceding day; history is queryable by business
  date. Termination closes the latest open assignment.
- Compensation terms preserve their inclusive effective interval after being
  ended. Historical payroll queries must continue to resolve the old terms for
  dates inside that interval.
- Compensation components cannot silently replace an existing component ID,
  and their currency must match the base-pay currency.
- Ending compensation terms is a one-way transition; duplicate end commands
  are rejected without another event.
- A new open-ended compensation revision must not overlap an existing revision
  for the same employment. Application validation gives a clear conflict;
  persistence adapters must enforce the interval constraint atomically to
  protect against concurrent writers.
- Retroactive corrections are append-only audit records linking the superseded
  terms revision to its replacement, with a business effective date, required
  reason, actor and recorded timestamp. The revision operation closes the
  superseded interval on the day before the replacement takes effect; it never
  deletes historical terms or mutates/deletes an accepted correction record.
  Closing the interval, inserting replacement terms/components and appending
  the correction must be one database transaction. Duplicate correction links
  must be rejected by durable storage.
- The compensation correction transaction appends its domain events to the shared
  Core `platform_outbox` table using the same JDBC connection and commit. Workforce
  does not own a second outbox schema. The Core V100 reliability migration must be
  applied before enabling this adapter; the shared relay must register its generic
  `JsonDomainEvent` fallback. The Workforce application now defines
  `WorkforceTenantContext` and `WorkforceTenantContextProvider` as the trusted
  identity boundary; adapters must resolve these from authenticated Tenancy and
  Security context, never from command/request data. This contract is not yet
  wired into compensation persistence: the current compensation tables and
  repository methods remain employment-scoped rather than tenant-scoped, and the
  outbox insert still writes a null tenant ID. Do not enable compensation outbox
  publication in a multi-tenant deployment until a separately reviewed migration
  backfills/proves employment-to-tenant ownership, tenant-scopes every read/write
  and correction lock, and writes the verified tenant ID into the outbox in the
  same transaction.

Workforce owns compensation inputs and effective-dated terms. Finance owns
payroll settlement, payment instructions and ledger posting. Historical
corrections must use an explicit audited correction workflow rather than
rewriting closed terms.

## Repository module inventory (current main branch)

| Module/path | Intended role | Current note |
|---|---|---|
| `workforce-domain` | Workforce aggregates and invariants | Domain |
| `workforce-spi` | Repository and integration ports | SPI |
| `workforce-application` | Workforce use cases | Application |
| `workforce-adapter` | Runtime/integration adapters | Adapter |
| `workforce-persistence-jdbc` | JDBC persistence | Persistence |
| `hris` | HRIS domain/integration module | Separate module |
| `talent/` | Talent domain and application | Nested capability |
| `leave/` | Leave domain, SPI, application and adapter | Nested capability |
| `attendee/` | Attendee domain, application and adapters | Nested capability |
| `bom/` | Dependency alignment | BOM |

The current root Maven reactor does not yet aggregate every top-level capability
directory. Several nested POMs also inherit from the former monorepo parent
through relative paths. These are extraction blockers, not proof that the
modules are independently buildable.

## Release gates

- [ ] Shared `numou-parent`, BOM and Foundation artifacts are published.
- [ ] All POMs use published parent/BOM coordinates; no path escapes this repo.
- [ ] Root reactor aggregates the intended modules exactly once.
- [ ] Clean checkout can run `mvn -B -ntp verify` using published dependencies.
- [ ] Unit, integration and architecture tests pass.
- [ ] Tenant isolation, authorization, idempotency and audit behavior are tested.
- [ ] Consumer contract tests cover Finance payroll settlement and Identity/
      Party references.
- [ ] Release workflow publishes immutable versioned artifacts and provenance.


## M2 tenant ownership — implementation status

The JDBC Worker adapter now preserves tenant ownership on updates: its update predicate includes the worker's tenant and it no longer writes `tenant_id` from the aggregate snapshot. This prevents a stale or incorrectly hydrated Worker object from moving a row between tenants.

This is a narrow persistence hardening step, not complete tenant isolation. The current repository still exposes legacy unscoped Worker methods, application handlers have not all been migrated to the verified context provider, and there is no durable JDBC Employment aggregate/ownership mapping in the current persistence module. Compensation tables are still keyed by employment without a tenant ownership relation; compensation queries/locks are not tenant-scoped and compensation outbox rows still carry null tenant metadata. These paths must remain disabled for multi-tenant production use until the follow-up gates are met.

Required next sequence:
1. Persist Employment with a tenant-bound Worker reference, enforcing a composite foreign key to `workforce_workers(tenant_id, id)`.
2. Introduce tenant-scoped Employment and Compensation repository contracts and migrate every application handler to `WorkforceTenantContextProvider`.
3. Backfill existing employment ownership from verified worker records; abort migration on unresolved or conflicting mappings.
4. Add tenant_id to compensation terms, components and corrections; enforce tenant-aware composite keys/foreign keys and interval exclusion constraints.
5. Add tenant-scoped predicates to all queries, updates, deletes, history reads and `FOR UPDATE` locks; write the trusted tenant ID into the shared outbox in the same transaction.
6. Prove cross-tenant denial and transactional outbox metadata with PostgreSQL integration tests before enabling the feature.


## M2 tenant-bound Employment ownership

Implemented on the tenant-bound Employment milestone branch:
- Employment now carries immutable tenant ownership as part of its aggregate identity and supports event-free reconstitution of persisted lifecycle/position-history state.
- `StartEmploymentHandler` resolves tenant and actor context through `WorkforceTenantContextProvider`, loads the Worker with the tenant-scoped Worker repository operation, and constructs Employment using that verified tenant.
- Employment repository SPI and in-memory adapter expose tenant-scoped find, list, exists and delete operations. Tenant ownership cannot be reassigned when an existing Employment ID is saved.
- PostgreSQL migration `V3__workforce_employment_tenant_ownership.sql` creates Employment and position-history tables. The composite foreign key `(tenant_id, worker_id) -> workforce_workers(tenant_id, id)` prevents cross-tenant Worker references.
- `JdbcEmploymentRepository` persists the aggregate root and complete position assignment history in one transaction, uses tenant-scoped predicates for scoped operations, and reconstitutes without emitting domain events.
- PostgreSQL integration tests cover tenant-filtered reads, composite-FK rejection, position history reconstitution and tenant-scoped deletion.

Remaining security work: legacy unscoped repository methods still exist for migration compatibility and must be removed or isolated after all consumers migrate. Employment lifecycle handlers other than start are not yet uniformly context-wired. Compensation persistence, row locks, correction retrieval and transactional outbox tenant metadata remain unscoped; compensation must not be enabled for multi-tenant production use until those paths are tenant-scoped and covered by cross-tenant transaction tests. Existing production data backfill must be audited before applying this schema to a populated deployment.


## M2 tenant-scoped Employment lifecycle

- `StartEmploymentHandler` and `TerminateEmploymentHandler` resolve tenant
  ownership from `WorkforceTenantContextProvider`; command DTOs do not carry
  tenant identifiers.
- Termination uses only the tenant-scoped Employment lookup. A foreign-tenant
  identifier produces the same not-found result as an unknown identifier and
  cannot mutate the aggregate or publish its termination event.
- The remaining legacy unscoped repository methods are migration-only. Any
  additional Employment use case must be migrated before multi-tenant rollout.

- `AssignPositionHandler` now resolves the verified tenant and tenant-scopes
  both Worker and Employment reads before applying assignment policy.
- Position master-data lookup remains unscoped because the current Position
  model/repository has no tenant ownership contract. Treat this as an explicit
  follow-up gate; matching organization references are not proof of tenant
  authorization.
