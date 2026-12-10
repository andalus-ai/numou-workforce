# Numou Workforce

Composable workforce and people-operations capabilities for Numou products.

This repository is the independent home for workforce-domain capabilities. It is
not an ERP application and must remain usable as a set of modules in a modular
monolith or as independently deployed services where a deployment boundary is
justified.

## Current capability areas

| Area | Responsibility | Ownership rule |
|---|---|---|
| Workforce core | Worker, employment, position and position assignment | Owns employment relationships and workforce lifecycle |
| Talent | Talent profiles, recruitment and career capabilities | Owns talent-specific concepts; references canonical people/party identity |
| Leave | Leave types, entitlements, balances and requests | Owns absence policy and approval lifecycle |
| Attendee | Contextual attendee profiles for events/programs | Owns participation context, not canonical person identity |
| HRIS | HR information-system integration/domain adapters | Must not become a second source of truth for shared domains |

The repository also contains a BOM and adapter/application/SPI/persistence modules.
The module inventory and dependency rules are maintained in
[`DOMAIN-CAPABILITY-MATRIX.md`](DOMAIN-CAPABILITY-MATRIX.md).

## Architectural contracts

- **Identity** owns authentication subjects and identity credentials. Workforce
  stores stable references to canonical person/party records; it does not
  recreate identity or party master data.
- **Tenancy** establishes tenant context. Every tenant-owned command, query,
  repository operation and event must carry or derive a trusted tenant scope.
- **Security** authorizes actions. Application services depend on authorization
  ports/policies and must not infer permission from caller-supplied tenant IDs.
- **Finance** owns wallets, accounting, payment execution and ledger truth.
  Payroll calculates workforce obligations and requests settlement through
  explicit Finance contracts; it must not write Finance ledgers directly.
- **Organization** owns legal entities, organizational units and cost centers.
  Workforce references organization identifiers; it must not fork organization
  master data.
- **Scheduling** owns generic resource scheduling and availability. Workforce
  may expose worker/resource references and workforce-specific constraints.
- **Document** owns document storage and lifecycle. Workforce stores document
  references and metadata required for its own business process, not file blobs.

Cross-repository calls should use versioned public contracts or asynchronous
integration events. Do not import another repository's implementation or
persistence classes.

## Build and extraction status

This repository was extracted from the Numou monorepo and still contains Maven
parent references to the former monorepo layout. A standalone Maven build is
not considered verified until the shared Numou parent, BOM and Foundation
artifacts are published and every module resolves them without a relative path
outside this repository.

Do not claim a green Maven build based only on descriptor validation. The
repository-validation workflow checks XML well-formedness and declared reactor
module paths; it is a structural guard, not a substitute for `mvn verify`.

## Development

1. Read [`AGENTS.md`](AGENTS.md) and
   [`DOMAIN-CAPABILITY-MATRIX.md`](DOMAIN-CAPABILITY-MATRIX.md).
2. Keep domain modules framework- and adapter-independent.
3. Put use-case orchestration in application modules, ports in SPI modules,
   and technology-specific implementations in adapters/persistence modules.
4. Add tests for tenant isolation, authorization, idempotency, lifecycle
   transitions, and replay/concurrency behavior where applicable.
5. Preserve backwards-compatible public contracts or version them explicitly.

## License

See the repository license when one is added.
