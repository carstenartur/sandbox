# Generic Bouncy Castle implementation, 10 December 2026

This reference integration implements the reusable mechanisms investigated on
`bcgit/bc-java@156bb51e412b7a2d087282b0fd53c2122a2653ef`. It also preserves
the measured candidates, rejected alternatives and their source-bound tests.
It is a development reference branch, not an ordinary merge candidate or a
released Bouncy Castle optimization package.
This file preserves the original qualification cohort. Later general source
adapters have a [separate qualification record](../2026-12-10-generic-source-integration/README.md).

## Implemented mechanisms and admission

| Mechanism | Reusable implementation | Current Bouncy Castle outcome |
| --- | --- | --- |
| Effect-preserving value reuse | Independent Regelsuche effect/snapshot replay; Java source closure, fresh copies and structural preview | Available for closed primitive helpers. SHA-512/SNTRU reuse is rejected without a complete state/effect proof. |
| Ordered byte segments | Checked byte ordering and integer bounds, real segmented SHA-512 comparisons | The manual SNTRU streaming experiment has policy-frame counterexamples and is not selected. |
| Fixed public exponents | Exact ordered multiply/square trace, bounded source specialization and fallback | The current BLS expansion exceeds the automatic 16-run limit; its prepared experiment remains reproducible. |
| Private scratch workspaces | Independent reset/lifetime model; private synchronous Java call-graph analysis; ordinary Apply/Undo and Quick Assist | Current HQC GF2x uses one private workspace per invocation. Full KEM measurements support substantial allocation savings. |
| Binary-field powers | Checked degree-2-through-8 fields, linear squaring and power schedules; independent Java kernel decoding | Current Polynomial inverse uses seven linear squares and four products. Complete Shamir timing remains inconclusive. |
| Computed byte packing | Checked eight-lane arithmetic, independent kernel replay, alias/tail/carry guards | Current HQC Reed-Solomon candidate is available only through explicit opt-in; no complete-call speedup was established. |
| Ordered scalar accumulators | Conditional scalar schedule certificate and separate Java caller-contract API | Current ML-KEM/ML-DSA candidate qualification is separate from ordinary cleanup admission. |
| Guarded modular squares | Existing generic source discovery and precise original fallback | Four current SWU regions produce the reviewed candidate; eight embedded BC tests pass. Timing is exploratory. |
| BLS window, common denominator, norm root | Reviewable current-source patches and full-call comparison harness | The norm root has the strongest local decompression result. These patches do not establish Java Montgomery field laws. |
| BLS projective transport | Reviewable patch, independent current tests and retained negative measurement | Rejected: the measured allocation is higher. |

The new scratch, effect, ordered-power, byte-field, packing and scalar adapters
recognize source bodies and bindings. Their current-source fixture pins reproduce
the measured cohort and are not their admission rules. This does not describe
every older adapter: `JavaQuadraticDenominatorOptimizer` still has a separate
BC-name/four-source-hash admission path. The later general quadratic-value and
bounded Barrett source projections supplement that legacy path; they do not
remove its requirements or establish the current Montgomery/limb implementation.
Mathematical validity, Java source admission and measured usefulness remain
separate decisions. No machine-level constant-time proof is claimed.

## Reviewable Regelsuche changes

The original independent PRs all target `main` (their live status may have
advanced since this recorded cohort):

