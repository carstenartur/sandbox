# Upstream JDT migration QA

This directory defines reproducible, evidence-producing migration scenarios on
real Eclipse JDT source code. They are deliberately separate from normal pull
request CI because provisioning the complete JDT development workspace and
executing the upstream tests would be too expensive.

The first scenario exercises Sandbox's **JUnit 3 to Jupiter** migration on the
`org.eclipse.jdt.apt.tests` project from Eclipse 4.40. The corpus contains real
`TestCase` classes, delegating test-name constructors, `suite()` aggregators,
lifecycle super calls and message-first assertions.

## Reproducibility boundary

The following values are fixed in both `pins.env` and the Oomph model:

| Component | Ref | Commit |
|---|---|---|
| Eclipse SDK | 4.40 / 2026-06 | release repository `R-4.40-202606010713` |
| JDT Core | `R4_40` | `ef3d6f2115df89d7964bc13aa363ab8d6bd21256` |
| JDT UI | `R4_40` | `c922f757b27b7e2b6215db383cec5f8aafd13227` |
| JDT Debug | `R4_40` | `a00898c5a3ed31e696f78457f706d2a50ad98b4a` |
| JDT Core test binaries | `R4_40` | `0b8255ae33fc91724774ab2b550276191f9db416` |

The runner rejects a different remote, tag resolution or `HEAD`. It also
requires a clean JDT Core checkout before it starts.

The Oomph project setup writes the complete 17-entry `PIN_*` map to
`.sandbox-jdt-migration-qa-pins.env` in the workspace. The runner parses that
file and requires exact equality with `qa/upstream-jdt/pins.env` before any
source is changed. This prevents a partially generated or stale Advanced-Mode
workspace from being accepted as release evidence.

## 1. Provision with Eclipse Installer Advanced Mode

Import:

```text
sandbox_oomph/jdt-migration-qa.configuration.setup
```

The configuration uses Eclipse SDK 4.40 and the accompanying project setup to:

- clone Sandbox;
- clone JDT Core, JDT UI, JDT Debug and JDT Core test binaries at `R4_40`;
- resolve the official PDE/JDT target through Oomph Targlets;
- import the real JDT test projects;
- import the Sandbox projects;
- build the workspace; and
- record the complete pin contract in the workspace.

The JDT Debug checkout is part of the same exact-pin workspace contract even though
the current JUnit 3 migration mutates only JDT Core. Keeping Core, UI and Debug
available in one reproducible workspace lets later cleanup inventories and
documentation scenarios inspect real debugger/launch code without introducing
another checkout mechanism. The runner verifies the Debug repository identity
when that clone is supplied; the Oomph workspace pin map always records it.

## 2. Build the Sandbox product under test

In the Oomph-provisioned Sandbox checkout, run the normal verified build:

```bash
mvn --batch-mode --no-transfer-progress clean verify
```

The materialized launcher is below
`sandbox_product/target/products/.../linux/gtk/.../eclipse/eclipse` on Linux.
Use the product from the exact Sandbox commit being assessed; do not substitute
an older installed feature.

## 3. Close the provisioned IDE

The cleanup application opens the same workspace in order to use the project
model, target platform and source relationships prepared by Oomph. Eclipse must
therefore be closed before running the scenario. The Eclipse resources layer is
the authority for detecting a genuinely locked workspace; the runner does not
treat the mere continued existence of a `.metadata/.lock` file as proof that an
IDE process is still active.

## 4. Run baseline, migration and identical post-test

```bash
bash qa/upstream-jdt/run-before-after.sh \
  --jdt-core /path/to/eclipse.jdt.core \
  --jdt-ui /path/to/eclipse.jdt.ui \
  --jdt-debug /path/to/eclipse.jdt.debug \
  --jdt-core-binaries /path/to/eclipse.jdt.core.binaries \
  --workspace /path/to/sandbox-jdt-migration-qa-ws \
  --sandbox-eclipse /path/to/sandbox-product/eclipse \
  --output /path/to/evidence
```

The runner builds and tests the Java inventory verifier with the Sandbox Maven
Wrapper before applying the overlay. Set `JAVA_HOME` to a JDK 25 installation.
The `--maven` option selects Maven for the two upstream JDT builds.

The runner performs these fail-closed steps:

