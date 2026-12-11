# Complete generated-Java calls: measured evidence and claim ledger

**The qualified Java 25 run completed, but none of the three complete-call timing
comparisons resolves a speedup.** All three 99.9% interval comparisons are
`INCONCLUSIVE`; the pairing point estimate is 16.88% slower after generation.
The exact emitted/compiled variants and runtime byte inventories are retained.
The earlier large HQC/BLS percentages remain unverified, as detailed below.

## Question and frozen comparison

Does the ordinary Sandbox source optimizer produce faster complete calls than the
same unmodified Bouncy Castle source on the qualified Java 25 runtime? Mathematical
operation counts, isolated arithmetic kernels and the optimizer's own search cost
are separate quantities. None substitutes for this comparison.

The existing `bc-bls-benchmark` profile supplies the experimental design. It compares
the five whole BC 1.85.2 classes produced by `ProjectMathScan` and ordinary Apply with
their byte-checked originals. The checked SDK, emitted guards, unchanged fallback,
profile, source dependencies and Java runtime are recorded in the source receipt.
An unchanged class remains an explicit member of the compiled cohort. The complete
test source preserves its analysis limits; the experiment does not increase them.

This experiment starts from Sandbox `ef84b9130b87ce64cc27ec475cf04edf4bdae879`.
It keeps the existing source-built SDK at Regelsuche
`1f20f6f75e0bd3d68535d8d67009592c9becaa14` (SDK jar SHA-256
`29934f7a072528474923eb1fec94c6b839e19c8cf6102ae4e5d4d7cffff19eb7`).
The measurement checkout adds only benchmark provenance and documentation. New
consumer adapters or a later SDK pin require their own qualification; these
observations cannot be relabelled as measurements of those implementations.

The three workloads are G2 hashing plus compressed encoding for 32-byte and 256-byte
messages, and pairing plus serialization of all twelve field components. Both arms
use the same sixteen deterministic inputs, classloader arrangement and compilation
options. Setup checks complete output equality and that the actual call paths load
the compiled cohort. The timing body contains every emitted guard and fallback.
Compilation, candidate search and fixture verification are outside the timed body.

Keep the existing JMH settings: two fresh forks per arm/workload, one thread, three
500 ms warmup iterations and five 500 ms measurement iterations. Retain all six
rows, all sixty primary samples, GC data, failures and the original order. Do not
collect additional forks to turn a negative or inconclusive result into a positive
one. The existing report reconstructs means and 99.9% intervals and classifies an
overlap as `INCONCLUSIVE`. A local direction is not a universal performance claim.

New managed runs additionally retain the exact compiled source/class artifacts and
before/after runtime hashes in twelve per-fork receipts. The reporter requires their
complete inventory, distinct process identities, both retained compiled variants
and common compiled/runtime identity, classpath order and JVM arguments. Missing or
failed forks do not become a successful evidence cohort. The original
source-identity, compiler, result-equality, parameter and statistical gates remain
mandatory.

GC allocation data include harness/JVM work and final-trial validation outside the
primary timing body. They do not isolate allocation changes of the generated call.
An allocation claim requires a separate direct caller-thread experiment with all
validation outside its counter windows. This protocol makes no HQC allocation claim.

## Reproduction and retained evidence

Use the source-qualified Java 25 toolchain and the repository's existing Maven SDK
bootstrap. Run the existing focused contract tests and the normal Maven profile:

```sh
./mvnw -f qa/regelsuche-sdk-bootstrap/pom.xml compile exec:java
./mvnw -f qa/math-optimization/pom.xml clean verify -Pbc-bls-benchmark \
  -Dtest=BlsSourceCohortTest,BenchmarkRuntimeEvidenceTest
```

Keep the complete `target/bc-bls` fixture, `target/bc-bls-jmh.json`,
`target/bc-bls-jmh.json.runtime`, `target/bc-bls-performance.json`, compiler/test
reports and command log together before another clean build. Record the exact
checkout, SDK receipt and host observation with them. A focused experiment does
not replace the full standalone suite, native Eclipse gates or release gates.

Source preparation and timing must use the same frozen checkout, installed SDK and
runtime. Stop deliberate parallel builds before timing. A failed source preparation
does not permit timings on old generated sources under the new source identity.
Historical data remain tied to their original receipts.

## Previous claims and their evidence status

| Claim | Recoverable evidence and permissible conclusion |
| --- | --- |
| HQC encapsulation allocated 37.09–62.82% less; decapsulation 38.52–65.45% less | The corresponding source-bound raw measurement archive has not been recovered. Regelsuche's checked scratch-initialization relation alone proves no JVM or complete-KEM allocation result. These percentages are unverified and are not release claims. |
| A BLS norm-root experiment used 87.85% less time and allocated 96.87% less | The corresponding source-bound raw measurement archive has not been recovered. The percentage is not established by the current ordinary-Apply qualification and is not a complete hash/signature result. It is not a release claim. |
| The earlier G2 observer allocated 4.77% less per hash and 3.76% less per signature | The [archived measured comparison](../2026-11-28-field-observer/README.md) supports this against the previous exact-coordinate rewrite. Against unmodified BC, the intervals include unchanged allocation. Its timing intervals do not resolve a speedup. |
| Ordinary modular powers use fewer operations | [The 10 December qualification](../2026-12-10-generic-modular-powers/README.md) establishes emitted products, model costs, correctness and budgets. It does not claim measured JVM acceleration. |
| The #2066 JMH advisory proves that the new matcher is slower | [The retained PR record](https://github.com/carstenartur/sandbox/pull/2066) reports slower cross-run observations on unchanged timed paths that do not execute the matcher. The cause remains unresolved; neither a matcher regression nor host noise is established. |

