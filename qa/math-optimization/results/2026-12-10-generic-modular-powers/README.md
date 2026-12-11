# Generic modular-power consumer qualification

This is a source-bound SDK upgrade and an ordinary Java consumer qualification.
It does not establish a measured runtime improvement. The production change is
confined to `JavaCandidateRanking`; the existing Java extractor, emitter,
arithmetic proof and Apply obligations remain in force.

## Source and artifacts

- Regelsuche source: `1f20f6f75e0bd3d68535d8d67009592c9becaa14`.
- Source tree: `a44808292b9f2889556c205400eb443f20250e0b`.
- [Exact-source upstream CI](https://github.com/carstenartur/Regelsuche/actions/runs/48626629576):
  29 completed checks, 23 successful and six conditional skips. The retrieved
  check names, conclusions and job URLs are preserved in `source-ci.json`.
- Compiler: Eclipse Adoptium Temurin `25.0.5+8`; Maven `3.9.16`.
- Reproducible timestamp: `2026-12-10T00:00:00Z`.
- SDK JAR SHA-256:
  `29934f7a072528474923eb1fec94c6b839e19c8cf6102ae4e5d4d7cffff19eb7`.
- Sandbox base includes merged #2065 at
  `712f197e5ce73afbe34867b90281f661826c4bec`.

Two independent clean checkouts of this exact Regelsuche source produced identical
bytes for all seven runtime JARs and eight POMs. `reproduction-files.json` records
each path, size and digest. The first eight-module build ran 61 focused modular
tests with no failures, errors or skips. The second clean build reproduced the
artifacts with tests skipped; it is not counted as another test qualification.
The upstream full-source CI is a separate, independently executed qualification.

The Sandbox bootstrap then passed 23 tests and verified all fifteen installed
files against `sandbox_math_cleanup/lib/qualification.json`. Its effective local
repository was isolated from other concurrent SDK builds. The previous
`qualification-5ea2e01f.json` is byte-for-byte unchanged, and the historical capture
validator still rejects mixed or unknown source/artifact pairs. No screenshot was
recaptured or relabeled for this upgrade.

This source includes the ordinary fixed-power portfolio and explicit binary-field
operations. It predates [Barrett integration #1626](https://github.com/carstenartur/Regelsuche/pull/1626). Mathematical availability is
not Java source-adapter qualification; see the
[reachability table](../../../../sandbox_math_cleanup/GENERIC_CHECKED_PLANS.md).

## The two integration defects and their scope

### Equivalent emitted operations need one structural metric

For `x.multiply(x).mod(p)`, the original plan has a multiply and a reduction.
The SDK can represent the same operation as one fused `MOD_MULTIPLY` node. The
existing Java emitter spells that node as exactly one `multiply` and one `mod`.
An AST-based test counts those emitted invocations independently of the ranking.

| Representation | Previous structural work | Current Java structural work |
| --- | ---: | ---: |
| Explicit multiply, then mod | 4 + 4 = 8 | 8 |
| Fused SDK modular product | 10 | 8 |

Only the structural Java ranking for unknown operand sizes changes. Tests at
64-bit and 2048-bit source bounds continue to compare the actual source and
candidate assessments with `NumericExecutionCost`'s independent estimates. The
source-relative normalization from #2065 remains intact: it may raise a candidate
cost after removing authored reduction boundaries and cannot lower the structural
estimate. Receiver guards, retained outputs and storage still participate.

### The frontier needs the source envelope before selecting an incumbent

The SDK can call the candidate ranking before its final source callback. Previously
the first candidates were ranked without the source word envelope. The search
could select an incumbent that failed the later full cost comparison, then spend
the remaining allowance on window retries. A retained seven-power counterfactual
used the same 1,500,000-unit request with and without a prior source assessment,
before integration of Sandbox #2065:

| Reference available before search | Result |
| --- | --- |
| No | `INCOMPLETE_SEARCH_RELATION`, 684,903 reported work units |
| Yes | Checked candidate, source score 496 and candidate score 436 |

The adapter now initializes the reference once before its first candidate, when
necessary. It charges source preparation plus the complete source assessment on
that first candidate. The regression compares two fresh ranking instances and
asserts the exact identity
`lazyFirst.work = sourcePrepare.inspectionWork + eagerSource.work + eagerFirst.work`.
Both paths have identical scores and runtime-work estimates; subsequent cached
assessments have identical remaining work. This does not claim to reuse the SDK's
private prepared object, or eliminate all possible repeated preparation upstream.

## Preserved larger negative case and current consumer checks

The initial fixture had fourteen successive products, returned the fifteenth power
and the intermediate cube, and used a 2,000,000-unit file budget. Direct SDK
optimization found a checked model candidate (score 1,136 to 296), while the
ordinary Java region still returned `SEARCH_BUDGET_EXCEEDED` with 840,807 reported
work units under its remaining 1,499,831-unit allowance. Those distinct budget and
reported-work fields are preserved as observed; they are not a claim that the
reported amount equals the whole file allowance.

The complete initial diagnostic log is retained. The smaller seventh-power case
was used to isolate the ranking defect, not as a replacement for this negative
observation. The original fourteen-product shape remains an explicit consumer
test. With the corrected source initialization it finds a checked candidate under
the same 2,000,000-unit file budget; no work/state/time bound was raised. A separate
1,000-unit test requires unchanged source and no checked evidence.

The seventh-power fixture, also replayed with renamed variables, retains both
outputs and uses four products instead of six. After integration of #2065, its
model scores are 496 to 476; the earlier 436 remains only in the preserved
counterfactual log. The stronger relative normalization is not bypassed.
Generated and original Java compile with `--release 17 -Xlint:all -Werror` under
Java 25 and agree with independent `BigInteger.modPow` oracles for signed inputs,
prime and composite moduli, modulus one, and larger composite values. The same
tests check exact Apply/Undo, null and invalid-modulus exception outcomes, and
actual virtual-call counts on a BigInteger subclass. An opaque exponent-254
`modPow` call remains unchanged.

The first complete local run on the pre-#2065 base reported 1,529 tests, four
assertion failures, two environment errors and 17 skips. The assertion failures
were the existing reduced-square and SWU projection controls. The environment
errors came from sparse-checkout omissions: a Help provenance file and a Git blob
needed by JGit's source receipt. That failed run is retained. The full Sandbox
checkout was materialized, and #2065's stronger reduction penalty was integrated.
The next complete run reached 1,539 tests with five assertion failures and no
environment errors. One assertion expected the old, incorrectly cheap score
before the source callback; the candidate actually had score 529 from its first
assessment, above the source's 451. The other four assertions prescribed separate
source windows even when the new candidate kept every intermediate reduction.

The current SDK can optimize the two first SWU squares in one six-statement
prefix. The emitted branch retains all six modular boundaries, for example
`z.multiply(u.multiply(u).mod(p)).mod(p)`. The tests now inspect the actual emitted
Java AST: source `mod` plus `modPow` count must equal the optimized `mod` count,
no opaque `modPow` remains, and each `multiply` must be the direct receiver of a
`mod`, with parentheses ignored. A mutation test keeps the same total reduction
count but postpones the first reduction and must fail this structural check.
The full source hashes, budgets, four curve-profile executions, 100 point inputs,
subclass/exception outcomes and exact Apply/Undo checks remain in force. These
changes qualify the preserved arithmetic boundaries, rather than a particular
partition into source windows.

## Final local results and preserved evidence

| Gate | Observed result |
| --- | --- |
| Complete standalone mathematics suite | 1,540 reported; 1,523 passed, 17 existing opt-in skips; zero failures or errors |
| Focused ranking, modular-power and boundary checks | 43 passed; zero failures, errors or skips |
| Shared SDK bootstrap | 23 passed; all fifteen installed receipt files verified |
| First clean SDK dependency build | 61 focused tests passed across the modular math and SDK modules |
| Independent clean artifact build | All seven JARs and eight POMs byte-identical; tests deliberately not repeated |

`adapter-inputs.json` binds every changed Java/receipt input to its SHA-256 digest
and records the merged Sandbox base. The local build is described as a modified
adapter build, not as an unchanged build of that base commit. `local-validation.json`
records the final counts and model observations.

`qualification-evidence.tar.gz` contains the complete diagnostic and build logs,
171 final mathematics XML reports, two bootstrap XML reports, source receipts and
an internal file digest manifest. The 61 SDK results are retained in the original
per-class build log; its subsequent install lifecycle cleared the standalone XML
reports. Only one transient HTTP response cookie value is omitted from the
bootstrap log. `sha256.txt` binds the archive and the four adjacent JSON receipts.
The earlier unsuccessful observations remain identifiable by their original log
names; they are not substituted for the final successful run.

### Current-head CI follow-up

The complete local qualification above belongs to the initial published tree at
`b77143a7592f0149e3468ecaa32615576f0d64e6`. Its
[Codacy build](https://github.com/carstenartur/sandbox/actions/runs/48663167864)
and CodeQL compile found `EQ_DOESNT_OVERRIDE_EQUALS` in the new observing
BigInteger test subclass. Explicit delegations to BigInteger's `equals` and
`hashCode` preserve numeric value semantics independently of its observation
counter. All five modular-power round-trip tests pass after that fixture-only
correction; SpotBugs 4.10.5.0 reports zero bugs, errors or missing classes when
checking the outer test and its observing subclass at maximum effort and medium
threshold. This focused follow-up does not relabel the earlier complete run.

The first [native Help run](https://github.com/carstenartur/sandbox/actions/runs/48663167891)
passed eight of nine scenarios. The mathematics scenario reached its fifth
fixture and rejected the stale expected preview: the actual registered cleanup
already emitted the three-region SWU result qualified above. The expected output
and visible-fragment selector now match that captured actual preview. Its input,
profile, budget, preview equality, compilation, Apply and byte-exact Undo checks
are unchanged. A fresh standalone replay matches the expected output byte for
byte, retains all nine modular boundaries across its three regions, restores the
original exactly on Undo, and compiles with `--release 17 -Xlint:all -Werror`.
The [second native run](https://github.com/carstenartur/sandbox/actions/runs/48667526810)
at `857a5d28cb9dcf8029cded48187d07815e4455c1` passed the exact complete preview
comparison, then rejected the long first declaration at the unchanged per-character
visibility gate. The visible example now focuses the later, shorter `tv3` square
from that same complete class. The full source, expected output and all native
assertions remain unchanged. Both partial captures remain failed evidence; a
successful complete capture supplies the current images and provenance below.

The [completed native capture](https://github.com/carstenartur/sandbox/actions/runs/48669965586)
on `4ba1a8e19722bad3cd8e8407a799f73c86cd4f59` passes all nine SWTBot scenarios
with no failures, errors or skips. The full preview, Apply, byte-exact Undo and
per-character visibility assertions pass. Only the subsequent read-only comparison
with the previous committed baselines fails, as expected. Artifact `16468187358`
has ZIP SHA-256 `ababaf83e2428bdffd5d80d2470671d52bea9229acd1971ee22762261146051e`;
its deterministic tar and all 44 manifest entries were independently checked.
The five mathematics provenance files and the fifth PNG are copied byte for byte
from that artifact. The other four mathematics PNGs are byte-identical. Every
complete before/after source matches the fixtures, all profiles are unchanged,
and all five captures bind SDK source `1f20f6f75e0bd3d68535d8d67009592c9becaa14`,
its qualified JAR and compiled adapter fingerprint
`883f034901d36b6173c5fb6650f352428d8e68ffba35f3bda90482786ebc071a`.

`native-help-evidence.tar.gz`, bound by `sha256.txt`, retains the complete capture
job log, successful native XML, artifact and digest receipts, and cache diagnosis
below. Separate historical entries preserve both failed native XML reports and
the six replaced baseline files exactly as committed on accepted main `712f197e`.
The initial qualification archive and earlier SDK receipt remain unchanged.

The automatic cleanup review also requested explicit UTF-8 on four test-source
write calls. These retain the existing `Files.writeString` encoding. All four
edited test sources compile with Java 25 `-Xlint:all -Werror`; no additional full
test run is claimed for this spelling-only change.

The Guarded-Root job on `4ba1a8e19722bad3cd8e8407a799f73c86cd4f59`
[stopped before tests](https://github.com/carstenartur/sandbox/actions/runs/48669965538/job/149594052890)
because Maven Central returned HTTP 429 for the Surefire 3.6.0 POM. Its generic
restore selected a scanner archive; the mathematics seed was only looked up after
the tests. In contrast, [accepted main 712f197e](https://github.com/carstenartur/sandbox/actions/runs/48656604313/job/149546063150)
had already run the same Surefire version with 11 source/semantic and seven
benchmark-contract tests passing, then saved the successful
`maven-swt-qa-v1-Linux-X64-59d713adfdc1e43b9f692b0c04da80c91af5729125cf9f819bb59b163b83e2ca`
seed. Guarded-Root now restores that existing cache family, with the exact key
preferred and an OS/architecture prefix fallback, before the unchanged current-SDK
identity check and both test stages. Saving still requires both stages to succeed.
All 58 existing Maven-wrapper contract executions pass after strict Java 25
compilation, including negative controls for lookup-only mode, missing fallback
and restoring after SDK verification. No repository, dependency version, offline
selection or quality gate changes.

## Subsequent current-head CI repairs

On `93533be57bdc2edcbdd11c24d8cab20504b711ab`, native Help reproduction and the full coverage reactor pass.
Maven run `48674802266` instead encounters Central HTTP 429 for Surefire's unchanged 3.6.1 provider twice.
The retained main build cache exists, but GitHub searches every PR-scope prefix before searching main;
the broad scanner fallback therefore selects an incomplete PR archive first. The two Maven producers
and shared Linux restore now retain only their qualified OS/architecture cache families. Saving and
current-SDK identity checks are unchanged. All 59 wrapper-contract executions pass with strict Java 25.

The second Maven attempt also exposes a sporadic `RepositoryImportTest` temporary-directory cleanup race.
EGit's asynchronous JGit filesystem measurement can recreate `.git` parents while JUnit removes them;
a cold local replay observes the probe and matching background stack, while repeated trials can pass.
Preparing that measurement at the stable temporary-directory parent preserves all four import cases,
cancellation assertions and mandatory cleanup. The final cold replay passes all four and leaves no paths
after the background measurement finishes. The edited test compiles directly with strict javac; only the
unchanged production helper's copyright opener is normalized in the isolated replay. Native CI remains authoritative.
`ci-followup-evidence.tar.gz` retains both original job logs, source bindings, replay details and cache evidence.

## Reproduction

Build the exact pinned SDK in two independent clean checkouts with the same
compiler and timestamp. The first build's focused classes are:

```sh
mvn '-P!product-reactor' -pl regelsuche-optimization-sdk -am \
  -Dproject.build.outputTimestamp=2026-12-10T00:00:00Z \
  '-Dtest=FixedPowerComputationTest,SmallModularPowerTest,ModularBackendCostTest,ModularComputationDomainTest,ModularCompositionTest,ModularAdapterReductionTest,ModularReductionOptimizationTest,ModularShiftTransportTest,FixedPowerPortfolioTest,FixedPowerCoreTest,ModularArithmeticCongruenceTest' \
  -Dsurefire.failIfNoSpecifiedTests=false clean package
```

Use the same reactor and timestamp with `-DskipTests clean package` for the
independent artifact reproduction, compare all fifteen receipt entries, then
install the qualified first build. In Sandbox run:

```sh
./mvnw -f qa/regelsuche-sdk-bootstrap/pom.xml test exec:java
./mvnw -f qa/math-optimization/pom.xml test
```

The existing standalone Maven gate compiles production and tests with all javac
warnings as errors. Native workbench and distribution CI remains a separate
required gate for the resulting pull request. There is no timing claim, budget
increase, disabled gate, new library-specific selector or generated SDK dependency.
