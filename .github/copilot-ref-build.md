# Build & CI Reference

> **Read this when**: You need to build, run CI, fix build failures, or understand Maven profiles.

## Current baseline

| Component | Value |
|---|---|
| Java | 25 |
| Tycho | 5.0.4 |
| Eclipse target | Eclipse 2026-12 / Platform 4.42 |
| Target definition | `sandbox_target/eclipse.target` |

```bash
export JAVA_HOME=/usr/lib/jvm/temurin-25-jdk-amd64
export PATH=$JAVA_HOME/bin:$PATH
java -version
mvn -version
```

An `UnsupportedClassVersionError` normally means Maven is running with Java 17 or earlier. The version shown by `mvn -version`, not only the shell's `java -version`, must be Java 25.

## Maven Wrapper maintenance

The Maven runtime is pinned by `.mvn/wrapper/maven-wrapper.properties`.
Dependabot's Wrapper generator runs Maven recursively in a reduced checkout
without OSGi manifests, so Tycho fails before the Wrapper goal can execute.
The Maven entry in `.github/dependabot.yml` therefore excludes routine version
updates only for `org.apache.maven:apache-maven`; ordinary Maven dependencies and
GitHub Actions remain managed by their existing update schedules.

Maintain the Wrapper through a reviewed toolchain PR. Update its distribution URL
and SHA-256 checksum together, verify the downloaded distribution against the
Apache release checksum, and qualify the change through the Java 25/Tycho build,
Oomph workspace, and Linux/Windows distribution workflows before merging.
Revisit the exception when Dependabot can generate the Wrapper without loading
the incomplete Tycho reactor.

## Maven profiles

| Profile | Purpose | Command |
|---|---|---|
| default development reactor | Bundles, features, and tests | `mvn -T 1C clean verify` |
| `product` | Materialized Eclipse product | `mvn -Pproduct -T 1C clean verify` |
| `repo` | p2 update site | `mvn -Prepo -T 1C clean verify` |
| `jacoco` | Coverage reports | `mvn -Pjacoco -T 1C clean verify` |
| `reports` | Maven test reports | `mvn -Preports -T 1C clean verify` |
| `distribution` | Product, update site, install/start/cleanup verification | `mvn -Pdistribution clean verify` |

Do not add Maven parallelism to the `distribution` command. Product and p2 repository assembly must complete before the final verification module executes.

## Makefile shortcuts

```bash
make dev
make dev-notests
make product
make repo
make release
make test
make clean
```

## UI tests on Linux

Most PDE/SWTBot tests require a display:

```bash
xvfb-run --auto-servernum --server-args="-screen 0 1600x1200x24" \
  mvn clean verify
```

CI verifies that the required Eclipse desktop runtime is present before starting those tests.

## Quality and security gates

- **JUnit/Maven** is the executable correctness authority.
- **SpotBugs** and **Checkstyle/Codacy** report code-quality findings.
- **CodeQL** performs security analysis.
- **JaCoCo** produces module and aggregate coverage evidence.
- **Test Source Inventory** checks that source tests and reported counts remain traceable.
- **Capability Inventory** checks `docs/capabilities.json` and generated Markdown.
- **Distribution Smoke Test** builds, installs, starts, and exercises the published artifacts.
- **Eclipse Help screenshots** reproduces committed UI evidence from a real workbench.

A green lightweight inventory gate does not replace Maven, distribution, or SWTBot evidence.

## Maven dependency caches

