# Reusable checked plans in the Java cleanup

This reference describes the generic extensions introduced with the source-pinned
Regelsuche 0.5.5-SNAPSHOT integration. The mathematical plans belong to Regelsuche;
Sandbox proves Java bindings, effects, guards and the emitted source. Library names
and hashes do not select these new transformations.

## Fixed public exponents

The immutable-value power adapter compares the binary chain with window widths two
through five using the SDK's independently checked cost portfolio. Multiplication,
squaring and emitted-local costs come from the source-proved operation summary.
The final Java cost gate must still show an improvement. The selected width appears
in the evidence. These weights are estimates, not measured execution times.

The existing mathematical opt-in, source proofs and runtime guards remain required.
The supported immutable classes have source-proved BigInteger components and pure
operations. Local final or effectively final exponent initializers and bounded
constant expressions are now accepted. A factory call, array access or other
eligible receiver expression can be captured with the exponent in a private
dispatcher: Java evaluates each exactly once, in its original left-to-right order.
The dispatcher checks the runtime premise and retains the original invocation as
fallback. Independent replay checks the arguments, bindings, guard and both calls.

Call discovery shares the mandatory bound-source traversal. Additional captured-call
attempts share one reserved portion of the remaining analysis work, including failed
attempts, and keep the parent cancellation signal and deadline. This leaves work for
the other adapters without increasing the configured file budget.

Tests include renamed classes and operations, foreign class initialization, receiver
side effects, nulls and exceptions, exact Undo and rejection of altered output.
The existing real and renamed Bouncy Castle 1.85.2 archive fixtures remain separate
regressions. A limb-array arithmetic backend without a source proof stays unchanged;
this integration does not qualify the current Bouncy Castle Montgomery backend.

## Common polynomial denominators

The existing Horner adapter already discovered denominators `A = H²` and `B = H³`.
It now consumes the shared SDK's budgeted, source-bound execution certificate.
Inference, exact identity checks and plan verification share the remaining work
allowance. At runtime one inverse of `H(x)` supplies both reciprocal denominators.
The SDK can also evaluate such certificates over quadratic coefficient pairs and
composite moduli when the common value is a unit. The ordinary Java adapter retains
its supported real BigInteger/Horner source fragment.

The Java replay binds the original prefix, numerator computations, inverse powers,
output assignments, return and unchanged fallback. Checking the polynomial identity
alone is insufficient to approve generated Java. Tests use an unrelated monic base
of degree five, differing runtime moduli and noninvertible values, and reject
mutations in individual output statements.

## Repeated immutable expressions

Whitespace and comments no longer prevent discovery of repeated value expressions.
The grouping uses the parsed expression form; each occurrence still requires its
own matching bindings and source/effect proof. This does not broaden the admitted
mutable-state or runtime contract. The original source remains on the fallback path.

## Optional packed table outputs

In **Mathematics (Sandbox)** select byte and int, **Preserve Java behavior** and
**Lower estimated runtime**. Enable the existing private-helper byte-table option
only when inputs, coefficients and lookup arrays remain stable during the call and
the output matrix and rows are exclusively owned. The separate **Pack up to four
table outputs using temporary lookup arrays** option enables this candidate:

```properties
cleanup.mathematics.tableLoopInterchange=true
cleanup.mathematics.packedTableOutputs=true
```

The new setting defaults to false. Selecting all ordinary cleanup preferences,
loading an older profile or enabling loop interchange alone does not grant it.
The runtime branch packs two to four outputs for at most 256 inputs and at least
4096 positions. It prepares lookups on every invocation, so later table mutations
are observed. Each 512-position block uses one int XOR for independent byte lanes.
Other valid shapes use the existing contiguous kernel. Failed bounds or alias checks
take the complete original loop, retaining its partial writes and exceptions.

The source fragment extends the existing loop-interchange adapter to include an
already contiguous input/output/position schedule when packing is explicitly chosen.
It preserves lookup orientation. The SDK's packing identity covers arbitrary byte tables and all
eight valid reduction descriptions. It requires no finite-field or linearity proof.
Sandbox separately replays all generated masks, shifts, bounds, accesses and helper
arguments against that source-bound certificate.

Temporary entries occupy at most 256 KiB plus a 2 KiB block, with additional Java
array headers and references. The explicit setting permits these allocations and
their resource-failure behavior. The 4096-position threshold is a conservative
selection policy, not a measured universal crossover. Measure complete calls,
including preparation, before choosing it for a deployment. No persistent cache
or Regelsuche dependency is emitted into the application.

## Cost selection and qualification

Regelsuche also exposes a bounded, generic paired-allocation selection API for
already verified alternatives. Its existing bilinear entry point delegates to the
same five-pair decision rule. This is a separate backend calibration interface;
the Eclipse analysis does not execute arbitrary application code to measure it.
Correctness, source support, model cost and actual performance remain distinct.

Reproduce the production-source adapter checks with the qualified Java 25 toolchain:

```sh
./mvnw -f qa/regelsuche-sdk-bootstrap/pom.xml compile exec:java
./mvnw -f qa/math-optimization/pom.xml test \
  '-Dtest=JavaFixedPower*Test,JavaRationalDenominatorTest,JavaValueReuseTest,JavaPackedTableOutputsTest,JavaByteTableAccumulationTest,MathCleanUpOptionsTest'
```

The standalone Maven suite compiles production and test code with all javac warnings
as errors and exercises Analyze, ordinary text Apply, compiled execution and Undo.
Native workbench lifecycle tests run in the existing Tycho/SWTBot gate. The
[qualification receipt](lib/qualification.json) binds the SDK source, compiler,
reproducible timestamp, seven runtime JARs and eight POMs. Historical performance
reports and Eclipse captures retain their original source and artifact identities.
