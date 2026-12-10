# Conditional elimination of private accumulator arrays

`JavaScalarAccumulator` recognizes an array of independent integer accumulators
updated by an outer term loop, followed by one finalizer per cell. It emits an
outer block loop with one to eight local `int` or `long` accumulators. Every
term update stays in its original order, at the same Java width; arithmetic is
neither widened nor reassociated. A source may use different local names,
array sizes and pure primitive finalizers.

## Explicit additional caller contract

The ordinary `analyze` overload always returns
`STABLE_INPUTS_EXCLUSIVE_OUTPUT_CONTRACT_REQUIRED`. Mathematical mode alone
does not enable this transformation. The separate overload requires
`CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT`: input values and every input
and output reference binding remain stable throughout the call; output has
exclusive access; allocation failure is outside the chosen contract.

This is currently a source-analysis API for a manually qualified candidate,
not an automatically enabled Quick Assist or save action. The returned closed
`Proposal` exposes its conditional SDK schedule and `JavaStructuralRewritePlan`
for source Preview/Apply/Undo. The native structural preview can attach that
already verified plan to the matching complete Java workspace. It does not
infer the additional caller contract from class names, a source hash, `final`
array references, or the absence of an observed concurrent writer.

## Source and runtime obligations

Source inspection checks that the accumulator never escapes, each lane is
independent, every update and finalizer is total after guarding its array
accesses, and no callback or hidden mutable state can affect a pure scalar
finalizer. Initializing and clearing the private array may then disappear.
Unknown helpers, cross-lane dependencies, division by an unproved nonzero
value, volatile accesses and effectful getters reject the candidate.

Getters are read from their actual resolved source. A virtual getter is only
used on a fast path guarded by its exact runtime class. Indexed getters over
private arrays additionally need a matching side-effect-free length getter.
Only the effect-free guard phase catches `java.lang.NullPointerException`,
sets the guard false and runs the original region. No constructor, serialization
or finalization assumption is needed to declare a private array nonnull.
The computation and original fallback are outside that catch. The guard checks
nulls, all needed row lengths, primitive int bounds and output/input aliases
before writing anything. An invalid,
overlapping or overridden case executes the original source region unchanged,
retaining its exception sequence and partial output. No shared scratch state
or cached mutable table is introduced.

Preparation, source inspection, the independent SDK checker, generated-source
resolution and structural verification share one work account and deadline.
Complete source dependencies and binary inputs bind Apply and exact Undo.

## Current Bouncy Castle qualification and limits

`MlCurrentAccumulatorTest` uses the pinned JGit fixture for `bcgit/bc-java`
commit `156bb51e412b7a2d087282b0fd53c2122a2653ef`. It compiles the complete
dependency closure, then compiles original and emitted MLKEM `PolyVec` and
MLDSA `Poly` independently with Java 8 compatibility and strict warnings.
The default overload refuses both actual methods. Only the additional contract
produces the controlled candidates.

For all three parameter sets of each algorithm, 480 cases per arm cover
ordinary inputs, output aliases and malformed arrays. Independent BigInteger
oracles check wrapping sums and the unchanged Plantard/Montgomery finalizers.
Malformed cases compare exception type and complete output, including partial
output. Generic tests add renaming, dynamically overridden getters and source
mutations. Null private arrays and receivers used before their constructor's
array assignment additionally compare the original exception message and
complete output. Recursive index inspection is separately budgeted and bounded;
source utility classes with initializers, interfaces or assertions are rejected.
The resulting source and receipt are exported under
`qa/math-optimization/target/current-scalar-accumulator`.

```sh
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaScalarAccumulatorTest,MlCurrentAccumulatorTest \
  -Dsandbox.math.bc.current.checkout=/path/to/verified/bc-java test
```

These are kernel correctness results under controlled stable inputs. No
complete MLKEM KEM or MLDSA signing timing/allocation claim is made, and no
default Bouncy Castle patch is applied. Additional getter work and changed
memory access order can offset the removed array; a whole-consumer comparison
and a proved production caller contract are still needed before adoption.
