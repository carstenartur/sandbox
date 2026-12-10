# General optimization SDK qualification — 2026-12-10

The active Sandbox source receipt binds the seven-JAR optimization runtime to
published Regelsuche commit `7fed0cdb499a0cde8b0ef9ad20c61bfde7aa4f13`, tree
`cbdc82f7769253e079336a0ccc0f43b9b68fca5c`. This is a source-bound development
snapshot, not a new Maven Central release or an Eclipse product test.

These are retained qualification results from the preceding integration work.
Preparing the small SDK-pin prerequisite rechecked the recorded artifact and
log hashes; it did not rerun Java, Maven or consumer tests.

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
identities. The prior `5ea2e01f` receipt from Sandbox #2064 is retained unchanged
in [qualification-2026-12-10-checked-plans.json](../../../../sandbox_math_cleanup/lib/qualification-2026-12-10-checked-plans.json).
The screenshot qualification list recognizes that complete revision/hash pair;
the actual capture files and their provenance remain unchanged.

## Integration prerequisite

The independent source-relative modular-ranking fix must precede activation of
this pin. The general power search exposes a cost-accounting distinction in the
existing SWU route; without that fix two existing regressions fail. Its production
change and consumer results belong to the separate ranking slice. These retained
upstream builds and bootstrap results do not replace that integration gate.
