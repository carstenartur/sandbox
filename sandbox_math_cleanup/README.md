# Mathematics cleanup source adapter

For maintainers of numerical Java code and authors evaluating verified optimization,
this adapter makes a bounded calculation available to Regelsuche, checks the
emitted Java, and offers a source diff for review. You can work in Eclipse or
inspect source archives with the headless qualification tools.

Sandbox supplies Java types, bindings, evaluation order and source edits.
[Regelsuche](https://github.com/carstenartur/Regelsuche) owns mathematical
candidates, search and independent arithmetic proof.

The [generic checked-plan reference](GENERIC_CHECKED_PLANS.md) describes fixed-power
portfolios, shared denominator inverses, formatting-independent value reuse and
optional packed table outputs, with their source contracts and reproduction commands.

## A source-backed example

The frozen Bouncy Castle 1.85.2 `BLS12_381Serialization` source supplies this
[recorded calculation review](SOURCE_BACKED_REWRITES.md#archive-scanner-and-review-export):

```java
// Before
BigInteger ySquared = x.multiply(x).mod(P).multiply(x).mod(P)
    .add(BigInteger.valueOf(4)).mod(P);

// Calculation review
BigInteger ySquared = x.multiply(x).multiply(x)
    .add(BigInteger.valueOf(4)).mod(P);
```

The adapter resolves the source-defined modulus through
`P -> Fp2Element.P -> BLS12_381G1.Q` and checks the required source facts.
Regelsuche verifies the arithmetic replacement; the adapter does not recognize
the project or formula by name. The [source-context regression](../sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/BouncyCastleSourceContextTest.java)
checks the exact rewrite, compilation of the resulting class, Apply/Undo and
rejection after a referenced source changes. It also checks that the available
definitions alone do not enable mathematical mode.

This example requires **explicit mathematical opt-in**. The excerpt shows the
calculation review; normal Apply retains the generated mathematical-contract
documentation, including the possible change to result reference identity.
The separate `review-only/` export is a manual review artifact. A verified
replacement and a lower estimated cost are not evidence of an actual runtime
speedup or cryptographic constant-time behavior.

## Try it and inspect the evidence

- **In Eclipse:** edit a cleanup profile under **Java → Code Style → Clean Up → Mathematics (Sandbox)**, choose the numeric types, safety profile, goal and budget, then run **Source → Clean Up** and inspect the ordinary file diff. Selection Quick Assist starts a background analysis; invoke it again after completion to obtain the proposal. See [configuration and preview](../sandbox_math_cleanup_help/html/cleanup.html#configure) and the [actual source/preview gallery](../sandbox_math_cleanup_help/html/examples.html).
- **From the command line:** use Java 25 and run the existing Maven qualification from the repository root:

  ```sh
  mvn -f qa/math-optimization/pom.xml clean verify -Pbc-corpus
  ```

  The [headless guide](../qa/math-optimization/README.md) explains the pinned inputs, strict/mathematical profiles, reports and original/generated source outputs. It also documents the separate complete-call benchmark profile and how to interpret inconclusive results.

## Semantics and current limits

The cleanup is disabled by default and initially selects BigInteger only.
Select primitive integral types to analyze those calculations; all declared and
promoted numeric kinds must be enabled. Strict Java behavior remains distinct
from the separate mathematical checkbox, which can permit changed integer
overflow behavior and BigInteger result identity. **Select All does not grant
that consent.** Review the [safety profiles](../sandbox_math_cleanup_help/html/cleanup.html#safety)
and generated contracts before accepting a change.

### Explicit tail conversion and optional style conversion

The independent **Convert verified tail recursion (accept changed stack behavior)**
checkbox defaults to false. It admits a source-proved static primitive countdown
and records `ALLOW_FRAME_ELISION` in the method Javadoc: removing recursive frames
can change stack observation and `StackOverflowError`. Select All, selection Quick
Assist and save actions do not grant this consent. Mathematical mode can retain
the verified ordinary loop; existing finite-series/affine acceleration additionally
requires Preserve Java, mathematical mode off and Lower estimated runtime.

The separate Functional Converter option also defaults to false. Whole-file
coordination uses one private source, shared work/deadline and one native
Preview/Apply/Undo; transferred tail bodies and verified numerical fallbacks are
protected. Source or profile drift invalidates the prepared change. See
[tail contracts and boundaries](TAIL_RECURSION.md) and the
[native configuration guide](../sandbox_math_cleanup_help/html/cleanup.html#tail-recursion).
The build embeds the exact Regelsuche source SDK pinned by the
[SDK provenance and setup instructions](lib/README.md). The new quadratic-root
API is not part of the older Maven Central 0.5.3 release.

### Guarded roots in quadratic extensions

With Preserve Java behavior, BigInteger and Lower estimated runtime selected,
ordinary analysis can extract a bounded scalar root program with a retry branch
and two ordered coordinates. It asks the Regelsuche core to derive shared powers
and search the signed coordinate choices. The input is the original source;
there is no supplied optimized body or class-name recognition.

The source contract requires a proved prime `p ≡ 3 (mod 4)`, canonical nonreal
inputs and the norm relation. The generated fast path checks the runtime
conditions and retains the original source as fallback. A checked quadratic
character operation preserves the exact original pair, including direct
package-level observations. The existing real/zero path stays outside the
changed region. The proof also binds constants, resolved source dependencies,
the coordinate sink's value-only use and the actual emitted statements.

At a direct static call in the same type, the analyzer can also specialize the
caller's local declaration or constant-index array store. It must end the method
or precede one final direct return. That return may be bare, return null for a
reference result, or return an explicitly typed local, method parameter, or
literal of exactly the declared return type. This preserves helpful exception messages that identify
locals by their bytecode slots. Three stable local arguments feed a new private
method. A null result routes control to the original invocation in the caller.
The original scalar method keeps its body.
Each scalar root receives at most one call-specific specialization. Further
eligible callers keep their original calls. Repeated analysis binds the generated
helper and compares its decoded program with the SDK result before reserving
the root again.
A source constructor and statically bound forwarding returns can establish
exact BigInteger class and nonnegativity. A remainder with an exact receiver
and the same observed modulus establishes a numeric range. The remaining
checks guard the proven schedule, including its Jacobi sign correction.

A dominant equality between the squared norm root and the sum of squared
coordinates discharges the norm check on its unchanged true path. Conditional
updates on the false path retain the norm check. The analyzer binds the flag,
all three local values, the modulus field, the fresh result factory and the
direct fallback. It replays the generated method and source facts on the combined
AST. A synchronized scalar method or an effectful address or argument excludes
this call-specific rewrite.

A source-proved parity normalization of a fresh `BigInteger[]` pair permits
both candidate arms to omit character correction while preserving the final value,
original root and direct fallback. The [scalar observation specification](../docs/superpowers/specs/2026-11-27-normalized-scalar-observation-design.md)
defines the admitted source, scoped temporary, effects and independent Apply proof.

This contract preserves coordinate values, exception types and messages, and
relevant ordered effects. It does not preserve diagnostic source locations,
bytecode positions, or debugger/profiler metadata. An unchanged caller that
inspects an exception's stack-trace line numbers can therefore observe the
rewritten source layout. An exception stack trace on the specialized path can
identify the generated private method. A coordinate sink or one of its source helpers that
uses stack inspection or other calling-context observations is rejected.

The [source qualification](../qa/math-optimization/README.md#guarded-quadratic-root-qualification)
starts from the pinned original Bouncy Castle method and also exercises renamed
sources and other primes. Its larger explicit work and state budget covers
prime evidence, search and independent source replay; the default small budget
can decline this larger proof. An unsupported program, observable reference
identity, stale dependency or exhausted budget yields no replacement.

### Verified whole-task rewrites

Under `PRESERVE_JAVA`, ordinary cleanup can rewrite bounded straight-line primitive
integral tasks by changing total (non-throwing) right-hand sides in place. Reads,
helper calls, intermediate assignments and stores retain their order, including
on failure. Generated Java must compile, yield the same ordered source events
when re-extracted, and pass an independent arithmetic proof. The scanner's
[optional `--tasks` mode](../qa/math-optimization/README.md) separately exports
inspection summaries with `editable: false`; exporting a task does not mean that
the cleanup can rewrite it.

For a concrete strict-Java example, the [whole-task regression](../sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/JavaTaskOptimizationTest.java)
checks that `(high << 32) + low` becomes `v` after `high = v >>> 32` and
`low = v & 0xffffffffL`, while the intervening array stores remain in place.
It compares compiled original/generated behavior for extreme values, null/short
arrays and aliasing, checks exception-visible local state, and requires exact Undo.

Tasks can summarize straight-line static primitive helpers from project source,
including nonprivate helpers and helpers in other files. Calls and class
initialization remain in place; changing a source dependency invalidates the
prepared patch. The [source-helper regression](../sandbox_math_cleanup_test/src/org/sandbox/jdt/internal/corext/fix/math/SourceMethodSummaryTest.java)
covers these retained calls, initialization failure and stale-source rejection.

Whole-task rewriting stays within a straight-line task; it does not combine
control-flow paths or summarize uncertain dispatch and mutable helper state.
Loop bodies can supply separate straight-line tasks. The separately admitted
counted-loop pass recognizes bounded invariant arithmetic with its own scheduling
evidence; see the [Java context reference](JAVA_CONTEXTS.md). Configurable SymPy
selection and full Nat256-addition optimization remain outside the supported fragment.

## Current implementation and qualification

The packaged dependency is
`io.github.carstenartur:regelsuche-optimization-sdk:0.5.4` from Maven Central.
The [qualification receipt](lib/qualification.json) records the source revision
and SHA-256 digests of the runtime JARs and POMs. The dated qualification
checkpoints below retain their original dependency versions and evidence.
Other Regelsuche capabilities, including Hall/Hunter certificates,
Bernstein/Gram positivity and Montgomery planning, still require their own
Java-source integration and consumer qualification. Their presence in the
Regelsuche core does not add a Sandbox cleanup automatically.

The [16 November archive scan](../qa/math-optimization/PRACTICAL_REVIEW.md#bouncy-castle-1852-archive-scan-on-16-november-2026)
records **126 strict** and **134 mathematical** regions at Sandbox `ea460537`.
The **146/147** counts below belong to the separately pinned 31 October
qualification. These runs use different source/SDK checkpoints; subtracting
their totals is not a controlled regression or improvement measurement.
Compare accepted source spans, exact dependencies and profiles before making
such a claim. The historical evidence remains attached to each dated report.

### Qualification at the 31 October checkpoint

The [2026-10-31 qualification](../docs/superpowers/plans/2026-10-31-java-mathematics-context-qualification.md)
records the exact local code revision, SDK, matched corpus inputs and integration
boundaries. The [Java context reference](JAVA_CONTEXTS.md) describes delivered
lambda/branch/predicate edits, exact instance/reference summaries, primitive map
fusion, counted-loop motion and ordered nested/object/boxed reads. Each fragment
has its own admission rules; expression-only edits cannot introduce captures and
loop-moved expressions exclude reads, calls and unboxing.

Matched Bouncy Castle 1.85.2 scans accepted **146 strict-Java regions** and
**147 mathematical-opt-in regions**, retaining all 120/129 baseline spans.
Both parsed 3,126 files with the same ten parse-error files. SWT 3.135.0
`ImageData` remained at zero accepted regions. The frozen mathematics suite
recorded 714 tests, zero failures/errors and one existing optional skip; native
core/math/test/help/feature packaging and SpotBugs passed. Native tests were
compiled, not executed in a workbench. Repository policy passed 12 tests at
documentation checkpoint `13638a03`. These are the dated report's results for
its exact sources, SDK and profiles, not a new test run or measured runtime
speedups. The implementation is now integrated through
[PR #1772](https://github.com/carstenartur/sandbox/pull/1772); consult its checks
for remote integration results. Native Eclipse/UI and distribution qualification
remain separate from the headless corpus evidence.

The [2026-10-30 qualification](../docs/superpowers/plans/2026-10-30-math-optimization-qualification.md)
records the preceding 120/129 baseline and 568-test consumer run. That earlier
increase from 117/126 was not a strict superset of accepted source spans: it
changed Hawk spans under fully accounted work budgets. Retaining the 120/129
baseline in the latest comparison does not establish retention of every older span.

Regelsuche owns arithmetic search and independent numerical proof. Sandbox owns
Java source effects and separately replayed scheduling evidence. The
[architecture](ARCHITECTURE.md#complete-computation-tasks-and-cas-ownership)
describes this split and the future configurable CAS boundary.

## BigInteger magnitude and modular regions

An effectively final `BigInteger` created before a region by `BigInteger(byte[])`
or `BigInteger(int, byte[])` has a magnitude bound of eight times the captured
array length. The adapter proves that length only for direct byte-array
allocations or effectively final local references to them, up to 512 bytes.
Constant dimensions use the existing binding-origin checks. Content mutation
does not change the length; reassigned references, fields, unproved dimensions,
other constructor overloads and anonymous subclasses retain receiver guards.
The allocation, contents and constructor stay in their original source position.
A magnitude bound supplies no sign or modulus-positivity premise.

In mathematical mode, a failed combined BigInteger request can retry strictly
smaller source statements within the shared file budget. Initial-validation
preparation failures debit the SDK's reported safe work bound, including earlier
trace work. Unknown unsupported outcomes reserve their allocation and any bounded
unreported preparation. Completed search-limit outcomes debit reported work only
when the SDK certifies complete accounting; partial stops reserve the allocation
or reported overshoot, whichever is greater. Regelsuche owns modular candidates and independent arithmetic proof.
The adapter still verifies emitted Java and requires an estimated runtime saving
after all receiver checks and fallback costs.

Explanation accounting includes independent verification, derivation replay and
presentation within the remaining work allowance. Completed preparation remains
charged if a later phase fails.

## Computations across source helper calls

The expression-region expansion path can expand private static helpers in the same declaring type and exact-dispatch primitive instance helpers with implicit/explicit unqualified `this`. Private/final methods or final declaring classes establish the bounded instance dispatch contract. This path has narrower source limits than the [helper summaries used by whole tasks](#verified-whole-task-rewrites); see [the context reference](JAVA_CONTEXTS.md) for retained local receivers and primitive method references. Supported helper bodies contain integral parameters/locals (`byte`, `short`, `char`, `int`, `long`), straight-line initialized local declarations and assignments, and a final value return. With explicit mathematical opt-in, parameters, locals and the returned value can also be `BigInteger`. Nested and overloaded calls use JDT bindings and isolated value frames. No helper name, class name, formula or requested mathematical target selects applicability: the existing Regelsuche SDK searches the resulting original typed graph.

Every argument is translated before the callee body, including unused arguments. Dead callee operations remain in the original evaluation trace. Parameter conversions, compound-assignment narrowing and return conversions use the same decoder as ordinary source statements. Helper definitions and their comments remain unchanged when only the caller is selected. Purely unfolding a method is not itself a measured performance improvement.

BigInteger helper arguments acquire their guards and assumptions in the caller's
scope before the helper frame is entered. Parameter and local names inside the
helper only refer to these already translated values. The bound JDK constants
`BigInteger.ZERO`, `ONE`, `TWO` and `TEN` are supported inside helpers. A failed
guard executes the original caller region, including its original helper calls;
null inputs, subclass dispatch and values outside the guarded magnitude retain
that path. Accepted mathematical replacements may change result reference
identity, as documented by the existing explicit opt-in contract.

For example, a private static helper returning `value.modPow(BigInteger.TWO,
modulus)` can contribute its original modular-power graph to the caller's search.
Regelsuche can then propose a verified modular multiplication. Algebraic
cancellations can also cross a helper boundary. The runtime goal still charges
for guards and rejects proposals without a predicted benefit.

This expansion path rejects state/field access other than the listed JDK constants, synchronization, native or uncertain dispatch, removable helpers from other declaring classes, recursive cycles, unsupported control flow and unsupported numeric helper expressions. Source expansion is bounded to 16 nested frames, 64 statements per helper and 256 expanded statements per source region, in addition to the existing expression-depth bound. These are Java translation limits, not a catalog of mathematical problems. Deliberately authored computed constants inside helpers are protected by the same source policy; calls cannot reopen constant-folding-only demos.

Each numeric kind used by helper parameters and calculations must be selected.
A helper taking an `int` exponent therefore requires `INT` as well as
`BIG_INTEGER`. The existing restriction on dynamic `BigInteger.valueOf` primitive
precomputation remains in place.

The original Bouncy Castle constructor's general loop/method/object contracts are not inferred by this helper adapter. Its removed dedicated recognizer remains removed. Floating-point helper bodies, arbitrary loops and external library contracts require additional general semantic support.

The [historical 2026-10-11 helper qualification](../qa/math-optimization/results/2026-10-11-biginteger-helpers/README.md)
records that increment's effect: two additional regions reached analysis, while
accepted replacements remained 104 in strict mode and 114 in mathematical mode.
These are historical counts; use the current qualification above for this branch.

## Shared integral domain analysis

The mathematical opt-in delegates affine input-range analysis to the pinned
Regelsuche SDK. The Java adapter passes its cancellation token and renders the
separately verified original/candidate intervals in the existing local-range
Javadoc contract. Unsupported nonlinear, bitwise, multi-input and inexact forms
remain outside this range analysis; no caller premise is inferred from it.

The pinned SDK also admits existing algebra rules whose premises follow from
established typed facts, and bounded literal `BigInteger.shiftLeft(int)` terms in
modular search. Java kinds, promotions, source trace and overflow policy remain
explicit. Both capabilities are generic SDK features, not Java-source-name rules.

## Practical review and established source guards

The headless JSON report exposes an additive `reviewCandidates` list, keeping
advisory benefit/diff/guard assessments separate from verified edits. Complete
binding-checked guards in enclosing true branches can remove duplicate receiver
checks without changing the numerical premises or explicit opt-in boundaries.
See [practical review and repeatable BC/SWT profiles](../qa/math-optimization/PRACTICAL_REVIEW.md)
for the supported fragment, remaining limits and exact archive-run commands.

### Explicit runtime contract for immutable-value reuse

Repeated immutable-value computations require the
`cleanup.mathematics.valueRuntime` option. Its default is `UNSPECIFIED`, which
leaves these computations unchanged. Neither the Java source level nor the
running JVM's version/vendor properties opt a project in.

`AUDITED_OPENJDK_25_0_5_8` explicitly declares that the transformed application will
run with the audited OpenJDK 25.0.5+8 scalar implementation. Analysis and Apply
check a SHA-256 commitment to the eight `java.math` implementation classes used
by its BigInteger arithmetic. The commitment is
`44c22b522dd865f70f0d14fea62ed1ebcaa472813a24447ab2cd4fe974d7d8c7`;
the audited distribution's source archive SHA-256 is
`bea1aec240aae5f19304cc95115ec7289ed39ae90b2ca59a7334c3ca40d23019`.
The deployment requirement remains explicit after Apply: generated application
code performs no class-resource reads, hashing, reflection or runtime discovery.
The enclosing method's Javadoc retains the deployment requirement and describes
the first evaluation, detached components, and original fallback.
A different runtime must be requalified before using those transformed sources.
This is a narrow implementation contract, not a general BigInteger API guarantee
or a promise about every Java 25 runtime.

The admitted exact scalar operations are add, subtract, multiply, mod, modInverse,
negate, abs, shifts, valueOf(long), and the inspected primitive comparison/query
methods. On the audited implementation their scalar results originate from an
operand, a source static, a fresh allocation, or the finite cached range
`[-16,16]`. Arbitrary BigInteger methods are not admitted by their class name.
Source inspection and runtime guards cover every producer operand and static.
Every call in a producer chain undergoes scalar-origin inspection. Each repeated
occurrence must retain the same bindings and source projection; emitted fallbacks
are replayed independently. Identical source spelling alone cannot justify reuse.

Reuse retains the original first evaluation. A later result is reconstructed
through a source-proven legal fresh factory using separate fresh
`new BigInteger(cachedComponent.toByteArray())` components. Its guard requires
pairwise numerical inequality between output components, inequality with all
original inputs and source static origins, and exclusion of the cached range.
The factory has its own purity, initialization, numeric and scalar-origin proof.
Additional factory statics must belong to the receiver's class or already occur
in the successful original producer's dependencies.
If these obligations do not hold, the exact original expression executes at its
original location. Consumers, including subclass callbacks, are never moved or
speculatively repeated. Nested value trees remain outside this detachment proof.

The rewrite's structured runtime evidence includes the implementation/source
commitments and compact independent factory proof receipts. The profile setting
participates in options/cache identity; runtime bytecode and source dependencies
are checked again before Apply. Work/state/time limits are unchanged.

The inverse pass applies the same runtime and detachment contract to a narrower
source pattern: a cube of an unchanged local value, a successful original inverse
of that cube, and a later inverse of the base. Independently checked source laws
establish the multiplication and inverse equations. The successful scalar inverse
establishes the required unit premise even for an admitted composite modulus.
The first inverse stays at its original evaluation position, including its
exceptions. A later guarded call may use the verified square multiplied by that
retained inverse, followed by a fresh wrapper and separate scalar copies; its
original call remains the fallback. The realized cost must include any uncached
square, guards, factory and copies. Compact receipts retain the exact successful
occurrence, source laws, unit-root commitments, emitted plan and prior reuse proof.

### Runtime explanations and repeated cleanup

Runtime iteration comments follow `NONE`, `NONTRIVIAL` and `ALL`; runtime plans
are nontrivial. They name actual accumulators (or the stream sum), modulo 2^32 or
2^64 arithmetic or exact BigInteger values, the checked family and emitted guards.
They are bounded presentation of checked runtime evidence, not scalar search
steps. Comments stay inside generated blocks/supplier bodies; authored comments
and exact Undo are retained. NONE remains comment-free.

Checked constant sums with exclusive unit-stride int headers use primitive count
arithmetic for every count, without crossover or fallback. Other admitted int
constant sums retain primitive count/endpoint guards and original fallback;
general polynomial/linear templates retain their BigInteger computation and
applicable guards. Crossovers estimate work, not measured speed.

Repeated cleanup conservatively excludes structurally recognized generated
runtime envelopes, including fast-path scalar work and original fallback bodies,
even in NONE mode. Recognition requires connected local bindings and template
structure; a name or comment alone is insufficient. Matching authored structures
may also remain unchanged. This exclusion never supplies mathematical premises
or replaces independent source/proof replay. Nearby calculations remain eligible.

### Reuse byte-field inversions

Enable **Reuse verified byte-field inversions in loops** with **Preserve Java behavior** and **Lower estimated runtime**. The option starts off and is available to whole-file cleanup and the selected Quick Assist. The equivalent profile entry is `cleanup.mathematics.fieldInversions=true`.

Sandbox verifies the Java bindings and source bodies for fixed-round byte-field multiplication and exponentiation over the AES or RSA reduction polynomial. The supported loops are a counted in-place byte-array division with an invariant `int` parameter, and a counted collection of share-coordinate quotients followed immediately by their product in a private scratch array. Regelsuche checks the inversion schedule, including the original fixed-power behavior at zero.

The fast path starts at two elements or factors and requires an exact arithmetic receiver class. The original Java runs for smaller inputs, null receivers and subclasses. The rewrite preserves scratch array allocation and the order of potentially throwing share reads. The fast path uses primitive locals and branches only on receiver class and length. The report records arithmetic operation counts.

Run the opt-in upstream comparison with `mvn -f qa/math-optimization/pom.xml -Dtest=BouncyCastleThresholdInversionTest -Dsandbox.math.bc.threshold.upstream=true test`. It checks out one exact Bouncy Castle commit, rewrites both loops through the production adapter, compiles both versions, and compares results and subclass calls.

### Review byte-table XOR reductions

With `BYTE` and `INT` enabled, the cleanup recognizes XOR reductions built from byte-table lookups.
It checks both a zero-initialized accumulator with a final store and a store for input zero followed
by XOR updates in later iterations. The Backblaze source corpus contains six table implementations
across these forms. The source report records the iteration bounds, four array bindings, lookup
orientation, and the ordered array reads and writes. The lookup table may contain arbitrary bytes.

For a checked candidate, select **Expand the first four inputs in byte-table loops** under **Preserve Java behavior** and **Lower estimated runtime**, or set `cleanup.mathematics.orderedInputPrefix=true` in a profile. This option defaults to off. Ordinary Apply expands four input iterations when the count is at least four and keeps the residual loop. The generated program reads the arrays in their original order. Counts below four still run the original body and pay for two additional comparisons.

To select a contiguous position loop, enable the private-helper byte-table option or set
`cleanup.mathematics.tableLoopInterchange=true` under **Preserve Java behavior** and
**Lower estimated runtime**. Enable this option only when the input, coefficients and
lookup arrays remain stable throughout the call and the caller has exclusive access
to the output matrix and its rows. The cleanup records this requirement in the generated
Java and in the evidence. The setting also permits adding a private static method, which
is visible to Java reflection and can appear in stack samples. The setting defaults to off.

The SDK chooses input, output, position as the target order. Four of the six detected source
implementations qualify. One already has that order and storage strategy. Another indexes the table
with the input byte first and retains this orientation even for asymmetric tables. Each input row can be reused
for all outputs, and the innermost loop reads and writes adjacent byte positions.
The first input initializes each output byte, then later inputs accumulate with XOR.
The Java guard verifies bounds and rules out overlap between output rows or with any
array row read by the fast path. Short position ranges, empty dimensions, aliased rows
and invalid accesses take the original source path, preserving partial writes and exceptions.
For a named top-level class or a static nested class, the cleanup moves the hot loop
to a private static helper. The source method retains the bounds and alias checks and
the complete original fallback. The helper receives the same array references, counts
and window limits. On a selection ending within the method, an unsupported host or an
additional loop in the same class, the cleanup can keep the guarded kernel inline.
A fresh workbench Apply verifies the bindings of the call and all eight arguments, the
method signature and loop body, and the original fallback. Undo restores both edits.
The [qualification protocol](../qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/PROTOCOL.md)
compares each generated encoder to its original and to the fastest existing encoder. The
[complete public encode results](../qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/README.md)
give the medians and all JVM ranges for all four generated and twelve original implementations.

The separate `cleanup.mathematics.packedTableOutputs=true` setting adds a checked
two-to-four-output packed branch with bounded temporary lookup arrays. It requires
the loop-interchange contract and defaults to off. This new branch has its own
[source and allocation contract](GENERIC_CHECKED_PLANS.md#optional-packed-table-outputs);
the historical loop-interchange measurements do not measure it.

### Computed byte-field products

The independent `cleanup.mathematics.computedBytePacking=true` option permits
computing up to eight byte-field products in a `long`. Select **Preserve Java
behavior**, **Lower estimated runtime**, and the `BYTE` and `INT` numeric kinds.
It defaults to off, including for existing table-packing profiles. This option
does not authorize secret-indexed lookup tables. Generated arithmetic uses fixed
shifts, masks, XOR and multiplication; public lengths determine block and tail
control flow.

Enable it only when input and coefficient arrays remain stable and output arrays
are exclusively accessible for the complete call. This is the caller's concurrency
contract. It also permits private helper methods visible through reflection and
stack samples. The source verifier must separately establish arithmetic semantics,
dependencies, bounds and aliases; consent does not establish those facts. The
complete original loop remains the fallback for invalid accesses or aliases, and
short tails execute the original body. Qualify runtime on the complete consumer
call before accepting a candidate: eight packed lanes do not guarantee a speedup.


For the earlier four-input prefix, the two generated encoders showed higher median throughput than their respective originals in all six comparisons. Three fork ranges were disjoint. The upstream default was faster on all three workloads. The qualification includes the exact patches and complete-call measurements. [Backblaze source and timing qualification](../qa/math-optimization/results/backblaze-coding-loops/complete-region/README.md)

### Downstream observations of quadratic roots

The cleanup profile option `cleanup.mathematics.rootObserverGuard=true` enables **Check both quadratic-root orientations at a downstream observer** under Preserve Java behavior and Lower estimated runtime. The option defaults to off. Use it when qualifying a downstream call for which the raw square root is visible only through a fresh local array.

For the pinned G2 caller, enable Mathematics and the observer option, then set **Search work budget** to **3,000,000**. The default 100,000 units exhaust the file budget before an edit. The ordinary Eclipse defaults of 2,000 states and 5 seconds produced the qualified edit on the verification host. The [reusable G2 profile](../qa/math-optimization/profiles/bc-g2-observer.properties) allows 20,000 states and a 15-second deadline for slower machines. It uses BigInteger, Preserve Java behavior and Lower estimated runtime.

The refactoring checks the original producer prefix before copying it. It accepts only operations whose dispatch, values and class initialization are independent of the originating method frame. A potentially nullable local receiver, an unverified helper or an observer of the caller or a local class prevents the rewrite. When a caller supplies a stable BigInteger local with an unknown runtime class, the original caller checks that it is nonnull and exactly the JDK class before calling the specialization. Other values take the original call.

The analyzer follows the two possible root orientations through the caller’s selected branch. It checks the Java methods, their initialization and writes, the ownership of temporary arrays, and the complete result representation. The original factory constructs both representatives. An unchanged operand or target sign is evaluated once. If the complete results agree, the caller can use either one. Otherwise the caller executes the original scalar calculation and continuation. The method that exposes a raw root to other callers retains its exact contract.

On the pinned Bouncy Castle source, the observation occurs after Montgomery multiplication, sign selection and conditional negation in `mapToCurveAndIso3`. The same Java analysis applies to other eligible source methods. The [upstream qualification and full-call measurements](https://github.com/carstenartur/sandbox/blob/21722c22978b26d661dc3fc38e05698b37c901f3/qa/math-optimization/results/2026-11-28-field-observer/README.md) include the raw square-root predecessor and the unmodified Java implementation.
