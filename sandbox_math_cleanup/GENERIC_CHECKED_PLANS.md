# Reusable checked plans in the Java cleanup

This reference describes the generic extensions introduced with the source-pinned
Regelsuche 0.5.5-SNAPSHOT integration. The mathematical plans belong to Regelsuche;
Sandbox proves Java bindings, effects, guards and the emitted source. Library names
and hashes do not select these new transformations.

## Ordinary modular products and fixed powers

Ordinary `BigInteger.multiply(...).mod(...)` chains enter the general optimizer
through the existing Java extractor. The qualified SDK can propose shorter fixed
power chains while retaining multiple outputs. The independent modular checker,
Java source/effect proof, runtime guards and final cost gate all remain required.
No library name, private arithmetic class or source hash enables this route.

Candidate selection needs the source-relative word envelope before choosing its
frontier incumbent. The Java ranking now prepares that reference once when the
first candidate is assessed, if the SDK has not already called the source callback.
The first assessment charges both the completed preparation and source assessment;
later candidates reuse the reference. This is one additional, accounted preparation
inside the adapter, not reuse of an unexposed SDK preparation object. File budgets,
deadlines and cancellation behavior are unchanged.

For unknown operand sizes, a fused SDK `MOD_MULTIPLY` has the same Java structural
cost as its emitted `multiply` followed by `mod`: four units each, eight together.
The Java adapter normalizes the SDK's ten-unit fused-node weight to that emitted
structure. This normalization applies only to the structural Java ranking. Source-specific numeric
word costs remain unchanged, and the relative penalty for removed modular
boundaries can still only increase the candidate estimate.

Compiled consumer tests cover the original and renamed seventh-power chain,
including its retained cube output, composite moduli, signed and large inputs,
nulls, invalid moduli, overridden virtual calls, ordinary Apply and exact Undo.
The checked seven-power candidate uses four products instead of six. A fourteen-
product fifteenth-power fixture initially exhausted the ordinary search allowance;
that negative observation is preserved in the qualification evidence. The same
fixture now finds a checked candidate under the unchanged 2,000,000-unit file
budget. A 1,000-unit control keeps the original source. Large opaque `modPow`
calls remain outside this consumer qualification. These are correctness, budget
and model-cost results; no measured JVM speedup is claimed.

## Reachability of the qualified mathematical families

The family audit below was recorded against source
`d6187057d41058ffcc3994156e245424524ca775`, preserved in the
[previous receipt](lib/qualification-d6187057.json). The
[current receipt](lib/qualification.json) now selects the published Regelsuche
0.5.5 runtime from Maven Central. An SDK theorem or conditional planning API alone
does not establish a Java source adapter. The dependency update retains these
source-admission boundaries; it does not enable another mathematical family:

