# Upstream cleanup qualification

This Maven/JUnit scenario runs the shipped project-wide cleanup application on
the real Eclipse projects from JDT Core, JDT UI and SWT. Its inventory contains
every registered Sandbox Java cleanup, including contributions which create
problem markers without changing source. It verifies the installed registration
IDs and implementation classes and requires the combined profile to activate
every contribution. The opt-in `bc` family additionally adapts the real native
Bouncy Castle build into separate Java compilation contexts and requires its
native builds and test inventories before accepting changed sources.

The corpus uses the Eclipse 4.41 release matching Sandbox's target platform:

| Repository | Ref | Exact commit |
|---|---|---|
| `eclipse-jdt/eclipse.jdt.core` | `R4_41` | `6725c16c24d94c83302346dc384bb915a0f2fe1a` |
| `eclipse-jdt/eclipse.jdt.ui` | `R4_41` | `54bd63e6453a7eb5db0bfc1d60f17e9568095619` |
| `eclipse-platform/eclipse.platform.swt` | `R4_41` | `3e3b24b4691c4f18a7d5e22653fe28d4c47385d7` |
| `bcgit/bc-java` | `r1rv85v2` | `854bd5c4286e1530132418906bf6175da7d9d83c` |

The reusable JGit fixture verifies the repository, advertised tag and commit.
Eclipse imports each actual `.project` and honors its `.classpath`, including
source exclusions and linked SWT GTK source folders. Compiler-test resources
containing deliberately invalid Java are not invented source roots. The SWT
job uses Linux GTK; native Cocoa and Windows projects are listed separately in
the evidence and are not claimed as qualified by that job.
For snippets, the job selects the repository's own `.classpath_gtk`, retaining
its platform-specific exclusions and recording that selection. The historical
OpenGL example is explicitly excluded: it is outside the upstream reactor and
requires the unavailable `org.eclipse.opengl` 0.5.0 bundle. That project is not
represented as a successful compiler qualification.

Before importing projects, the corpus installs the actual upstream test-support
bundles into its private runtime copy. Exact installable-unit versions and the
fixed Eclipse 4.41 repository are recorded with the director command and log;
the product alone does not supply the required performance, text and UI test
libraries. Their transitive dependencies are resolved by p2.

## Execute

Use Java 25. The inexpensive source/profile contract is:

```sh
./mvnw -f qa/upstream-cleanups/pom.xml test
```

### Native Bouncy Castle qualification

Use the same verified product artifact and fresh output directory described
below, and select the Bouncy Castle family:

```sh
xvfb-run --auto-servernum ./mvnw -f qa/upstream-cleanups/pom.xml test \
  -Dsandbox.cleanup.family=bc \
  -Dsandbox.cleanup.productArtifact=/absolute/path/to/jdt-product \
  -Dsandbox.cleanup.output=/absolute/path/to/new-bc-evidence
```

For the same gate on GitHub, manually run **Benchmark** on the exact source ref
with `cleanup_bc=true`. This builds that ref's product and runs only BC unless
other upstream inputs are also selected; ordinary Core/UI/SWT scope is unchanged.
On a pull request from this repository, a maintainer can instead apply the
`bc-native-qa` label to qualify the current head commit, including its product,
all native deltas and aggregate receipts. Each application starts one run.
Remove and reapply it to qualify a later head. Ordinary pushes and other labels
do not repeat this expensive qualification.
The BC jobs cache the pinned Maven Wrapper and QA-POM-specific dependencies.
The matrix may seed this cache from a verified full Java build; native and
aggregate jobs request only the matrix's exact QA key. Cache misses or cache
service errors use ordinary Maven resolution; the 12 GB space gates remain.
The jobs limit Gradle to one worker to bound concurrent test-fork memory.
The native Gradle daemon keeps the heap settings from the pinned checkout and
exits on heap exhaustion. The failure summary includes the first available
javac error, and the complete Gradle log is retained. Maven/JUnit enforces the following phases:
The successful matrix also publishes the Gradle module cache and pinned wrapper
distribution as one immutable artifact for that run. Each native worker restores
them into a fresh private Gradle home and resolves dependencies offline. Project
outputs, build caches, init scripts and user properties stay outside this archive.
The existing compiler, classpath, test, checkout and checkpoint verification
also applies to these offline builds.

