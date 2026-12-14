# Maven build and dependency contract

## Shared parent

The repository inherits build conventions from the published shared parent:

- Group: `tech.kayys.numou`
- Artifact: `numou-parent`
- Version: `0.1.0-SNAPSHOT`
- Package repository: `https://maven.pkg.github.com/andalus-ai/numu`

The parent source of truth is `core/parent/pom.xml` in `andalus-ai/numu`. Workforce intentionally uses an empty `relativePath`: a consumer must resolve the published artifact and must not depend on a sibling checkout of the monorepo.

## Package credentials

The shared parent and Foundation/Ecosystem artifacts are hosted in GitHub Packages. The included `.mvn/settings.xml` activates the package repository and reads credentials from environment variables:

- `GITHUB_ACTOR`: GitHub username or Actions actor.
- `GITHUB_TOKEN`: token with read access to the `andalus-ai/numu` packages.

For local builds, export a GitHub token with package read access before invoking Maven. Do not commit credentials or a personal access token.

## Build

From the repository root:

```bash
export GITHUB_ACTOR="<your-github-username>"
export GITHUB_TOKEN="<token-with-packages-read>"
mvn --batch-mode --no-transfer-progress --settings .mvn/settings.xml verify
```

The root reactor includes the Workforce, HRIS, Attendee, Leave, Talent and BOM aggregators. Nested capability aggregators are included once through their parent modules; the legacy `leave/bom` descriptor is not part of the reactor because it duplicates the platform BOM artifact identity.

## External artifacts

The reactor consumes shared artifacts such as `numou-foundation`, `numou-foundation-application` and `numou-ecosystem-domain` at the aligned platform version. These are not copied into Workforce and remain owned by Core/Ecosystem.

A successful XML/topology check does not prove Maven dependency resolution. The Maven Verify workflow is the authoritative build signal. If the shared parent or required packages have not yet been published to GitHub Packages, the workflow must fail visibly rather than silently falling back to a local monorepo path.


## Quarkus platform alignment

Workforce deliberately inherits the Quarkus platform BOM from the shared
`tech.kayys.numou:numou-parent`; it must not define a competing
`quarkus.platform.version` or import a second Quarkus BOM in this repository.
The shared parent keeps the optional Quarkus runtime stack managed-only, so
framework-neutral Workforce domain, SPI and application modules do not acquire
Quarkus runtime dependencies transitively.

- Java baseline: 21 (Quarkus 4 minimum).
- Current shared-parent source baseline: Quarkus 4.0.1.
- Target patch update: Quarkus 4.0.2, tracked centrally in
  [Core PR #2181](https://github.com/andalus-ai/numu/pull/2181).
- Workforce will consume 4.0.2 only after the Core change is merged and the
  updated shared parent is published to the configured GitHub Packages
  repository. Do not publish that package from a downstream capability repo.

The Workforce repository currently has no Quarkus runtime adapter. If a
Quarkus host integration is needed, add it as an optional adapter/runtime
module with explicit dependencies; do not introduce Quarkus APIs into domain,
SPI or application modules.
