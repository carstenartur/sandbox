# Qualified SDK source and Java Barrett bridge, 2026-12-11

## SDK source and reproducible artifacts

The exact Regelsuche source is
`d6187057d41058ffcc3994156e245424524ca775`, tree
`eb432d3047e4ec948517ab4c9c23439cc3a40857`.
[Upstream workflow 48815780488](https://github.com/carstenartur/Regelsuche/actions/runs/48815780488)
completed successfully. The [read check inventory](source-ci.json) contains
23 successful checks and five conditional skips, with no pending check.

Two separate clean source worktrees built the eight-module SDK reactor using
Temurin 25.0.5+8, Maven 3.9.16 and the fixed output timestamp
`2026-12-11T00:00:00Z`. They used the same isolated Maven dependency cache.
All seven runtime JARs and eight POMs matched byte for byte;
[reproduction-files.json](reproduction-files.json) records every path and digest.
The SDK JAR SHA-256 is
`92157b2f1e27fd2a123d6b2b3b9c02dc356aeb3f680dd67e79d98c5fa9619910`.
The installed consumer JARs were checked against those same bytes.

Sandbox's unchanged SDK bootstrap passed all 23 tests under Java 25 and then
verified the new receipt against all installed JARs and descriptors. The combined
`test exec:java` invocation took 31.037 seconds and required no bootstrap or gate
configuration change.

The first build ran 79 focused tests in 15 suites: 35 mathematical-core tests
and 44 SDK tests, with no failures, errors or skips. This covers the Barrett
theorem and typed projection, field and packed-field computations, fixed powers,
modular composition, operation costs, reduction transport and congruence.
The second build compiled the same source and tests without executing tests.
The first build took 50.855 seconds; the second took 29.539 seconds. These are
build durations, not application performance measurements.

From either unchanged Regelsuche checkout, reproduce the artifact build with:

```bash
./mvnw -P'!product-reactor' -pl regelsuche-optimization-sdk -am \
  -Dproject.build.outputTimestamp=2026-12-11T00:00:00Z \
  -Dtest=BarrettReductionTest,BarrettReductionSdkTest,BinaryFieldComputationTest,BinaryFieldPackingComputationTest,FixedPowerComputationTest,SmallModularPowerTest,ModularBackendCostTest,ModularComputationDomainTest,ModularCompositionTest,ModularAdapterReductionTest,ModularReductionOptimizationTest,ModularShiftTransportTest,FixedPowerPortfolioTest,FixedPowerCoreTest,ModularArithmeticCongruenceTest \
  -Dsurefire.failIfNoSpecifiedTests=false clean package
```

For the second clean worktree, use the same source, compiler and timestamp with
`-DskipTests clean package`. The qualified Sandbox bootstrap verifies all
fifteen descriptor/binary hashes before using this source snapshot. It requires
the existing explicit refresh switch when replacing older snapshot bytes.

The previous `1f20f6f7` qualification is retained unchanged. December 10 consumer
measurements, historical Eclipse screenshots and native Bouncy Castle runs keep
their original source and artifact identities. This SDK source qualification
does not establish a new Maven release, Eclipse product release, complete native
Bouncy Castle run or measured speedup for the current Java adapter.

## Native Eclipse recapture for this SDK

[Run 48840214802](https://github.com/carstenartur/sandbox/actions/runs/48840214802)
captured source `c9e9ea8e265a1b03cdc5d448e6a34621d1d72bb7` with the qualified
SDK above. All nine selected Help SWTBot tests passed without failures, errors
or skips, and their Maven build succeeded. The final reproducibility check
failed because five capture receipts still described the preceding adapter/SDK.

The five updated receipts were copied unchanged from verifier artifact
`16552409244`, SHA-256
`120ac2e9c56a7cb9d55a4b39ddf4bf998fa982a673b8821e7246fddea7ba7f0b`.
All 44 manifest files were verified. The PNGs, profiles, source and generated text
are byte-identical; only the actual adapter class fingerprint, SDK source revision
and SDK JAR hash changed. These are fresh capture results, not relabeled history.

The original [SWTBot report and Eclipse log](eclipse-help-swtbot-diagnostics.zip)
are retained from artifact `16552699042`, SHA-256
`088206683a1dc5c0fede99b8bb80340e820ff5697ee35d214852b39ff0c8f7ed`.
This establishes the selected native UI flows for that exact source and SDK.
The subsequent CI must independently reproduce the adopted capture baseline;
it does not replace full product, upstream Bouncy Castle or runtime qualification.

## Source-bound Java Barrett projection

The Java extractor now admits a private static, same-class BigInteger helper
only after checking its complete body and resolved bindings. The supported body
computes `q = (x * mu) >> shift`, then `r = x - q * p`, followed by exactly two
`if (r.compareTo(p) >= 0) r = r.subtract(p)` corrections and `return r`.
It rejects extra statements, altered comparisons, missing corrections, effects,
foreign-class initialization, instance qualifiers and unsupported dispatch.
Names and source hashes do not select a helper.

The shared SDK checks the actual modulus, reciprocal and shift, and derives
the argument interval from the typed input expression. No range is assumed for
an arbitrary BigInteger parameter. The interval `[0, 2*p*p-1]` is accepted;
an interval including `2*p*p`, a negative interval or an unknown bound is not.
Each attempted SDK proof reserves its full 2,000-work ceiling in the existing
request-local account, including failed attempts. Cancellation and the parent
deadline remain active. Same-class BigInteger fields used only inside the helper
receive the existing exact-class/non-null guards; shadowed names are rejected.

A proved helper call becomes ordinary typed modular IR. It then uses the existing
candidate search, independent modular proof, emitted Java re-extraction, source
diagnostic check and final cost/guard gates. Generated code has no SDK dependency.
The helper's multiply/shift/compare/correction implementation uses the existing
remainder model at this projection boundary; its actual Java runtime has not been
separately calibrated. This adapter does not invent a measured Barrett-versus-JDK
cost advantage.

The final focused Java 25 run passed all 21 tests in 25.159 seconds: five
source-contract tests, eight compiled consumer roundtrips and eight existing
modular-power/cost regressions, with no failures, errors or skips. The positive
roundtrip starts with a source-proved `BigInteger.valueOf(long)`, uses a 129-bit
constant modulus and a seventh-power chain, and succeeds under the unchanged
2,000,000-work file budget. The independently compiled original and generated
Java agree with the arithmetic oracle for signed inputs; renamed helpers and
exact Apply/Undo are included. A separate generated fallback preserves the
null field value observable during recursive class initialization. Small/even
and composite moduli have independently checked projection boundaries, but
not every projected source has a profitable emitted candidate.

The retained small-ring counterexamples matter: for modulus 43 and a bounded
factory input, the SDK found a word-cost improvement with six fused products,
not the sought four-product chain. Its structural operation cost was 56 to 64,
and the existing additional Java operation/guard gate rejected Apply. For the
unproved BigInteger input, the relative word envelope and receiver checks also
retain the original. Null receivers and overridden virtual calls therefore keep
their original behavior. A single projected square and insufficient work remain
negative controls. These are source reachability, correctness and model-cost
observations; they establish no JVM speedup and do not qualify a differently
structured legacy Barrett kernel in Bouncy Castle or BLS code.

Run the focused consumer qualification after the SDK bootstrap:

```bash
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaBarrettSourceContractTest,JavaBarrettSourceRoundTripTest,GenericModularPowerRoundTripTest,JavaModularOperationCostTest test
```
