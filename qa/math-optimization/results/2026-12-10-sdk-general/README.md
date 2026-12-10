# General optimization SDK qualification — 2026-12-10

The active Sandbox source receipt binds the seven-JAR optimization runtime to
published Regelsuche commit `7fed0cdb499a0cde8b0ef9ad20c61bfde7aa4f13`, tree
`cbdc82f7769253e079336a0ccc0f43b9b68fca5c`. This is a source-bound development
snapshot, not a new Maven Central release or an Eclipse product test.

## Reproducible artifacts and tests

Two fresh detached checkouts used Temurin 25.0.5+8, Maven 3.9.16, distinct Maven
repositories without the eight current snapshot coordinates, and output timestamp
`2026-12-10T00:00:00Z`. All seven runtime JARs and eight source POMs are byte-identical.
Their hashes and the exact raw-log hashes are in [verification.json](verification.json).

| Invocation | Reports | Executed | Failures/errors/skips |
| --- | ---: | ---: | ---: |
| First clean dependency/SDK build | 35 | 162 | 0 |
| Trace-sharing follow-up on unchanged first checkout | 1 | 4 | 0 |
| Second clean dependency/SDK build | 36 | 166 | 0 |

The first command omitted the `SourceTraceSharingTest` selector. Its four tests
passed separately, without changing source or rebuilding the qualified JARs.
They are not counted as part of the first clean build. The second clean command
included them. The retained logs contain the complete Maven reactor outcomes.

Run from the pinned Regelsuche checkout with the recorded toolchain and a separate
Maven settings file/repository for each build:

```bash
./mvnw -pl regelsuche-optimization-sdk -am \
  -Dproject.build.outputTimestamp=2026-12-10T00:00:00Z \
  '-Dtest=BinaryField*Test,FixedPower*Test,SmallModularPowerTest,Modular*Test,SharedPower*Test,Windowed*Test,SourceEvaluationTrace*Test,SourceTraceSharingTest,JointComputationPlanTest,Barrett*Test,ScratchReuse*Test,OrderedScalarReduction*Test,EffectPreservingReuse*Test,ByteSequenceSegments*Test' \
  -Dsurefire.failIfNoSpecifiedTests=false clean package
```

The checks cover the new general modular/binary-field paths, Barrett bounds,
source trace sharing, and the previously checked structural kernels. Cost-model
reductions remain estimates; these builds establish no timing improvement.

The unchanged normal Sandbox bootstrap passed: it fetched and verified the exact
published commit/tree, checked all eight POMs and seven freshly built JARs before
installation, and verified all fifteen installed files. Its 23 contract tests also
passed. The first attempt lacked this environment's JVM HTTP proxy and failed at
source acquisition after those tests; both original logs are retained. The next
normal invocation used the existing proxy and completed successfully. No source
check was weakened. Native and source-consumer results are recorded separately.
Historical Bouncy Castle measurements and Help captures keep their original SDK
identities. The prior `b751986d` receipt is retained unchanged in
`qualification-2026-12-10-generic-plans.json` beside the active receipt.

## Sandbox consumer qualification

The preserved Sandbox reference integration started at local commit
`d16b228d7c7ce6ed5aacc480f07acbbe2685cf5b`. Its tree is identical to published
reference commit `8422e2ba331755648853ee36e3a68e2d65d9f6ee`; this large integration
is a reference for smaller changes, not a single proposed merge. Two independent
source fixes were then committed locally:

* `0a7972e89aaf0899cc8ea6c81a5d1d99bd272de5` makes the existing Barrett rejection
  of an unresolved method binding explicit to static analysis. It preserves the
  original exception and diagnostic code. A malformed-JDK-call source test checks
  a genuinely absent invocation binding while the surrounding method remains
  bound. This addresses SpotBugs `NP_NULL_ON_SOME_PATH`; no observed runtime null
  dereference is claimed.
* `8b3118d5bdd64be04ea77950a2b6bb37bd56e01e` keeps the source-relative modular
  work estimate when a fixed-power saving elsewhere lowers total word work.
  The estimate can only raise the structural cost and includes receiver checks.
  A minimal non-corpus regression and redundant-reduction positive control explain
  this selection policy. The existing four-region SWU and Hawk expectations remain
  unchanged. The ranking-test helper now supplies receiver guards in their actual
  constructor argument rather than as reserved names.

The final tested source tree is `463de8950ea53cfb8cec6f9aa5c814bf94285a36`
at `8b3118d5bdd64be04ea77950a2b6bb37bd56e01e`. Every reference consumer invocation
below uses the active `7fed0cdb` SDK receipt, Temurin 25.0.5+8 and Maven 3.9.16.
All seven installed runtime JARs and eight POMs were rechecked against that receipt
after the runs; all hashes matched. The normal Maven entry points and profiles
were retained without reducing a gate or raising a budget.