| Phase | Required work | Successful status |
| --- | --- | --- |
| `matrix` | Fresh pinned sources and complete vectors; all eleven unchanged native test tasks; all 38 × 31 cleanup pairs; sealed exact context and delta inventory | `MATRIX_COMPLETE` |
| `native` | Fresh pinned sources, complete vectors and native compilation; verified context equality; all eleven native test tasks for one assigned nonempty delta | `NATIVE_DELTA_COMPLETE` |
| `replay` (hosted) | Download the uploaded native archive by immutable ID, recheck every file and repeat the full compile, eleven-task XML, warning, context and input comparisons | Sealed per-delta receipt |
| `aggregate-receipts` (hosted) | Require every assignment, successful nonempty window, exact receipt set and matching immutable raw archive IDs and SHA-256 digests in the complete current-run artifact inventory | `PASS` |
| `aggregate` (local) | Revalidate the matrix seal, every assignment and every complete native result directly from local archives; repeat the same comparisons | `PASS` |

Sort all unique nonempty delta digests and run up to five consecutive job matrices
of at most 256 digests each. For 1,178 distinct deltas the windows contain
256, 256, 256, 256 and 154 jobs. Empty windows must be skipped; required windows
must succeed. At most twenty native jobs run concurrently, each with its own
six-hour budget and fresh checkout. Digest position fixes the producing job ID.
Raw archives and replay receipts include the attempt number. Rerunning failed
jobs and their previously successful dependants preserves every immutable archive.
Before issuing a receipt the worker downloads its raw archive by the ID returned
by the upload, verifies the SHA-256 of the ZIP and replays it against the matrix
checkpoint. All receipts must match their own raw archive; the newest complete attempt
qualifies each delta. A newer raw archive without its replay receipt fails.
Use a failed-job rerun for native and aggregate jobs below an unchanged,
successful matrix checkpoint. If the product or matrix itself must be rebuilt,
dispatch a fresh workflow run: product and checkpoint are immutable, and
receipts from an older checkpoint cannot qualify the new baseline.
The central job downloads the small receipts, checks all pages of the current
run's artifact inventory and records the accepted raw IDs and archive digests in
`accepted-archive-identities.tsv`. It does not need space for every raw archive
at once. Product, checkpoint, native archives and receipts request 35 days of
retention. The repository must allow this retention and have available runner
capacity and artifact storage for the actual run; expired evidence cannot pass.
The ordinary local command above still runs the
complete end-to-end gate; no phase property means no checkpoint import.

The checkpoint requires the actual product archive checksums and source commit,
the original compiled helper bytes and helper/profile sources, prepared native
input hashes, all vector hashes, complete JDK/Gradle binary trees, ordered native
classpaths and their manifest dependency closures, compiler settings, and all
test-task settings. JAR identities retain entry names, order and bytes, excluding
container timestamps and compression. Internal paths may relocate only under
verified roots; external inputs are identified by bytes, never dependency names
alone. Native compiler and test launchers must use the same verified JDK.
Only declared compiled outputs may change with the exact source delta; path
order, external dependencies and all other settings remain checked after tests.

Every native invocation starts with a controlled environment and a new private
home. CI credentials and unrelated inherited variables are not exported into
the model. External Gradle user init scripts/properties and
`CISCO_EST_SERVER_HOME` are rejected. The actual vector location remains in the
verified context. Untracked compiler file flags fail closed.

