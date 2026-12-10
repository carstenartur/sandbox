# Published review slices — 10 December 2026

This checkpoint records exactly ten published Sandbox branches and their retained
headless test evidence, at the point before new PRs were opened for these slices.
It is a resumption record, not a new qualification of the combined reference tree.
The reference branch remains a draft integration source, not a merge candidate.

[verification.json](verification.json) binds the full local and published SHAs,
trees, dependencies, selectors, results, original logs and original Surefire XMLs.
[published-slices.json](published-slices.json) preserves the publishing agent's
mapping byte for byte. All ten local trees match that mapping. Hosted commit
objects were not present in the local object store, so this archive did not
perform an additional remote check or assert current CI/mergeability status.

## The ten slices

Counts describe separate invocations and must not be added as distinct coverage.
All unmarked focus counts have zero failures, errors and skips. The native UI
paths in the last column were not executed by these headless invocations.

| Slice | Published branch and immutable head | Prerequisite | Retained execution | Native path or other limit |
| --- | --- | --- | --- | --- |
| SDK pin | [chore/pin-general-optimization-sdk-20261210 · 8668dfb5](https://github.com/carstenartur/sandbox/commit/8668dfb59abe6d2c11099b681a94e7bda9f11dd8) | Main containing checked plans #2064 and independent ranking #2065 | No new JVM. Historical clean SDK build: 162 tests, separate 4-test trace follow-up; second clean build: 166. [Existing SDK evidence](../2026-12-10-sdk-general/README.md). | Receipt and bytes only; no new native product/UI qualification. |
| Structural replay budget | [fix/shared-structural-replay-budget-20261210 · 85f3e7f9](https://github.com/carstenartur/sandbox/commit/85f3e7f993cca8cfa607a9ff1449bb4bdc3bb87b) | SDK pin | [11 tests](logs/sandbox-structural-budget-focused.log.gz): structural replay. | `MathematicalEnvironmentTest`; native LTK Apply/Redo. |
| Effect-preserving reuse | [feature/effect-preserving-byte-reuse-20261210 · 66426ac8](https://github.com/carstenartur/sandbox/commit/66426ac89d8a09a8173300fa9f844a58b2769b88) | Structural replay budget | [19 tests](logs/sandbox-effect-reuse-focused.log.gz): 8 effect-source + 11 replay. | `MathematicalEffectReuseAssistTest`, `MathematicalQuickAssistTest`, workbench behavior. |
| Ordered public powers | [feature/ordered-public-power-20261210 · 13e61216](https://github.com/carstenartur/sandbox/commit/13e61216e233724a5da9cb3a18b9dd5d2c1257ac) | SDK pin | [31 tests](logs/ordered-power-focus.log.gz): 6 ordered + 9 fixed + 16 fixed-window. | Native cleanup, preview, Apply/Undo. |
| Source-proved Barrett | [feature/source-proved-barrett-kernels · ea50f9a0](https://github.com/carstenartur/sandbox/commit/ea50f9a0f426a5a5f4c775931b4a7fb496d0080c) | SDK pin | [20 tests](logs/barrett-source-focused.log.gz): 4 Barrett-source + 16 immutable-value. | Native cleanup, preview, Apply/Undo. |
| Scalar accumulator | [feature/scalar-accumulator-plans-20261210 · f5635181](https://github.com/carstenartur/sandbox/commit/f5635181dd5a1ae3f158b4aeb92afb3791859e77) | Structural replay budget | [16 tests](logs/sandbox-scalar-accumulator-focused.log.gz): 5 accumulator + 11 replay. | Explicit caller contract remains required; no automatic UI admission added. |
| Quadratic denominators | [feature/source-proved-quadratic-denominators · 98f34c38](https://github.com/carstenartur/sandbox/commit/98f34c388f93253bd0a86f8bef848de525b166de) | SDK pin and strict-contract metadata `4f24dc8e` | [62 reported tests](logs/quadratic-values-focused.log.gz): 61 pass, 1 explicit legacy upstream skip; no failures/errors. | Native coordinated UI/Apply/Undo. Upstream skip is detailed below. |
| Private scratch workspaces | [feature/private-scratch-workspaces-20261210 · 87a7d00d](https://github.com/carstenartur/sandbox/commit/87a7d00d842877820523a9e622175b07b27fcba8) | Effect-preserving reuse | [Existing evidence](../../../../docs/results/scratch-source-projection-2026-12-10/README.md): four distinct one-case red probes, then 11 passing cases. | `MathematicalScratchAssistTest`; native workbench. |
| Byte-field powers (G) | [feature/generic-byte-field-powers-20261210 · 82dc3074](https://github.com/carstenartur/sandbox/commit/82dc3074ad092bfb4b88d5bfa3512ba2a269d7b6) | SDK pin | [14 tests](logs/sandbox-byte-field-powers-focused.log.gz): 7 byte-field-power + 7 inversion. | Native cleanup, preview, Apply/Undo. |
| Computed byte packing (H) | [feature/computed-byte-packing-20261210 · a0507e15](https://github.com/carstenartur/sandbox/commit/a0507e15fa1c4367834ca288e2eb420014ef86b8) | Byte-field powers | Initial selector: 29 pass + 1 fixture failure. Diagnostic replay: 1 failure. Corrected targeted replay: 1 pass. See the three retained runs below. | Native preferences and `MathematicalOptionsInitializerTest`; native cleanup/Apply/Undo. |

The quadratic branch's metadata prerequisite is local `1546143dbc8797b4d767e45e44b6aebc96bd0e59`,
published as [4f24dc8eb592ea56592b3f91d4822190ee29bd0f](https://github.com/carstenartur/sandbox/commit/4f24dc8eb592ea56592b3f91d4822190ee29bd0f).
It is an eight-file strict-diagnostics contract-comment correction already included
under that family branch, not an eleventh family slice. The single skipped test is
`JavaQuadraticDenominatorTest.appliesTheVerifiedScheduleToPinnedUpstreamSource`:
system property `sandbox.math.bc.rational.upstream` was absent. Its original XML
retains that reason; it is not counted as an executed upstream qualification.

## H: preserve the failed fixture and the targeted correction

The [initial run](logs/sandbox-computed-byte-packing-focused.log.gz) used local
`f9490b3c69cc1620e4d9ef441d75a37f81bf7919`. `MathCleanUpOptionsTest` passed 18 cases,
`ProjectMathScanTest` passed 6, and `JavaComputedBytePackingTest` passed 5 of 6.
The isolated positive seed kept `initialize` private and unused. Strict JDT
diagnostic preservation therefore refused the proposed rewrite. The effectful
receiver regression passed in this initial run.

The [diagnostic replay](logs/sandbox-computed-byte-packing-fixture-diagnostic.log.gz)
only improved the assertion message in an uncommitted test edit. Its one case
still failed and exposed `GENERATED_DIAGNOSTIC_INTRODUCED: 603979894`, the unused
private-method diagnostic. Production code did not change. The final test-only
commit `c893f94785b4260e489fbc355126eb483ceb1885` made that isolated entry point
public; its [one-case replay](logs/sandbox-computed-byte-packing-fixture-fixed.log.gz)
passed with the same compiler and budget settings. The 30-case selector was not
rerun and is not reported as one uninterrupted green run.

The original 18-case options and 6-case scan XMLs are retained. The six-case packing
XML and the diagnostic replay XML were overwritten by Surefire's later targeted
invocations; their complete original logs remain. The final one-case XML is
retained separately. No XML has been reconstructed or relabelled. The native
initializer key-count correction from 20 to 21 is present in source but its native
test has not been executed here.

## Existing SDK and Scratch evidence remains separate

The active SDK receipt pins Regelsuche
`7fed0cdb499a0cde8b0ef9ad20c61bfde7aa4f13`, tree
`cbdc82f7769253e079336a0ccc0f43b9b68fca5c`. The
[historical manifest](../2026-12-10-sdk-general/verification.json) retains both
independent builds, the separate first-build trace follow-up, and bootstrap
contract/proxy-retry phases. This archive rechecked the five retained SDK logs and
the 7 installed JAR plus 8 POM hashes against the existing receipt. These are byte
checks, not a new build or a new test execution. Earlier broader consumer failures,
interruption and replay records remain unchanged in that historical manifest.

Scratch's [existing manifest](../../../../docs/results/scratch-source-projection-2026-12-10/verification.json)
retains the exact limits on intermediate red-run source identities. Its green
working tree was committed as local `b3a2082e07d6b27b022197de843ecadd56f0c74c`;
the publication mapping identifies code commit
[b1fe7c7334ee16e004cdd0f8c01431227efb204f](https://github.com/carstenartur/sandbox/commit/b1fe7c7334ee16e004cdd0f8c01431227efb204f)
and final evidence head `87a7d00d842877820523a9e622175b07b27fcba8`.
All five existing compressed logs were hash-checked in place. The final original
11-case XML is additionally retained here; no Scratch test was rerun for this
archive.

## Reference preservation and next integration boundary

Reference commit `f937212c3413bd0fe94589f59bc408ff51d44c0d` already contained both
Scratch fixes, their original evidence and the initializer key-count correction.
The separate test-only commit `ce8cf28b8a5dea1eb8f076e6090c3d465d8d815a` adds five
methods in four files: Scalar (+20 lines), byte-field powers (+14), computed packing
(+45), and ordinary Barrett/immutable-value analysis (+23). There are no deleted
test lines or production changes. Both existing Barrett/quadratic combination
tests in `JavaValueDenominatorTest` and all four `JavaBarrettSourceTest` cases are
unchanged. The reference tree with these additions has not been executed.

The retained focus runs used Java 25, `-Xlint:all`, `-Werror`, the existing 768 MiB
Maven/Surefire limits, an outer 300-second timeout, the qualified SDK cache, and
the existing offline headless Maven entry point. Exact selectors are in the
manifest and XMLs. Ten original logs and 22 original XMLs are stored as lossless
Gzip files with both compressed and uncompressed SHA-256 values.

For continuation, integrate ordinary PRs into `main` only after their prerequisites
are merged: ranking before pin; pin before budget, powers, Barrett and metadata;
budget before effect/scalar; effect before scratch; metadata before quadratic;
byte-field powers before computed packing. Native CI and workbench checks remain
separate gates. The combined reference is preserved for review and regression
coverage; these isolated results do not certify its full reactor or UI behavior.