The scientific record must state the comparison base and measured scope for every
percentage. Recovered older evidence would qualify its original source and runtime;
it would still need a separate comparison to establish today's automatic consumer.

## Execution record

The unmodified source-cohort baseline first failed during preparation at
`BLS12_381Pairing.java` after 5,024 ms
against its unchanged five-second analysis limit while other builds were active.
That failure is retained. One fresh repetition after deliberate parallel builds
stopped completed all fifteen existing source-cohort tests: five complete classes,
nine accepted regions and zero parse errors, failures or skips. Its source, inputs,
analysis budgets and test assertions were unchanged. This observation does not
identify the cause of the earlier timeout. Both logs remain part of the execution
record. All thirteen compiled-artifact controls and two existing full-call report
tests passed after the independent review changes, with strict Java 25
production/test compilation (15 tests, no failures, errors or skips).

The harness was then frozen at commit
`b7647b1bfd4d9a789c828d02cc1f6e87a48e150c`, tree
`7b9150664750c467cb6542abcf3d2deade0776c4`. An offline invocation stopped before
compilation because the existing Maven clean plugin was absent from the isolated
cache. Its first online retry also stopped before compilation: the execution
environment had assigned a new proxy port. A separate wrapper supplied that
current port with the same Maven, Java, repository and JVM arguments. Both failures
are retained; neither produced a measurement. No dependency version changed.

The final `clean verify -Pbc-bls-benchmark -Dtest=BlsSourceCohortTest` completed
successfully in 2 minutes 52 seconds on 11 December 2026 at 18:13:03 Europe/Berlin.
All fifteen source-cohort tests passed without failures, errors or skips. A separate
fresh export then completed with five classes, nine accepted regions and zero parse
errors before JMH started. All six timing rows, twelve fresh forks and sixty primary
samples completed. The report accepted twelve distinct completed runtime receipts,
24 source/class files per fork and 706 runtime hash entries. Seven SDK jars and
eight POMs still match the pinned qualification. The working tree stayed clean at
the frozen commit. The existing JMH `sun.misc.Unsafe` deprecation warning remains
visible in the log.

## Complete-call measurements

Means and intervals below are milliseconds per complete call, converted from the
retained microsecond measurements. Intervals use the existing JMH 99.9% rule.
The percentage is a point estimate of `(generated/original - 1) * 100`.

| Complete call | Original mean [99.9% interval], ms | Generated mean [99.9% interval], ms | Point change | Decision |
| --- | ---: | ---: | ---: | --- |
| G2 hash and compressed encoding, 32-byte input | 34.389 [28.990, 39.788] | 33.846 [31.468, 36.225] | −1.58% | `INCONCLUSIVE` |
| G2 hash and compressed encoding, 256-byte input | 35.292 [30.583, 40.000] | 35.412 [31.793, 39.030] | +0.34% | `INCONCLUSIVE` |
| Pairing and serialization | 22.376 [16.287, 28.466] | 26.153 [24.507, 27.800] | +16.88% | `INCONCLUSIVE` |

The unfavorable pairing point estimate is part of the result. Its interval still
overlaps the original's interval under the unchanged decision rule. No samples
were removed and no additional timing forks were collected. This one ordered local
run (generated rows before original rows) neither establishes a resolved regression
nor demonstrates a performance improvement. The runtime receipts bind byte identity;
they do not control physical host load or execution order effects. No candidate
allocation improvement follows from the GC observations.

## Evidence archive

[measurement-summary.json](measurement-summary.json) gives the complete numerical
summary, sample inventory, source identities and primary hashes.
[evidence.tar.gz](evidence.tar.gz), bound by [sha256.txt](sha256.txt), contains:

- The complete ordinary-Apply source fixture and its proof, source-dependency,
  diagnostic, input, profile and qualification receipts.
- All six raw JMH rows, the complete checked report, twelve before/after runtime
  receipts, and every actually compiled original/generated source and class file.
- The built qualification jar, SDK qualification plus verified hashes of all seven
  jars and eight POMs, Maven command/runtime details, host observations and full log.
- Earlier baseline failures, successful focus/source tests and Surefire reports;
  the two infrastructure failures remain separate from the successful timing run.
- A Git bundle containing the frozen measurement commit and requiring only the
  published `ef84b913…` base; `FILES.sha256` binds every other archived file.

The archive retains original absolute paths and raw bytes. A new measurement needs
its own fresh source/fixture/runtime identity; moving these files or publishing a
later documentation commit does not turn them into measurements of another source
checkout. Exact source restoration is possible with the retained Git bundle. The
frozen measurement source precedes this results-only documentation update.
