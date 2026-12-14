# Repository instructions

## Scope
- This repository owns workforce, talent, leave and attendee bounded-context
  behavior only.
- Keep the framework reusable. Do not introduce product-specific assumptions
  for a single ERP, HRIS vendor, customer or deployment topology.
- Do not move canonical Identity, Party, Organization, Scheduling, Finance,
  Security, Tenancy or Document ownership into Workforce.

## Dependency direction
- Domain modules contain business rules and value types; no HTTP, SQL, framework
  runtime or vendor SDK dependencies.
- Application modules orchestrate use cases and depend on domain plus ports.
- SPI modules define outbound contracts; adapters implement them.
- Persistence modules own database mappings and migrations.
- Cross-capability dependencies must target published public artifacts and
  contracts, never source paths or implementation internals.
- Avoid cyclic Maven dependencies. Prefer stable IDs, reference types, and
  versioned integration events across bounded contexts.

## Multi-tenancy and security
- Derive tenant scope from trusted Tenancy context, never from an untrusted
  request field alone. Application use cases should consume
  `WorkforceTenantContextProvider`; inbound adapters must populate it only
  after authentication and active-tenant membership verification. Never accept
  a tenant ID from command DTOs or request payloads.
- Include tenant scope in all tenant-owned reads and writes, uniqueness
  constraints, background jobs, outbox records and idempotency keys.
- Authorize every state-changing use case through Security/application ports.
- Prevent cross-tenant lookups, including by globally unique IDs.
- Never log credentials, tokens, payroll bank details or sensitive employee
  personal data.

## Workforce data integrity
- Model employment and assignment history explicitly; do not overwrite
  historical facts when a new effective-dated record is required.
- Use explicit effective dates and timezone-aware instants for lifecycle and
  attendance events.
- Make retries safe. State-changing commands and event consumers should have
  stable idempotency semantics.
- Payroll is a calculation and orchestration capability here; Finance remains
  the owner of payment execution and ledger postings.
- Keep sensitive HR attributes behind purpose-specific authorization and
  minimize them in read models and event payloads.

## Verification
- Add unit tests for domain invariants and application orchestration.
- Add adapter integration tests for database constraints and transaction
  boundaries.
- Add architecture tests for forbidden dependency directions where feasible.
- Run the narrowest relevant tests, then the complete reactor build once shared
  parent/BOM/Foundation artifacts are available.
- Report unavailable dependencies and unexecuted checks explicitly; never
  represent XML validation as a successful Maven build.

## Changes
- Prefer one coherent PR per milestone rather than many tiny PRs.
- Update `DOMAIN-CAPABILITY-MATRIX.md` when ownership or public dependencies
  change.


## Tenant ownership implementation gates
- A Worker's tenant is immutable after creation. JDBC updates must constrain by the persisted tenant and must never rewrite `tenant_id` from an aggregate snapshot.
- Do not treat globally unique UUIDs as authorization. Application lookups must use the verified `WorkforceTenantContext` and tenant-scoped repository methods; legacy unscoped repository methods are not approved for new use cases.
- Employment-to-worker ownership must be persisted before compensation can be tenant-scoped. Never infer ownership from a request, a compensation row, or a globally unique employment ID.
- Compensation reads, writes, corrections, row locks and outbox records remain a multi-tenant rollout blocker until a reviewed migration establishes tenant ownership and all SQL predicates include that tenant.
- Existing data must be explicitly mapped and audited before any tenant column becomes NOT NULL. A migration must fail closed when an employment cannot be mapped; never assign a default tenant or leave tenant metadata null for newly written events.


## Employment tenant ownership rules
- Every new Employment aggregate must carry the verified `TenantId` resolved by `WorkforceTenantContextProvider`; never accept tenant identity from `StartEmploymentCommand` or request payloads.
- Employment persistence must store `tenant_id` and `worker_id` together and enforce a composite foreign key to `workforce_workers(tenant_id, id)`. A worker UUID alone is not proof of tenant ownership.
- Tenant-facing employment lookups, existence checks and deletes must use the `TenantId` overloads. The inherited/unscoped repository methods are legacy migration surfaces and must not be called from tenant-facing use cases.
- Position assignment history is part of the Employment aggregate and must be persisted in the same transaction as its root row.
- Never migrate or infer tenant ownership for existing employment records without a verified worker mapping and an auditable, fail-closed backfill.


## Tenant-scoped Employment lifecycle
- Every Employment lifecycle command must resolve the verified tenant through
  `WorkforceTenantContextProvider` and load the aggregate through the
  tenant-scoped `EmploymentRepository.findById(TenantId, EmploymentId)`
  contract before mutation.
- A missing result under the active tenant is intentionally indistinguishable
  from an unknown Employment ID; do not fall back to a global lookup.
- Do not add tenant identifiers to command DTOs as a substitute for trusted
  context. Persist and publish only after the tenant-scoped aggregate has been
  loaded and validated.

- Position-assignment use cases must resolve the same verified tenant and
  tenant-scope both Worker and Employment lookups before policy evaluation.
  Position master-data tenant ownership is a separate unresolved contract;
  do not infer it from a globally unique Position ID.
