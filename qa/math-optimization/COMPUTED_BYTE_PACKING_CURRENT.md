# Computed byte-field packing on current HQC

The production cleanup now recognizes source-computed byte-field products in
three schedules: contiguous byte stores, byte stores carrying the preceding
original byte, and an XOR syndrome matrix. It qualifies the scalar arithmetic
from its complete primitive operation graph, rather than admitting it by a
library or method name. All 65,536 byte pairs are checked against an independent
polynomial oracle. A dominance check establishes that arbitrary `int` operands
depend only on their low eight bits.

Regelsuche independently verifies the eight-lane projection and reduced scalar
multiples. Sandbox reads back the emitted arithmetic. It can reuse any accessible
static source method with the same checked projection; the current HQC fixture
therefore calls `GF256AES.mulFx8` instead of adding a duplicate helper. A changed
shift, mask, reduction or source effect prevents that reuse. If no such method
qualifies, Sandbox emits and checks its own computed helper.

## Explicit profile

```properties
cleanup.mathematics=true
cleanup.mathematics.numericKinds=BYTE,INT,LONG
cleanup.mathematics.safetyProfile=PRESERVE_JAVA
cleanup.mathematics.goal=LOWER_ESTIMATED_RUNTIME
cleanup.mathematics.computedBytePacking=true
cleanup.mathematics.workBudget=40000000
cleanup.mathematics.maxStates=20000
cleanup.mathematics.timeoutSeconds=30
```

`computedBytePacking` defaults to false. It is independent of the existing
two-to-four-output lookup-table profile. It explicitly requires stable input and
coefficient arrays and exclusive access to outputs throughout the call. The
source checker separately proves the local dependence structure. It verifies
array bounds and guards all possible output/coefficient aliases at runtime.
This concurrency contract does not waive any single-thread correctness check.

The encoder preloads each block's original bytes before writing and carries the
last original byte into the next block. The syndrome reduction preserves high
bits in existing `int` outputs. Original tails and invalid-input fallbacks retain
the original exception and partial-write behavior. The fast paths allocate no
arrays. Their arithmetic does not index a table or branch on an operand; Java
source inspection does not prove a particular machine's timing behavior.

## Reproduce the actual-source qualification

```sh
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaComputedBytePackingTest,BouncyCastleComputedPackingCurrentTest \
  -Dsandbox.math.bc.computedPacking.current=true test
```

An optional `-Dsandbox.math.bc.sourceMirror=/path/to/bc-java` reuses Git objects
after checking the upstream origin and advertised revision. The isolated checkout
is pinned to `156bb51e412b7a2d087282b0fd53c2122a2653ef`. The gate runs ordinary
Analyze/Apply/Undo on that revision's `ReedSolomon.java`; all three target loops
must be recognized. It compiles both complete source cohorts for Java 8.

The gate checks all 65,536 packed scalar/value combinations, independent encoder
and syndrome oracles at the current 30/32/58 parity sizes and shorter lane tails,
and complete key generation, encapsulation, decapsulation and invalid-ciphertext
behavior for all three HQC strengths. The generic unit tests cover high `int`
bits, signed bytes, null and short arrays, output aliases, recurrence tails,
renamed kernels, changed source, malformed projected kernels and explicit consent.
No consumer Java is executed during source analysis; the comparison harness runs
only during qualification.

## Complete-consumer benchmark

After the source gate, run the common `HqcWorkspaceBenchmark` with
`cohort=qa/math-optimization/target/current-computed-packing`,
`variant=baseline,optimized` and `strength=128,192,256`. It performs complete
encapsulation and decapsulation after deterministic key setup, using independent
class loaders for the baseline and generated cohorts. Use three JVM forks,
three one-second warmups, five one-second measurements and GC allocation profiling.
The baseline here retains the original GF2x allocation behavior; it contains no
scratch-workspace candidate from a different experiment.

The [dated results](results/2026-12-10-binary-fields/README.md) identify the exact
source and JVM and retain the raw JMH JSON. A lane proof is a correctness result;
full-call measurements determine whether accepting a candidate is worthwhile.
