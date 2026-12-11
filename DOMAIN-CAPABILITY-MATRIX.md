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

## M2 — Employment lifecycle integrity

The employment aggregate enforces lifecycle input integrity at the domain
boundary:

- Suspension and termination reasons are required, trimmed, and limited to
  500 characters so events and audit records cannot carry blank or unbounded
  free-form values.
- Invalid lifecycle commands fail before status, version, timestamps, or
  domain events are mutated.
- Termination remains terminal; duplicate termination and position changes
  after termination are rejected.
- No-op position updates do not advance the aggregate version.
- Position assignments are immutable effective-dated intervals with inclusive
  boundaries; changing a position closes the prior interval on the preceding
  day and opens the next interval on the requested effective date.
- Position history can be queried for a business date and is exposed as an
  immutable snapshot. A position change emits a `PositionAssigned` event.
- Employment termination closes the latest open position assignment on the
  effective termination date. Backdated assignments and termination before a
  future-dated latest assignment are rejected.

These checks are domain invariants, not HTTP validation. Adapters and command
handlers must preserve the same semantics. Historical corrections should be
introduced as explicit audited correction workflows rather than rewriting
closed intervals silently.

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