1. verifies every repository URL, ref and full commit ID;
2. verifies the complete Oomph workspace pin file;
3. applies and locally commits the identical Jupiter build overlay;
4. snapshots the named source examples;
5. runs the pinned `org.eclipse.jdt.apt.tests` Maven test command under Xvfb;
6. saves every Surefire XML report as the baseline inventory;
7. runs **one project-wide Cleanup refactoring** in `check` mode over every
   source compilation unit and requires exit code `2`;
8. requires a non-empty check report and patch, structured planning diagnostics,
   and byte-for-byte source restoration;
9. runs the same project-wide Cleanup refactoring in `apply` mode;
10. requires check and apply to report the same changed files and the same
    planning diagnostics;
11. verifies the concrete migrated contents of `FactoryPathTests.java` and
    `TestAll.java` according to `expected-corpus.json`;
12. records every remaining file that still contains a JUnit 3 execution shape;
13. runs exactly the same Maven test command again;
14. compares test identities, multiplicity and passed/skipped/failure/error
    state; and
15. writes provenance and restores the pinned JDT checkout.

A green Maven process alone is not enough. The run fails when a named difficult
case was not migrated, when check and apply disagree, when a test silently
disappears or is newly skipped, or when a result state changes. Intentional test
identity changes must be recorded explicitly in `expected-test-mapping.json`.

Use `--keep-changes` only when the migrated workspace is needed immediately for
SWTBot documentation capture. In that mode the local overlay commit and the
uncommitted migration diff remain in the JDT Core checkout and must be reset
manually afterwards.

## Named real-corpus acceptance cases

`expected-corpus.json` prevents a minimal unrelated rewrite from making the
scenario green. It currently requires these exact R4_40 files to change:

- `org.eclipse.jdt.apt.tests/src/org/eclipse/jdt/apt/tests/FactoryPathTests.java`
- `org.eclipse.jdt.apt.tests/src/org/eclipse/jdt/apt/tests/TestAll.java`

For `FactoryPathTests`, the result must remove the JUnit 3 superclass,
delegating name constructor, self `suite()` and redundant `super.setUp()` while
adding Jupiter lifecycle/test annotations and migrated assertions. For
`TestAll`, the result must remove the JUnit 3 superclass, delegating constructor
and suite method and replace them with the JUnit Platform suite annotations.

Constructors with user state, dynamic suites, decorators and other unproven
harness semantics remain fail-closed and are covered by negative Sandbox tests.

## Evidence layout

The output directory contains at least:

```text
baseline/                         original JUnit XML reports
migrated/                         post-migration JUnit XML reports
corpus/baseline/                  original named source examples
corpus/migrated/                  migrated named source examples
cleanup-check-report.json         read-only project-wide cleanup evidence
cleanup-check.patch               patch predicted by check mode
cleanup-apply-report.json         applied project-wide cleanup evidence
migration.patch                   migration diff excluding the build overlay
changed-files.txt                 changed paths
corpus-result.json                named examples, diagnostics and residual JUnit 3 inventory
test-inventory-comparison.json    before/after discovery and state comparison
test-inventory-comparison.md      human-readable comparison
provenance.json                   pins and SHA-256 artifact digests
logs/                             Maven and cleanup stdout/stderr
run-state.txt                     last completed phase or PASS/FAIL
```

These files are the provenance source for documentation screenshots. A Help
image based on this scenario must identify the repository, tag, commit, project
and successful before/after evidence rather than present an untraceable
synthetic example.

## Identical build overlay

`overlays/jdt-core-r4_40-jupiter.patch` adds only the Jupiter API packages needed
to compile migrated sources. It is applied **before both test runs** and every
file touched by the overlay is committed. The migration-only diff therefore
cannot accidentally contain a newly added overlay file.

The overlay does not claim that Sandbox automatically rewrites PDE manifests or
Maven metadata. Resource/dependency migration remains a separate, explicit
project policy.

## Contract validation and manual CI mirror

Run both checks from the Sandbox root without provisioning JDT.

```bash
PYTHONDONTWRITEBYTECODE=1 python3 qa/upstream-jdt/verify_contract.py
./mvnw --batch-mode --no-transfer-progress -f qa/migration-verifier/pom.xml package
```

The first command validates XML, the complete Oomph pin map, the project-wide
application, the cleanup profile, shell and Python syntax and the named-corpus
verifier. The second runs the JUnit checks for the inventory comparison and
packages the standalone Java verifier.