| Family | General optimizer / SDK | Ordinary Sandbox Analyze and Apply |
| --- | --- | --- |
| Modular fixed powers ([Regelsuche #1625](https://github.com/carstenartur/Regelsuche/pull/1625)) | General candidate generator and checked modular domain | Existing JDK operation extraction and emission, now with consistent early Java ranking; qualified here |
| Immutable public-exponent portfolios and common denominators ([Regelsuche #1616](https://github.com/carstenartur/Regelsuche/pull/1616)) | Checked specialized SDK plans | Existing source-proved immutable-value and real BigInteger/Horner adapters; quadratic coefficients and composite-unit variants need a broader source contract |
| Arbitrary table-output packing ([Regelsuche #1616](https://github.com/carstenartur/Regelsuche/pull/1616)) | Conditional packing certificate | Existing explicit, default-off packing option, two to four lanes; see below |
| Explicit binary fields of degree 2–8 ([Regelsuche #1628](https://github.com/carstenartur/Regelsuche/pull/1628)) | General optimizer and SDK operations | No general `FIELD_*` extraction/emission; existing byte-field templates and their source contracts remain a separate adapter |
| Scratch reuse ([Regelsuche #1622](https://github.com/carstenartur/Regelsuche/pull/1622)) | Conditional checked SDK API | Source-proved private loop-local int/long arrays with constant coordinates; requires the separate allocation-failure contract described below |
| Ordered scalar reductions ([Regelsuche #1624](https://github.com/carstenartur/Regelsuche/pull/1624)) | Conditional checked SDK API | One source-proved block of 1–8 independent int/long folds, including private input snapshots; the private-array allocation contract is explicit |
| Shared transport budgets ([Regelsuche #1627](https://github.com/carstenartur/Regelsuche/pull/1627)) | Core and SDK accounting fixes included | Existing compatibility calls benefit from core bounds; direct caller-budget overload wiring is a separate follow-up |
| Barrett reduction ([Regelsuche #1626](https://github.com/carstenartur/Regelsuche/pull/1626)) | Checked theorem and typed expression bounds included in this receipt | Complete private static Java kernel, two correction branches and source-derived input bounds are required before projection into ordinary modular IR; cost, source replay and runtime fallback still decide Apply |

The paired-allocation calibration API also remains separate from Eclipse analysis:
analysis does not execute arbitrary application code to choose a backend.
The SDK's newer computed byte-field packing portfolio is not the existing
four-lane arbitrary-table source adapter.

## Private primitive scratch arrays

The ordinary analysis can reuse a loop-local int/long array of 1–64 cells through
the existing `ScratchReuseSdk` search and independent verifier. The consumer
derives the complete access trace from resolved Java bindings. An array must not
escape, be aliased, captured, reassigned or observed through reference identity.
Each borrower is a straight-line counted-loop body; array coordinates must be
compile-time constants in range. The loop starts at integer zero, increments once,
and uses an unchanged local integer bound or a local array's length. Writes to its
index are rejected. Constant zero/one-iteration loops stay unchanged; dynamic
loops use a pure `bound > 1` guard and the complete original for shorter inputs.
Conditional writes, nested borrowers and unknown
coordinates remain unchanged. Other calls and accesses retain their original order,
including exceptions; only scalar values, never the scratch reference, reach them.

The kernel finds exactly which previously written cells need their initial zero
restored. A separately implemented Java checker then verifies the actual buffer,
alias, reset statements, unchanged loop controls and unchanged original body.
Whole-file combinations replay these obligations after all other edits. Ordinary
source freshness, compiler diagnostics, preview, Apply and Undo remain in force.

In **Mathematics (Sandbox)** select int and/or long, **Preserve Java behavior** and
a runtime/allocation goal. Explicitly enable **Reuse or remove proven private
temporary arrays**:

```properties
cleanup.mathematics.privateArrayStorage=true
```

This setting defaults to false and is excluded from Select All. It permits changed
allocation-failure behavior on the repeated-use path. Zero/one-iteration inputs
retain the original allocation count. It grants no assumption about ownership, stable input data,
aliasing or ordinary effects. The existing mathematical and table-packing options
do not grant this independent contract. Structural allocation savings establish no
general JVM speedup; JIT escape analysis may already remove an original allocation.
For a normally completed loop with at least two iterations, the model removes all
but one temporary allocation. A dynamic candidate adds a branch and retains its
fallback code; a throwing first iteration may save no allocation. These tradeoffs
are not a measured runtime ranking or a positive speed claim for short inputs.

The source-consumer tests compare compiled int block-buffer and independent long
word-mixing examples, including renamed bindings, reset-sensitive multiple
iterations, empty/null inputs, throwing/mutating callbacks and exact Undo. The
examples model common temporary storage patterns; they are not whole-library
Bouncy Castle measurements. Replay rejects altered resets and changed body code.

## Independent scalar accumulator lanes

The same explicit private-array option also realizes `OrderedScalarReductionSdk`
for one block of 1–8 independent int/long accumulators. Its original outer term
loop remains in exactly the original order; exchanging the singleton block axis
does not reorder any Java update. Each lane starts at zero and is updated once
per term, in lane order. Pure integer temporaries may precede the updates. Replacing
constant-index accesses by typed locals preserves overflow, shifts, repeated reads
and noncommutative updates. The finalizer may return a scalar or a fresh primitive
array of the computed values; the original accumulator reference must not escape.

An array input must be a locally created or cloned primitive int/long array. The
complete local binding-use check proves that no reference escapes, no alias exists
and no writer can modify it. Its original clone/allocation stays before the region.
The loop visits exactly indices zero through that snapshot's length minus one.
Scalar-only loops can use a stable local integer limit. Calls, field reads, hidden
writes, division/remainder, cross-lane dependencies, changed bounds and unowned
input arrays remain unsupported. Accepting the allocation contract does not waive
these source obligations.

The Java replay independently binds every original coordinate to its emitted
scalar and checks the actual zero initializers, loop and finalizer. Tests execute
integer moments over a private snapshot and unrelated order-sensitive folds with
empty, negative-count and overflow inputs, renamed bindings and exact Undo. Changed
initializers, exchanged lanes and changed update expressions fail replay.

This is a bounded source consumer, not a general loop-interchange or ownership
analysis for arbitrary code. It does not automatically qualify the different
ML-KEM/ML-DSA accumulator loops or recursive HQC workspaces. No measured speedup is
claimed for these source fixtures. The focused Maven command is:

```sh
./mvnw -f qa/math-optimization/pom.xml test \
  '-Dtest=JavaPrivateArrayReuseTest,JavaPrivateArrayScalarsTest,BouncyCastlePrivateArrayBoundaryTest,MathCleanUpOptionsTest'
```

The upstream boundary test reads the actual `GF2x.mul` and
`FastFourierTransform.computeFFTRec` methods from the retained bcprov 1.85.2 source
archive, SHA-256 `b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f`.
It checks the matching binary archive, zero Java parser errors, complete resolved
method bindings and absence of budget/cancellation exits before accepting that boundary.
GF2x passes a dynamically sized buffer and changing offsets into recursive
Karatsuba calls; FFT workspaces have dynamic dimensions and recursive/helper
consumers. Neither method receives a private-array rewrite from this consumer.
This negative boundary is part of qualification, not an HQC performance result.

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

The setting defaults to false. Selecting all ordinary cleanup preferences,
loading an older profile or enabling loop interchange alone does not grant it.
The runtime branch packs two to four outputs for at most 256 inputs and at least
4096 positions. By default it prepares lookups on every invocation, so later table
mutations are observed. Each 512-position block uses one int XOR for independent byte lanes.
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
including preparation, before choosing it for a deployment. No Regelsuche dependency
is emitted into the application.

### Explicit reuse of a prepared snapshot

The additional **Retain one immutable packing snapshot per generated helper** option
requires both settings above and defaults to false:

```properties
cleanup.mathematics.reusePackedTablePlan=true
```

Eligible private helpers receive a private static volatile reference and a private
static final holder. The snapshot contains copied coefficient prefixes, copies of
the first 256 bytes of each selected lookup row, and packed lookup entries. It retains
no caller array, input buffer or output buffer. At most one snapshot remains retained
per generated helper: up to 256 KiB of packed entries, 64 KiB of selected byte maps
and 1 KiB of coefficients (321 KiB total), plus bounded Java object/array overhead.
Every call still has its own 2 KiB scratch buffer. Rebuilding temporarily overlaps
the old and new snapshots. Parallel calls can hold or prepare further snapshots;
the retention bound describes the static cache, not all in-flight preparations.

The helper checks dimensions and exact source contents on every packed call. Equal
contents in newly allocated caller arrays reuse the same snapshot. Changes to selected
coefficients or lookup bytes cause a fresh preparation before any output write.
Unused rows and unused suffixes do not invalidate it. The outer bounds/alias guard
and complete original fallback are unchanged. Stable source arrays during each call
remain a caller requirement; inter-call mutations are supported. A volatile publication
after construction and final snapshot fields allow concurrent calls with distinct
stable sources. Scratch buffers are never shared.

The independent replay checks the entire helper, snapshot declaration and cache field
against a fixed AST, including modifiers, publication order and a bijection of resolved
variable, field, constructor and type bindings. The ordinary source proof still binds
the call arguments and original fallback. Generated Java 8 and Java 17 compile and
execute in the focused tests; the emitted application uses only JDK types.

A source selection that cannot include the helper insertion, or a host that cannot
contain it, retains per-call inline packing. The option never extends the user's
selection to insert persistent members. Analyze, Preview, ordinary Apply, Undo and
repeat analysis use the existing lifecycle.

The [source-bound qualification](../qa/math-optimization/results/prepared-packing/README.md)
separates first calls from repeated use and compares actual ordinary Apply output with
all original Backblaze implementations. Earlier SDK adapter measurements do not measure
this source transformation. A static cache can retain data for the class loader's
lifetime; deployments must weigh that opt-in retention and validation cost against reuse.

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
  '-Dtest=GenericModularPowerRoundTripTest,JavaModularOperationCostTest,JavaCandidateRankingTest,JavaFixedPower*Test,JavaRationalDenominatorTest,JavaValueReuseTest,JavaPackedTableOutputsTest,JavaPreparedTableOutputsTest,JavaByteTableAccumulationTest,MathCleanUpOptionsTest'
```

The standalone Maven suite compiles production and test code with all javac warnings
as errors and exercises Analyze, ordinary text Apply, compiled execution and Undo.
Native workbench lifecycle tests run in the existing Tycho/SWTBot gate. The
[qualification receipt](lib/qualification.json) binds the SDK source, compiler,
reproducible timestamp, seven runtime JARs and eight POMs. Historical performance
reports and Eclipse captures retain their original source and artifact identities.
The [ordinary modular-power qualification](../qa/math-optimization/results/2026-12-10-generic-modular-powers/README.md)
records the source CI, two clean artifact builds, exact cost observations and
the retained budget counterexample.