| Source state / invocation | Result |
| --- | --- |
| Original reference / native package | Fails with one `NP_NULL_ON_SOME_PATH` finding in `JavaBarrettSource.call` |
| Barrett fix / focused source tests | 13 tests, zero failures, errors or skips |
| Barrett fix / native package | All nine reactor modules succeed; seven SpotBugs checks report zero bugs and zero analysis errors |
| Barrett fix / full standalone suite | 1,594 tests, two existing SWU assertion failures, zero errors, 25 conditional skips |
| New ranking regression against old production ranking | Eight tests, one expected regression failure, zero errors or skips |
| Ranking fix / focused tests with unchanged SWU and Hawk controls | 16 tests, zero failures, errors or skips |
| Ranking fix / repeated native package | Interrupted with exit 130 to relieve shared-host pressure; not a successful qualification |
| Ranking fix / full standalone suite | 1,596 tests, zero assertion failures, one scan timeout error, 25 conditional skips |
| Ranking fix / unchanged scan-class replay, alone | Six tests, zero failures, errors or skips |

The full final suite hit the unchanged five-second analysis limit in
`ProjectMathScanTest.oversizedSearchRegionsRemainLocalToTheirOwnCalculations`
while the shared host was unresponsive: the recorded cancellation was delayed to
46,395 ms. Its entire six-test class then passed alone with the same source, SDK,
profile and budgets. The original failed log and successful replay are both
retained; this is not represented as a single successful 1,596-test invocation.
The earlier two SWU failures are absent from the final full run as well as the
16-test focus run. No full-suite replay was needed to resolve this remaining
timeout uncertainty.

The native package command uses `-DskipTests`. It establishes native ECJ
compilation and SpotBugs results at the Barrett-fix commit, not native SWT test
execution or a final native gate at the later ranking commit. The interrupted
repeat provides no additional native qualification. Source-level mathematical
tests execute through the standalone harness; historical UI and performance
claims keep their own source and SDK identities.

Consumer commands (using the existing environment's Maven settings and local
repository):

```bash
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaBarrettSourceTest,JavaValueDenominatorTest test
./mvnw -pl sandbox_target,sandbox_common_core,sandbox_common,sandbox_test_commons,sandbox_math_cleanup_test \
  -am -DskipTests clean package
./mvnw -f qa/math-optimization/pom.xml clean test
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaCandidateRankingTest,BouncyCastleVersionProjectionTest,BouncyCastleBigIntegerTest,BouncyCastleFinalPreparationBudgetTest test
./mvnw -o -f qa/math-optimization/pom.xml -Dtest=ProjectMathScanTest test
```

The session executed these Maven goals through its existing `mvn-task` settings
adapter. `verification.json` records the tested source identities, distinct
outcomes, and raw and compressed log hashes. Failed and interrupted invocations
remain part of the evidence.

## Independent main-based ranking change

The ranking correction is also isolated as local commit
`aed3f977f855211a8f7e6de52d8ce3dd7409f73b` on main commit
`fa2da831e6595b5c93a0d4575199286337f28403`: three files, 33 additions and three
deletions. It needs no new SDK API or checked-plan source changes. The unchanged
main receipt uses the Maven Central 0.5.4 SDK from source commit
`40b391317f441f7b60292b67210e35767d81479c`.

Its normal bootstrap passed all 21 contract tests and verified the exact six
released JARs and seven POMs. The same 16-test ranking/SWU/Hawk focus then passed
offline on this independent main-based checkout, with zero failures, errors or
skips. All thirteen installed files still matched the receipt afterwards. These
released-SDK results are recorded separately from the reference integration and
do not replace its `7fed0cdb` evidence.

## Independent Barrett source adapter

The Barrett adapter, explicit null-binding rejection and existing four adapter
tests were also isolated in local commit
`4e173c819a3d8c60b73d2c35d82d9587128e4791`, tree
`936029cca623b0135298d35df601d15879a582df`, on local preparation base
`45b246c88f7b30f0c7e33f89d150275001214153` (checked plans, qualified SDK pin and
the independent ranking correction). This seven-file source change contains no
general quadratic-denominator adapter or other new optimization family.

The four production files match the reference implementation. One additional
test in `JavaImmutableValueTest` exercises the existing normal
`MathematicalAnalysis.analyze` entry, `Analysis.newEdit().apply` and exact Undo.
It also checks the narrowly admitted fresh-use path, the runtime metadata guard,
the retained original body, compiled original/generated outcomes across the
existing 65 input/fallback cases, and rejection of altered correction arithmetic.
The test does not substitute direct adapter calls for the ordinary entry.

On this isolated source and the unchanged `7fed0cdb` receipt, the offline command
below passed **20 tests** (four adapter cases and sixteen immutable-value cases),
with zero failures, errors or skips, in 31.903 seconds of Maven time. The existing
Maven/Surefire memory limits were retained and an outer 300-second timeout did not
expire. This is a standalone source test result; it adds no native SWT test claim.

```bash
./mvnw -o -f qa/math-optimization/pom.xml \
  -Dtest=JavaBarrettSourceTest,JavaImmutableValueTest test
```