The `Upstream JDT migration QA` workflow checks the pinned contract on pull
requests touching the relevant paths. A manual dispatch can additionally choose:

- a baseline-only mirror; or
- a full clean-workspace mirror that builds Sandbox, runs project-wide check and
  apply, executes both upstream test runs and uploads the complete evidence
  directory even on failure.

The clean-workspace mirror is a second execution environment, not a substitute
for the Oomph Advanced-Mode release evidence. Before release, the same runner
must also pass against the actual provisioned workspace and its generated pin
file.

## JUnit 4 to Jupiter on pinned JDT UI

The second real-corpus scenario is already implemented separately for
`org.eclipse.jdt.ui.tests`. It deliberately does not broaden the JDT Core/JUnit 3
profile. Its executable contract consists of:

- `run-jdt-ui-before-after.sh`, with dedicated strict and best-effort modes;
- `junit4-to-jupiter.properties` and
  `junit4-to-jupiter-best-effort.properties`;
- `jdt-ui-junit4-corpus.json`, which names the required real source shapes;
- `JUnitXmlInventoryComparatorTest`, which is invoked by Maven to compare exact test identity, state, and multiplicity;
- `JdtUiCorpusContractTest` and `JdtUiCorpusEvidenceVerifierTest`, which validate the pinned contract and source/report evidence under Maven; and
- the `JDT UI JUnit 4 Strict Migration QA` workflow.

Validate the inexpensive contract with:

```bash
mvn --batch-mode --no-transfer-progress \
  -Dtest='JdtUiCorpus*Test' \
  -Dsurefire.failIfNoSpecifiedTests=false -DfailIfNoTests=false \
  -pl sandbox_target,sandbox_common_test -am package
```

Run the strict scenario against the closed, pinned Oomph workspace with:

```bash
bash qa/upstream-jdt/run-jdt-ui-before-after.sh \
  --jdt-ui /path/to/eclipse.jdt.ui \
  --workspace /path/to/sandbox-jdt-migration-qa-ws \
  --sandbox-eclipse /path/to/sandbox-product/eclipse \
  --mode strict \
  --output /path/to/jdt-ui-evidence
```

The runner verifies the exact JDT UI repository, `R4_40` ref and commit before
reading source. It executes the same pinned Maven reactor before and after one
project-wide cleanup. `jdt-ui-build.env` pins matching R4_40 parent/target
descriptors and the SDK repository, independent of expired Maven snapshots.
The adapter verifies the release gitlink and descriptor hashes, preserves the
source location, and removes only descriptor directories it created beside it.
The runner delegates comparison of the baseline and migrated
JUnit XML inventories to `JUnitXmlInventoryComparatorTest` through Maven, then
requires check/apply agreement, records the named corpus and emits provenance.
The strict GitHub workflow additionally builds the exact Sandbox product under
test and checks that the migration introduced no whitespace regression relative
to the pinned upstream baseline.

Corpus verification is delegated to the same Java verifier through
`run-jdt-ui-corpus-verifier.sh`, a thin Maven process adapter. It forwards every
input as a separate argument, preserves a failing Maven exit code, deletes an
old result before execution, and rejects a successful process that produced no
fresh non-empty result. The result remains `corpus-result.json`; the evidence
directory additionally records `corpus-verification-command.txt`,
`corpus-verification-maven-exit-code.txt`, and
`logs/corpus-verification-maven.log`.

The two former JDT UI Python validators have been removed. This does not mean
that all orchestration is Python-free: workspace-pin checks, source copying,
bytecode-view runtime inspection, provenance assembly and the separate JDT Core
track still contain legacy Python. The new JUnit fixtures exercise the actual
five-file contract synthetically; they do not replace the pinned before/after
execution or claim upstream execution evidence.

The current named contract requires coordinated migration evidence for:

- `JUnitSourceSetup.java` and its `ExternalResource` lifecycle;
- `LeakTestSetup.java` and its superclass lifecycle chaining;
- `FileAdapterTest.java` and its `@Rule` consumer;
- `SearchLeakTestWrapper.java` and its combined lifecycle/rule usage.

