# Build & CI Reference

> **Read this when**: You need to build, run CI, fix build failures, or understand Maven profiles.

## Current baseline

| Component | Value |
|---|---|
| Java | 25 |
| Tycho | 5.0.4 |
| Eclipse target | Eclipse 2026-09 / Platform 4.41 |
| Target definition | `sandbox_target/eclipse.target` |

```bash
export JAVA_HOME=/usr/lib/jvm/temurin-25-jdk-amd64
export PATH=$JAVA_HOME/bin:$PATH
java -version
mvn -version
```

An `UnsupportedClassVersionError` normally means Maven is running with Java 17 or earlier. The version shown by `mvn -version`, not only the shell's `java -version`, must be Java 25.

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

### Preventing new Java findings

Run `./mvnw clean verify` with Java 25. At `verify`, each module checks its native
javac/ECJ diagnostics and an unfiltered SpotBugs report against the reviewed
occurrence inventory in `qa/code-quality/baseline/<module>/findings.tsv`.
Checkstyle runs the repository configuration for production and test sources at
severity `info` or higher. Ordinary Maven test classes and PDE test bundles are
included. The compatibility support module retains its Java 21 release target.
Checkstyle's XML report must account for every source recorded by the native
compiler, including annotation-generated sources. A successful process with an
empty, incomplete or error-bearing report is insufficient.

The strict SpotBugs scan uses engine 4.10.5, Find Security Bugs 1.14.0 and
sb-contrib 7.7.4 at Low priority, with test bytecode and complete dependencies.
This is broader than the hosted Codacy configuration. Existing compile-phase
filters do not carry into this strict report. The new gate itself has no legacy
allowances.
The strict executions remain enabled when a specialized build skips the older
compile-phase SpotBugs invocation. `spotbugs.skip`, `checkstyle.skip`,
`checkstyle.skipExec` and `exec.skip` do not bypass the verify-phase quality contract.

New identities, additional equal occurrences, analyzer errors, missing classes,
and missing or inconsistent reports fail the build. Removed findings require
deleting their obsolete allowances so they cannot be reintroduced later.
`target/quality-current.tsv` records the measured inventory; it never approves
itself. Baseline additions require an explicit source-specific review and a
recorded rationale. Do not replace a baseline merely to make a build pass.

Use a clean compilation for authoritative results. `package` and `test` do not
run the verify-phase gate. Quick checks of the gate implementation itself use
`./mvnw -f qa/code-quality/pom.xml clean verify`. For diagnosis, native reports
remain under each module's `target/quality-*`; Maven CI archives them on failure.
The explicit Java `inventory` command writes candidates only. It does not edit
the versioned baseline or turn a failing verification into a success.

The SDK bootstrap, Oomph verifier, mathematics qualification and upstream Java/CSS
qualification use `qa/quality-parent/pom.xml` for the same native checks without
loading the Eclipse target platform. Required Maven CI additionally compiles and
analyzes the three standalone QA modules that are outside the main reactor:

```bash
for module in qa/math-optimization qa/upstream-cleanups qa/upstream-css-cleanups; do
  ./mvnw --batch-mode --no-transfer-progress --update-snapshots -f "$module/pom.xml" \
    -DskipTests -Dskip.installnodenpm=true -Dskip.npm=true clean verify
done
```

This command still compiles test sources and analyzes their bytecode; it skips
executing the external upstream corpora and their Node/npm runtime setup.
The specialized QA workflows remain responsible for those corpus executions.
The refresh flag retries cached missing releases while retaining resolved artifacts.

## Maven dependency caches

The Maven verification workflow gives its reactor build and Oomph job separate
dependency-cache keys. The pinned JDT contract validation, quality reactor and
patched JDT preview use the same policy, with distinct job namespaces.
These jobs restore the most recent cache for their own job first;
on a cold job cache, they can reuse the existing CodeQL Maven cache. Each job saves
its own completed dependency set. This prevents a small core-only build from
occupying the same immutable cache key while omitting the SDK bootstrap or Oomph
plugins. The Maven Wrapper distribution has a separate key based only on its
properties, so changing a POM does not require downloading Maven again.

CodeQL and Codacy also restore the completed reactor and Oomph caches before
provisioning the SDK. They prefer an exact scanner cache, then exact verification
keys, and finally previous scanner/verification entries and legacy CodeQL keys.
CodeQL saves its completed dependency set immediately after the Maven build, so
a later analysis failure does not discard successful dependency downloads. Its
key retains the `Linux-maven-` family used by downstream workflows and includes
the SDK qualification, bootstrap sources, Maven configuration and scanner
workflows. Codacy reuses these archives without writing a competing copy. Both
scanners restore the shared Wrapper cache separately; a Wrapper hit alone is not
evidence that dependencies were restored.

A cache hit does not establish dependency completeness or replace a Maven command.
Declared versions are still resolved, qualified SDK hashes are still checked, and
new or missing dependencies may still require network access. An exact cache hit
cannot be extended in place; the job-specific keys include the dependency and
workflow configuration so changes to those inputs create a new cache entry.

For an offline reproduction, the existing **Export CI reproduction inputs**
manual workflow can restore and export the Maven cache with
`include_maven_cache=true`. It provisions the qualified SDK and records the normal
quality-helper, SDK and standalone QA verification results before exporting dependencies. A
failed verification remains a failed diagnostic run even when export succeeds.
The `maven-cache-part0-<commit>` through `maven-cache-part8-<commit>` artifacts contain
ordered archive parts; concatenate all present parts in numeric order, validate the
included `SHA256SUMS`, and restore the archive into the local `.m2` directory.
Only Maven artifact groups and `wrapper/dists` are exported by default, without
Maven settings or credentials. Set `include_eclipse_cache=true` when the receiving
workspace also needs `repository/p2` and `repository/.cache`; otherwise reuse its
existing target-platform cache to avoid transferring several redundant gigabytes.
The exported `cache-scope.txt` records the selected scope. This diagnostic export
does not modify the approved inventory.

## Build outputs

- Product archives: `sandbox_product/target/products/`
- Update site: `sandbox_updatesite/target/repository/`
- Module coverage: `<module>/target/site/jacoco/`
- Distribution evidence: `target/distribution-verification/`

## Target platform

`sandbox_target/eclipse.target` resolves Eclipse 2026-09, the matching Orbit aggregation, EGit and SWTBot. A separate Orbit maven-osgi 4.42.0 location supplies the four Bouncy Castle bundles. The target and Tycho extra requirements select OSGi version 1.87.0 for `bcutil`, `bcprov`, `bcpkix` and `bcpg`, corresponding to Maven version 1.87.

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