| PR | Scope |
| --- | --- |
| [#1620](https://github.com/carstenartur/Regelsuche/pull/1620) | Effects, fresh copies and ordered byte segments |
| [#1621](https://github.com/carstenartur/Regelsuche/pull/1621) | Exact ordered public-power traces |
| [#1622](https://github.com/carstenartur/Regelsuche/pull/1622) | Private scratch initialization schedules |
| [#1623](https://github.com/carstenartur/Regelsuche/pull/1623) | Binary-field arithmetic and computed packing |
| [#1624](https://github.com/carstenartur/Regelsuche/pull/1624) | Conditional ordered scalar schedules |

The SDK pin is
`b751986dae5df13e0171964e988319e4030518bd`, tree
`6a4e6e56ad5ce93b2ea5d926425f6d0c992f2e1c`.
Two clean builds passed 28 focused core/SDK tests each and reproduced all seven
runtime JARs and eight POMs byte for byte. The shared bootstrap/wrapper suite
passed 23 tests and verified all fifteen installed files. See the
[SDK receipt and provenance](../../../../sandbox_math_cleanup/lib/README.md).
The [reproducibility record](sdk-reproducibility.json) binds both successful
build logs, their test counts and all fifteen identical artifact digests.
Historical Eclipse captures retain their original complete SDK identity.

Sandbox's prerequisite [#2064](https://github.com/carstenartur/sandbox/pull/2064)
remains an independent review change. Subsequent ordinary Sandbox PRs must be
based on updated `main` after that prerequisite is merged. This large reference
branch does not bypass the repository's review-size or dependency policy.

## Recorded verification

The final source state is
[`0f864f43800c`](https://github.com/carstenartur/sandbox/commit/0f864f43800c1ca3459a033539538441ad439d82),
tree `2ba12ba30072249d24bfe17b4bc479a92997d73b`. The production code is identical
to the preceding `b52cf4c0d367` reference used for the complete headless run;
the follow-up only isolates the SWU test output and updates its reproduction
instructions. Later changes in this directory record evidence and clarify
the interpretation, without changing production or test code.

| Check | Observed result |
| --- | --- |
| Complete headless qualification | 1,570 tests recorded: 1,545 executed, no failures or errors, 25 conditional skips. |
| Current Bouncy Castle fixtures | All eight distinct fixtures passed across the initial run and the corrected SWU rerun. |
| Clean SDK builds | Two tested builds, 28 tests each; all seven JARs and eight POMs reproduced byte for byte. |
| SDK bootstrap/wrapper | 23 tests passed and all fifteen installed files verified. |
| Native Maven/Tycho package | All nine reactor modules succeeded. Seven applicable SpotBugs checks reported zero findings; 177 mathematics test sources compiled. |
| Native Eclipse UI execution | Not executed in this environment. The package command explicitly used `-DskipTests`. |

The first current-source run passed seven fixtures and failed only because
SWU reused an existing output directory. The scanner correctly refused to
overwrite that earlier evidence. The test now uses a fresh JUnit temporary
directory by default and its focused rerun passed, including eight embedded
Bouncy Castle tests. Both the failed initial log and the successful rerun are
retained, so this is not reported as a single successful eight-fixture run.
See [verification.json](verification.json) for exact identities, raw-log and
archive digests, counts, completion times and commands.

The local display server could not open its required listeners. An attempt to
dispatch the existing GitHub Maven workflow was also blocked by browser
recovery errors; no new native UI run was started. Headless checks and native
compilation therefore do not establish workbench lifecycle execution.
At this recorded stage the prerequisite #2064 retained its review requirement and the
[frozen SWT artifact download failure](https://github.com/carstenartur/sandbox/actions/runs/48538009881/job/149123763580).
That fixture failed with HTTP 404 before candidate execution. Its pin and
required check were not weakened.
The later [explicit SWT release cohort](../2026-12-10-swt-release/README.md)
records the repaired source/binary/native pins and successful hosted A/B run;
it leaves this historical failed attempt intact.

## Evidence and selection

| Experiment | Supported result | Complete evidence |
| --- | --- | --- |
| HQC scratch | Encapsulation allocation −37.09 to −62.82%; decapsulation −38.52 to −65.45%. Three of six timing comparisons have disjoint intervals. | [HQC workspace](../hqc-private-workspace-2026-12-10/README.md) |
| BLS norm root | Decompression/recompression 890.39 → 108.22 µs and 549,418 → 17,202 B/op locally. Full verification allocation −5.85%; its timing intervals overlap. | [Current BLS](../2026-12-10-current-bls/README.md) |
| BLS window | Decompression/recompression −27.05% time and −41.41% allocation locally. | [Current BLS](../2026-12-10-current-bls/README.md) |
| BLS common denominator | Small lower means; timing and allocation intervals overlap. | [Current BLS](../2026-12-10-current-bls/README.md) |
| BLS projective | Allocation +7.85% relative to the common-denominator cohort; not selected. Its timing was exploratory. | [Current BLS](../2026-12-10-current-bls/README.md) |
| Byte-field powers and packed HQC | Checked operations and complete-consumer equality. All ten timing comparisons remain inconclusive. | [Binary fields](../2026-12-10-binary-fields/README.md) |
| SWU | Lower allocation means in all eight comparisons; disjoint allocation intervals in seven. Concurrent compilation prevents a time conclusion. | [Current SWU](../2026-12-10-current-swu/README.md) |
| SNTRU | Six real frame-policy counterexamples. Neither timing nor allocation comparisons establish a complete-call benefit. | [Current SNTRU](../2026-12-10-current-sntru/README.md) |

These are local measurements of the pinned code on the recorded JVM. Separate
cohorts must not be added as independent percentage gains. In particular, the
norm measurement is not a measurement of every BLS patch combined, and the
packed HQC experiment does not include the scratch-workspace change.

## Reproduce the current-source candidates

To reproduce this original cohort, use the exact source revision linked above
with its original SDK receipt. Provision that pinned SDK using the repository bootstrap, then run ordinary
headless QA. The actual current-source fixtures additionally need a mirror of
the pinned Bouncy Castle repository and the matching compiled baseline JAR:

```bash
./mvnw -f qa/regelsuche-sdk-bootstrap/pom.xml compile exec:java
./mvnw -f qa/math-optimization/pom.xml test
./mvnw -f qa/math-optimization/pom.xml test \
  -Dtest=HqcCurrentWorkspaceTest,BouncyCastleCurrentSwuTest,BouncyCastleByteFieldCurrentTest,BouncyCastleComputedPackingCurrentTest,JavaOrderedPowerCurrentTest,JavaCurrentBlsCandidateTest,JavaCurrentSntruCandidateTest,MlCurrentAccumulatorTest \
  -Dsandbox.math.bc.current.checkout=/absolute/path/to/bc-java \
  -Dsandbox.math.bc.sourceMirror=/absolute/path/to/bc-java \
  -Dsandbox.math.current.remote=file:///absolute/path/to/bc-java \
  -Dsandbox.math.current.binary=/absolute/path/to/bc-base.jar \
  -Dsandbox.math.bc.byteField.current=true \
  -Dsandbox.math.bc.computedPacking.current=true
```

JGit checks the repository/ref/commit and creates isolated checkouts. The
fixtures compile separate original/generated classes, perform kernel or
complete-consumer comparisons as documented per fixture, and preserve
source/bytecode receipts. See each fixture's README for
the exact candidate patches and upstream test-suite registrations. The rejected
SNTRU fixture is expected to *confirm* its counterexamples, not assert general
equivalence. The scalar API requires its documented explicit caller contract.
Its current ML-KEM/ML-DSA qualification covers the affected kernels;
complete KEM/signature performance and production caller-contract validation
remain open.

Native Eclipse tests remain governed by the ordinary Maven/Tycho workflow.
Headless source qualification does not replace workbench lifecycle execution.