`ConvertLoopOperationTest.java` is an intentional negative boundary. Strict mode
must leave its unsupported Parameterized field-injection shape byte-for-byte
unchanged. The contract lists `PARAMETERIZED_FIELD_INJECTION`. The documented
run reported `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE`. Strict verification checks
the bytes. Best-effort verification also checks remediation and reason codes.

### Headless and interactive evidence are distinct

The [documented R4_40 run](../../docs/qa/eclipse-community-java-modernization.md)
compares 3,975 test entries before and after the migration, including 11 skips.
The strict workflow passes the headless evidence to the patched JDT/LTK Workbench
job. That job provisions a fresh workspace for the same source revision.

* The [single-file preview](../../sandbox_junit_cleanup_help/images/junit-strings-pinned.provenance.json)
  checks the visible change in StringsTest and the corresponding test reports.
* The [shared fixture preview](../../sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.provenance.json)
  selects JUnitWorkspaceTestSetup, two consumers and the PDE manifest. It excludes
  the superclass, applies the change, checks diagnostics and undoes the edits
  byte for byte. The consumers account for seven and five tests in each phase.

These scenarios cover the work tracked in [#1469](https://github.com/carstenartur/sandbox/issues/1469)
and [#1497](https://github.com/carstenartur/sandbox/issues/1497). They do not
establish an interactive review of every file in the patch. Deterministic
Help fixtures still serve a separate purpose. Checkout identity, bytecode-view
runtime and provenance checks retain some shell and Python orchestration.

### Replay the tested JUnit source and both encoding policies

The strict migration workflow passes its own successful before/after artifact to the pinned
Workbench job. The file-level scenario selects `StringsTest.java` at R4_40, verifies its
entry in the complete migration patch, and reads both raw Surefire reports to check
`StringsTest.removeTrailingCharacters` was executed and passed twice. The test also checks
the artifact digests, exact pin and profile, visible comparison, Apply and byte-exact Undo.
`SANDBOX_JUNIT_CORPUS_EVIDENCE` points to the extracted `jdt-ui-strict-evidence` directory.
The separate `PinnedCoordinatedJUnitPreviewSWTBotTest` selects the genuine
`JUnitWorkspaceTestSetup` resource in that same retained project. The strict workflow
supplies its verified patched JDT UI and LTK repositories to the Tycho target. The
test checks the three compilation-unit identities from the headless candidate,
its two consumers' twelve upstream tests, the individual native file diffs and the
PDE `Import-Package` change needed for `@Isolated`. Deselecting the separate proposed
superclass change preserves it. The transaction applies the four selected paths, verifies
compiler errors and warnings for every affected Java source and restores their original bytes on Undo. Its capture and sidecar live in
`$SANDBOX_STATUS_EVIDENCE/junit-atomic/`. For acceptance, inspect the fresh patched
job's JUnit report together with these artifacts.

On the same JDT UI pin, the two encoding profiles target `JavaCompareUtilities.java`.
The fallback after a caller-specified, unsupported encoding selects either the platform
default or UTF-8. The committed Help images compare those two policies. The complete
`FormatterProfileStore` source is a separate positive case: both profiles retain the concrete
`FileReader` type and add its Java 11+ Charset argument. KEEP selects
`Charset.defaultCharset()`; the explicit UTF-8 policy selects `StandardCharsets.UTF_8`.
The existing `IOException` catch covers the Charset constructor. Its own `reader.json`
and `reader.patch` must describe exactly this file and the expected complete-source diff.
`History` and `AbstractSpellDictionary` remain strict negative controls: both sources
must be unchanged, with no changed files and an empty controls patch. All check-mode
sources must still match the pinned Git blobs. The screenshot job retains these reports
alongside the unchanged `JavaCompareUtilities` preview, policy patches and sidecars.

### Replay the Platform Status preview in the retained JDT workspace

The **Pinned Platform Status preview** CI job builds the candidate Linux
product and provisions the release SDK through the existing Maven Oomph test
project. To create the same retained workspace locally, pass an unused runtime
path and a complete JDK 21 to Maven running on JDK 25:

```sh
xvfb-run -a --server-args="-screen 0 1920x1200x24" ./mvnw -f sandbox_oomph/pom.xml \
  '-Dtest=OomphSetupTest#provisionPinnedJdtWorkspace' -Dsandbox.oomph.pinned=true \
  -Dsandbox.oomph.pinned.runtime="$PINNED_RUNTIME" -Dsandbox.oomph.jdk21="$JDK21" verify
```

Oomph creates `$PINNED_RUNTIME/workspace` and the four upstream checkouts
beneath `$PINNED_RUNTIME`. The CI job retains the headless report, patch, native
capture, sidecar and JUnit reports for inspection.

Use a disposable copy of the Oomph workspace and its clean JDT UI checkout.
The project must already be open, indexed and on the recorded release tag.
Close Eclipse before running either command. Set `SANDBOX_STATUS_WORKSPACE`
to the workspace, `SANDBOX_STATUS_EVIDENCE` to a new output directory,
`JDT_UI` to its JDT UI checkout and `SANDBOX_ECLIPSE` to the installed
Sandbox Eclipse executable. Install the matching Oomph Targlet support in the
Sandbox product if needed. The current product runs on Eclipse 2026-12, while
the workspace target and JDT source remain pinned to 2026-06. For this product:

```sh
"$SANDBOX_ECLIPSE" --launcher.suppressErrors -nosplash -application org.eclipse.equinox.p2.director \
  -repository https://download.eclipse.org/releases/2026-12/ \
  -installIU org.eclipse.oomph.targlets.feature.group
```

Confirm **Sandbox upstream JDT migration QA target** is active and resolved
in **Preferences > Plug-in Development > Target Platform**, then close Eclipse.
The headless and Workbench processes must both be able to load that target
and the provisioned JDK 21. From the Sandbox checkout run:

```sh
mkdir -p "$SANDBOX_STATUS_EVIDENCE"
source_file="$JDT_UI/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/text/java/ProposalSorterHandle.java"
"$SANDBOX_ECLIPSE" --launcher.suppressErrors -nosplash -data "$SANDBOX_STATUS_WORKSPACE" \
  -application org.sandbox.jdt.core.JavaCleanup --mode check \
  --config "$PWD/qa/upstream-jdt/platform-status.properties" \
  --report "$SANDBOX_STATUS_EVIDENCE/cleanup-check-report.json" \
  --patch "$SANDBOX_STATUS_EVIDENCE/cleanup-check.patch" "$source_file"
```

A successful check of this pin returns 2 and restores the source.
Use the same exported workspace and evidence variables for the Workbench replay:

```sh
xvfb-run -a --server-args="-screen 0 1920x1200x24" ./mvnw \
  -f sandbox_help_build/pom.xml -Phelp-screenshots,pinned-status-preview \
  -Dhelp.screenshot.testClass=org.sandbox.jdt.ui.helper.views.PinnedStatusPreviewSWTBotTest \
  -DfailIfNoTests=false verify
```

The test verifies the workspace pins, Git identity, original source bytes, headless
file selection and complete expected patch before opening the JDT wizard. It checks
the applied source and byte-exact Undo and writes the native window capture and
its provenance in the evidence directory. It compares both files byte-for-byte
with the published Help baseline. The reference rendering comes from the
`debian:trixie` container in the **Pinned Platform Status preview** workflow,
with GTK 3, static scrollbars and the workflow's `fonts-dejavu-core` package
and its `fonts-dejavu-mono` dependency. A desktop with supplementary DejaVu
fonts can resolve the native dialog's fallback font differently. To reproduce
the published PNG locally, use the same container and package set. For a
visual change, inspect the generated PNG and its provenance together before
updating the Help files.
The six affected constructors retain
their plug-in identity expression and remove the redundant zero status code.

### Reviewing a migration

To review saved JUnit XML reports without running the upstream build again,
package the verifier as described above and run it from the Sandbox root.
Replace `before` and `after` with the two report directories.

```bash
java -jar qa/migration-verifier/target/migration-verifier.jar \
  --baseline before --migrated after \
  --mapping qa/upstream-jdt/expected-test-mapping.json \
  --output comparison.json
```

Read `comparison.md` for the summary and `comparison.json` for the full list of
unexpected differences. The summary also appears in GitHub Actions when
`GITHUB_STEP_SUMMARY` is set.
Map exact `Class#invocation` names in `renames`, including parameter suffixes.
Never combine inherited invocations into one name. Review custom runners and
rule ordering manually and port project-specific lifecycle hooks directly when
needed. Passing XML cannot prove identical assertions or caught exceptions.