The Maven verification workflow gives its reactor build and Oomph job separate
dependency-cache keys. The pinned JDT contract validation, quality reactor and
patched JDT preview use the same policy, with distinct job namespaces.
The complete build and coverage archives are searched separately from smaller
Oomph and scanner fallbacks. GitHub searches all keys in the PR before searching
the default branch, so merely putting a smaller fallback last can still hide a
complete archive on `main`. The partial lookup therefore runs only when the
complete restore's `cache-matched-key` is empty; a prefix match is already usable
even when `cache-hit` is false. See the [GitHub cache matching contract](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching#cache-key-matching).
Coverage and Oomph first search only coverage archives across all available branch scopes,
then search build archives in a separate step, and finally fall back to Oomph
only if both complete lookups miss. A PR-local build archive must not hide a
coverage archive on `main`, whose verified dependency set includes report plugins.
Coverage retains the first lookup's canonical quality `cache-primary-key`, even
when a build or Oomph archive seeds the run. Oomph retains its own lookup-only
primary key and saves only on `main` when both complete lookups miss.

Full build and coverage archives are saved only on `main` after their gates pass.
The build producer also runs the isolated SDK-bootstrap tests before saving,
using the same Maven command as Oomph. Both complete producers run the standalone
Oomph unit tests with `./mvnw --batch-mode --no-transfer-progress -f sandbox_oomph/pom.xml test`
before collecting JUnit results and saving. That POM is outside the main reactor
and declares its own test dependencies; executing its tests includes those dependencies
in the verified archive. Native fresh/update and public-installer checks remain separate.
Both producers also execute `./mvnw --batch-mode --no-transfer-progress -f sandbox_common_test/pom-cleanup-review.xml test`
before saving, qualifying the alternate Cleanup Review POM's own test dependencies.
Canonical producer and consumer keys include `**/pom-cleanup-review.xml` alongside standard POMs.
The nested `sandbox_common_test/target/cleanup-review/surefire-reports` are included
in JUnit collection, raw uploads and the build-provenance raw-report fallback.
The `consumer-e2e` Failsafe profile remains a separate qualification.
These PR verification jobs restore available
archives without writing large private copies that compete
with the shared main archives for the repository cache budget. Successful main
prefix hits may still produce an updated archive under the new primary key.
Each producer saves only its own namespace; Oomph
does not publish its smaller repository under a full-build key. This prevents a small core-only build from
occupying the same immutable cache key while omitting the SDK bootstrap or Oomph
plugins. The Maven Wrapper distribution has a separate key based only on its
properties, so changing a POM does not require downloading Maven again.

The Core Module Build consumes the completed verification cache through the shared
cache action and runs the pinned Maven Wrapper with the same Java version as the
main build. Its PR filters include the parent POM, wrapper and shared cache action
so changes to these inputs also execute the core-module tests.

CodeQL and Codacy also restore dependencies before provisioning the SDK. They
prefer an exact previously completed scanner cache, then search complete reactor
archives across branch scopes. Older scanner and Oomph archives are considered
only if neither lookup found a cache.
CodeQL saves its completed dependency set only on `main` and only when it did not
restore a complete reactor archive. This prevents a second full copy under a
scanner key. The save remains immediately after the Maven build, so a later
analysis failure does not discard successful dependency downloads. Its
key retains the `Linux-maven-` family used by downstream workflows and includes
the SDK qualification, bootstrap sources, Maven configuration and scanner
workflows. Codacy reuses these archives without writing a competing copy. Both
scanners restore the shared Wrapper cache separately; a Wrapper hit alone is not
evidence that dependencies were restored.

The Help, patched-preview and SWT before/after jobs also separate repository
restores from explicit saves on `main` after their final verification gates.
They retain the restore step's primary key rather than recomputing it after the
build. The Patched-JDT bundle build also restores the shared verified archive.
Its target-compatibility job still resolves the target into a separate empty Maven
repository for the manifest checks. That job and the cleanup-image build retain
[setup-java's read-only cache mode](https://github.com/actions/setup-java#read-only-caches)
on non-main refs. Dedicated Wrapper caches, the qualified benchmark dependency
handoffs and the Windows distribution cache keep their existing policies.

A cache hit does not establish dependency completeness or replace a Maven command.
Declared versions are still resolved, qualified SDK hashes are still checked, and
new or missing dependencies may still require network access. An exact cache hit
cannot be extended in place; the job-specific keys include the dependency and
workflow configuration so changes to those inputs create a new cache entry.

Before the SDK bootstrap starts, discard only `*.lastUpdated` transfer-failure
markers from the restored default Maven repository. Cached HTTP 429/not-found
results must not prevent a later job from retrying a missing dependency. JARs,
POMs, checksums and repository provenance remain intact. This replaces the broad
`--update-snapshots` workaround in the build and coverage jobs. The qualified SDK
bootstrap still refreshes a source snapshot whose bytes differ from the pinned
receipt and verifies every required SHA-256 after acquisition; no digest check or
test is skipped. Current network failures still fail the build normally.

## Build outputs

- Product archives: `sandbox_product/target/products/`
- Update site: `sandbox_updatesite/target/repository/`
- Module coverage: `<module>/target/site/jacoco/`
- Distribution evidence: `target/distribution-verification/`

## Target platform

`sandbox_target/eclipse.target` resolves Eclipse 2026-12, the matching Orbit aggregation, EGit and SWTBot. A separate Orbit maven-osgi 4.42.0 location supplies the four Bouncy Castle bundles. The target and Tycho extra requirements select OSGi version 1.87.0 for `bcutil`, `bcprov`, `bcpkix` and `bcpg`, corresponding to Maven version 1.87.

Declare shared p2 build dependencies as selected units in that target. Global parent POM p2 repositories add their entire contents to each module's available target and can make p2-to-Maven dependency mapping expensive. JustJ is scoped to `sandbox_product/pom.xml`; the update site uses `addIUTargetRepositoryReferences` with `filterProvided` to publish external dependency sources. The target-only module unbinds the inherited SpotBugs `analyze-compile` execution because it has no bytecode; its target validation and packaging remain active.

When the Eclipse or Tycho baseline changes, update all active build, product, contributor Oomph, capability, and documentation references in the same reviewed change. `RepositoryBaselineConsistencyTest` rejects contradictory active values. Frozen migration corpora and their separate QA configurations retain their own exact pins; historical screenshot provenance must not be relabelled.

## Troubleshooting

| Problem | Likely cause | Action |
|---|---|---|
| `UnsupportedClassVersionError` | Maven uses an older JDK | Set `JAVA_HOME` to Java 25 and re-check `mvn -version` |
| Tycho/p2 resolution failure | Repository or target mismatch | Compare `pom.xml` with `sandbox_target/eclipse.target` |
| Product assembles but install verification fails | p2 metadata or category mismatch | Run the sequential `distribution` profile |
| SWTBot timeout or missing shell | No display or stale workspace state | Use Xvfb and inspect uploaded SWTBot diagnostics |
| Unused imports or NLS errors | Eclipse compiler conventions | Remove imports and add required NLS markers |
| Screenshot mismatch | UI state or real rendering changed | Diagnose state isolation; do not accept unrelated baselines |