To run the phases manually, add `-Dsandbox.cleanup.bcPhase=matrix` to the ordinary
command. Pass the resulting `checkpoint/` directory as
`-Dsandbox.cleanup.checkpoint=/absolute/path/to/checkpoint` and its externally
recorded `matrix.sha256` value as `-Dsandbox.cleanup.checkpointSha=...` to both
consumers. A native consumer also needs `-Dsandbox.cleanup.bcPhase=native` and
`-Dsandbox.cleanup.delta=<assigned SHA-256>`. Collect each successful
`native-result/` under a separate `bc-native-result-<SHA-256>` directory; aggregate
with `-Dsandbox.cleanup.bcPhase=aggregate` and
`-Dsandbox.cleanup.nativeResults=/absolute/path/to/results`. Each phase verifies
the same product artifact against the clean current harness commit and requires
a fresh output directory. In GitHub Actions, the workflow supplies the matrix
digest through job outputs, downloads artifacts only from the current run, and
checks producer identities and artifact names. Missing, duplicate, extra,
modified, unrelated or incomplete results fail; old failed matrices cannot be
imported. Empty deltas reuse only the fully tested, context-verified baseline.

The [initial measured run](https://github.com/carstenartur/sandbox/actions/runs/47230242286)
needed 55 minutes 12 seconds for its full baseline and
contained at least 132 distinct nonempty passing deltas, proved by different
changed-path sets. At that observed baseline cost, native variants alone project
to over 121 runner-hours; this is a cost estimate, not a timing guarantee or a
qualification result. The complete phased workflow is deliberately explicit.

The native Gradle 9.1.0 wrapper uses Java 25. A verified local installation can be
selected with `-Dsandbox.cleanup.gradle=/path/to/gradle`; the exported version must
still be 9.1.0. `GRADLE_USER_HOME` controls dependency reuse;
`-Dsandbox.cleanup.workers=1` limits concurrent native workers locally, as in CI.
Native sources, test filters and vectors remain unchanged.
The native build's five-file OpenPGP version stamp is checked against its exact
expected delta and retained separately. The prepared source fingerprint is
captured before Eclipse runs and must still match after every restoration.

The Gradle init script exports actual `JavaCompile` source files, source roots,
ordered classpaths, module/source paths, release/source/target settings and JDK.
The pinned modern build has 38 nonempty contexts across Core, Provider, Utility,
PKIX, OpenPGP, TLS, integration tests, MLS, Mail and Jakarta Mail. Declared empty
contexts are recorded separately. Separate Eclipse projects avoid conflating
multi-release variants. Explicit inputs and the additional sourcepath binding
context are recorded independently. The pinned Jakarta Mail copy and MLS protobuf generator run before compilation.
For explicit cleanup edits to generated Java, the harness checks the generator
output against the expected original, applies the sealed edit and verifies the
bytes seen by the compiler. A cleanup to a Mail source also changes its generated
Jakarta counterpart. Replay derives those expected changes from the sealed delta.
After each variant the harness restores the original generated files.
This scope follows the modern Gradle build, and does not claim historical Ant
or J2ME source trees.
The editable Eclipse compilation units must equal Gradle's explicit file set.
Implicit sourcepath bindings use the native binary outputs, with source overlays
taking precedence. A real Apply regression checks a transformable implicit-only
source remains byte-identical. Before widening a variable's type, Sandbox checks the target release's JDK
symbol archive (`ct.sym`) for the type and the exact receiver methods used in
the source. The native Gradle compiler then checks the transformed callers with
the pinned `--release` setting.
The imported project uses the same complete optional-warning policy as the
before/after verifier, so cleanup planning can reject proposals that add a
warning. Existing errors and native language settings retain their severities.
The BC process records the existing planning-budget override
`-Dorg.sandbox.cleanup.planning.hardUnits=4096`: the largest pinned context has
3,109 units. The 500-unit warning, 32 MiB byte warning, 128 MiB hard byte limit
and complete closed-source proof remain active.

After preparation, the unchanged baseline runs all eleven tasks below before JDT.
All 31 profiles invoke the registered cleanup application from original sources.
JDT checks the target context; each distinct changed delta recompiles every Gradle
context, including dependent callers, and uses the same native task selection:

```text
:core:test :util:test :pg:test :pkix:test :prov:test :tls:test
:test:test :mls:test :mail:test :prov:test25 :tls:test25
```

XML reports have separate directories per task. The existing JUnit inventory
comparator rejects missing/added tests, changed multiplicities or outcomes,
failures, errors and empty reports. Task outcomes must show actual execution.
Each selected native test task must contain at least one passed test. Every
populated compile and packaging task must execute; only the explicitly recorded
empty compilation contexts may report `NO-SOURCE`. Native module outputs are
cleaned before each build, and compilation rejects remaining stale class files.
Original upstream compiler warnings are retained; new native compiler warnings
fail the comparison. Full lint diagnostics include file-less warnings, retain
their exact compiler-task context, and reject truncated logs. Native compiler
tasks run without project parallelism and with a fixed English diagnostic locale
so their diagnostics remain attributable and readable by the comparison.
The exact `bc-test-data` commit is `ada04f6a4e53984e6a64a8524e02c616eb755712`.
Its [Git tree](https://github.com/bcgit/bc-test-data/commit/ada04f6a4e53984e6a64a8524e02c616eb755712)
is independently pinned as `17aa9ed2a2d98d114b50951bd3bfe9a1fa1ac340`.
The default path verifies the advertised history with the shared JGit fixture,
all 1,851 files and 4,991,924,311 bytes, and the actual working tree against the
commit's Git objects. The fixture moves the full tree on the same volume,
closes the private Git checkout and removes its object store. For BC tree-only
checkouts, it fetches an exact advertised tip at depth one. For a historical
pin, it first fetches the advertised ref at depth 32. It uses that object store
only when it can prove the pin is an ancestor of the fetched tip. Otherwise it
fetches full history and repeats the ancestry check before checking out the
pin. Both paths materialize every file and blob at the pin. The full-history
fallback can still require substantial space. Other shared-fixture callers
retain full history for parent and tree-diff verification.

A complete, already available vector tree can be reused across sequential local
qualifications, including the separate matrix and native phases:

```bash
dbus-run-session -- xvfb-run -a ./mvnw -f qa/upstream-cleanups/pom.xml \
  -Dsandbox.cleanup.family=bc \
  -Dsandbox.cleanup.productArtifact=/absolute/path/to/exact-product-artifact \
  -Dsandbox.cleanup.bcTestData=/absolute/path/to/complete-bc-test-data \
  -Dsandbox.cleanup.output=/absolute/path/to/fresh-evidence test
```

`bcTestData` must already exist, outside the disposable evidence tree. Both a
complete checkout and an export without `.git` are accepted. Every acquisition
reconstructs the Git tree from actual names, modes and streamed blob bytes and
compares it with the trusted tree above; it also computes fresh SHA-256 hashes
and verifies the exact file and byte counts. An editable cache manifest cannot
authorize different inputs. Preserve executable modes when exporting: the
pinned tree contains three executable vector files. This native Linux/POSIX
path rejects symbolic data/evidence ancestors, links and nonregular data entries.

The data stays at its original path: there is no second working tree or new Git
object store. Closing a borrowed tree never deletes its data or existing `.git`.
An exclusive sibling `<directory>.sandbox-bc.lock` is held for the complete use;
its parent must be writable. Concurrent use fails before native execution, and
the empty lock file remains to keep the lock inode stable. External writers must
also leave the tree untouched. Each native verification reads every vector once
to recompute both its Git blob identity and SHA-256. The gate compares the
reconstructed Git tree (including executable bits), all path hashes, file count
and byte count with the verified acquisition. The matrix repeats this check
after Eclipse finishes and before sealing its checkpoint. Each run writes fresh
provenance, hashes and a storage-mode receipt outside the vectors, including the
independently pinned tree identity.
The matrix checkpoint seals these receipts together with the other evidence.

Cold preparation still requires 12,000,000,000 free bytes initially and before
cloning. Reuse requires 3,000,000,000 additional free bytes for fresh builds and
evidence; the complete 4,991,924,311-byte vector tree is already allocated. These
are conservative preflight reserves, not upper bounds on a complete run's space
usage. Both required and available bytes and the selected mode are recorded.
No test-data content is omitted to meet a capacity check.

For native test execution the adapter redirects Gradle's intermediate binary
test results into a dedicated private directory and disables duplicate HTML
reports. Only after the caller validates that complete native run (including
tests, compiler diagnostics, input identity and source restoration where
applicable) are those intermediate files removed. An allowlist and a complete
no-symlink preflight prevent deletion outside that directory. Measured logical
file bytes and counts are retained in `temporary-storage.properties`.
Failures retain the intermediate files. Full JUnit XML, logs and task receipts,
generated Java sources, classes, resources and JARs remain available for the
subsequent compiler/context checks and diagnosis.

Every native invocation and final acceptance rechecks the complete vector identity.
No-edit results require identical prepared sources; identical deltas may reuse a
successful native receipt. `native-qualification.tsv` identifies every pair's
baseline or exact delta; the aggregate also records every accepted native seal.
Full native tests are substantially slower than the local contract.

The ordinary Maven host suite also executes the storage and pinned-JGit
regressions. A small actual Gradle 9.1.0/Jupiter probe additionally exercises the
init script and verifies its XML, binary-result cleanup and retained build outputs:

```bash
./mvnw -f qa/upstream-cleanups/pom.xml \
  -Dsandbox.cleanup.gradleModelProbe=/absolute/path/to/gradle-9.1.0/bin/gradle \
  -Dsandbox.cleanup.gradleModelCache=/absolute/path/to/private-gradle-cache test
```

Vector reuse authenticates inputs only. Product commit/checksums, helper bytes,
toolchains, ordered classpaths and sealed matrix/native result identities still
have to match the current build. An older product from before the converter fix
in [#2055](https://github.com/carstenartur/sandbox/pull/2055) cannot acquire a valid
qualification receipt by reusing its vector tree.

Only `qualification-status.txt` with `PASS`, together with the complete corpus
and native receipts, represents full qualification. A source/profile contract,
installed-cleanup inventory or JDT baseline smoke alone does not. Runtime samples
and compiler checks do not establish constant-time cryptographic behavior.

Diagnostic-only `BouncyCastleQualificationTest` checkpoints are
`sandbox.cleanup.bcPrepareCheckout` (native compilation), `sandbox.cleanup.bcModel`
(38 JDT baselines), and `sandbox.cleanup.bcApplyModel` (JDT profile matrix).
The latter two require `sandbox.cleanup.bcCheckout`, an unpacked
`sandbox.cleanup.product`, and a display; every run needs fresh `sandbox.cleanup.output`.
They neither verify the product commit nor execute native tests, and never write
a full `qualification-status.txt` success receipt.

With an unpacked product, a display-free inventory test additionally compiles
the actual helper and shared compiler assertions, loads its Equinox fragment,
and checks the real cleanup registrations:

```sh
./mvnw -f qa/upstream-cleanups/pom.xml \
  -Dsandbox.cleanup.product=/absolute/path/to/eclipse test
```

For full qualification, build and package the Linux GTK product from a clean
checkout using Bash and Temurin 25.0.5+8. Provision the qualified Regelsuche SDK
before building the product; the Maven bootstrap verifies cached artifacts and
builds the pinned SDK source when necessary:

```bash
set -euo pipefail
test -z "$(git status --porcelain)"
artifact="$(mktemp -d)"
git rev-parse HEAD > "$artifact/source-commit.txt"
./mvnw --batch-mode --no-transfer-progress \
  -f qa/regelsuche-sdk-bootstrap/pom.xml compile exec:java
./mvnw --batch-mode --no-transfer-progress -Pproduct -Dsandbox.tycho.linux-only=true \
  -DskipTests -Dspotbugs.skip=true -Dtycho.localArtifacts=ignore clean package
git diff --exit-code HEAD
mapfile -d '' launchers < <(find sandbox_product/target/products -type f \
  -path '*/linux/gtk/x86_64/eclipse' -perm -u+x -print0)
test "${#launchers[@]}" -eq 1
tar -czf "$artifact/product.tar.gz" -C "$(dirname "${launchers[0]}")" .
(cd "$artifact" && sha256sum product.tar.gz source-commit.txt > SHA256SUMS)

dbus-run-session -- xvfb-run -a ./mvnw -f qa/upstream-cleanups/pom.xml \
  -Dsandbox.cleanup.family=core \
  -Dsandbox.cleanup.productArtifact="$artifact" \
  -Dsandbox.cleanup.output=/absolute/path/to/fresh-evidence test
```

Reuse the build-produced artifact for `ui` and `swt` with fresh evidence
directories. The corpus verifies both the archive and commit file against
the producer's checksums, checks the commit against its own source checkout,
and extracts the verified archive itself. The unpacked-product command above
serves only as a registration and harness smoke test. Benchmark uses one
artifact for all three families through its `cleanup_upstream` input or the
`cleanup-upstream-qa` pull-request label and retains evidence on failure.

## Acceptance and evidence

Every profile starts with the original source and project metadata. Conflicting
encoding, loop-target, and mathematical modes have separate profiles. The gate
requires the named 31 profiles with their mode settings and passing results for
every pair with the pinned 17 Core, 18 UI and 12 SWT projects. The real
application performs Apply and records its report and patch. The shared
native caller/environment regression runs in the verified product before every
family. `CompilerDiagnosticAssertions` checks complete compilation units in the target
and every transitively dependent imported source project. The reverse dependency
closure comes from actual resolved `CPE_PROJECT` entries, including PDE container
resolution. The harness waits for PDE classpath updates before capturing the graph,
checking Apply and verifying restoration. A new manifest import may add an exact
accessible package rule on its resolved exporter. When PDE rearranges existing ordinary
classpath libraries after a manifest edit, the gate checks every crossed entry
for shadowed types, including source packages and transitive exports of required
projects. A duplicate binary may cross another version only when both entries
deny every type with `IGNORE_IF_BETTER`, the package has no eligible OSGi provider
before or after, and ECJ never looks up the duplicate while compiling the original
or transformed sources of the target and its transitive source callers. The lookup
trace includes types reached through binary signatures. A lookup of a conflicting
type, a visible provider change, an unresolved root or a modular crossing fails
qualification. Classpaths that search all entries for external annotations must
retain their order. Restoration requires the original dependency order, attributes,
access rules and source contents. Unrelated projects are outside the diagnostic scope.
Each CU uses its own project's compiler options, with optional warnings enabled
and the original language level, release setting and error severities retained.
Additional occurrences of an existing warning also fail. An error in the original
target or any scoped caller prevents qualification of that target. Newly added
CUs are checked against an empty baseline. Compiler option changes fail, and
sources, metadata and newly created CUs are restored across the complete scope
before the next profile. Baseline state is retained only for the current target
and its callers. Binary clients and source projects not imported into this
family's workspace are not claimed as source-caller qualification.

Evidence includes the exact source checkout, runtime, profile inputs, resolved
classpath, compiler settings, source inventory, baseline diagnostic counts,
per-profile patches and generated files, marker inventories, failures, and an
incrementally written receipt. `diagnostic-project-edges.tsv` records dependency
to consumer edges; each target's `diagnostic-scope.tsv` records its scoped projects
and CU counts, and `callers/` retains each caller's source inventory, classpath and
compiler settings. Baseline error identities identify their owning CU even when
the error occurs in a caller. The display-free inventory test also exercises an
actual API change across separate Java projects, transitive scope, new caller CUs
and restoration of different project compiler options.
A green registry check or zero changed files
does not establish successful source qualification.

The Eclipse families check Java cleanup execution and compiler preservation;
the BC family additionally requires the native task and test inventories above.
Other upstream behavioral suites, XML resource cleanup, CSS tooling, and separate
interactive refactorings require their own execution evidence. Existing
mathematics-specific upstream tests remain available in `qa/math-optimization`.
