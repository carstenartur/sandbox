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

## Generic qualification and limits

`JavaScalarAccumulatorTest` compiles original and emitted source independently
with Java 8 compatibility and strict warnings. It covers renaming, output/input
aliases, malformed arrays and exact fallback output, including partial output.
The ordinary overload is required to refuse the transformation. Further cases
reject effectful finalizers, escaping arrays, unsafe constant receivers,
unproved division and exhausted work or cancellation budgets.
Strictly compiled negative fixtures also reject writes to loop controls,
mutable local bounds or steps and writes hidden by parentheses or expressions.

Virtual getters are exercised with overriding subclasses. Null private arrays
and receivers used before their constructor's array assignment compare the
original exception message and complete output. Recursive index inspection is
separately budgeted and bounded; source utility classes with initializers,
interfaces or assertions are rejected.

```sh
./mvnw -f qa/math-optimization/pom.xml -Dtest=JavaScalarAccumulatorTest test
```

This generic source API makes no complete MLKEM KEM or MLDSA signing timing or
allocation claim, and applies no default Bouncy Castle patch. Additional getter
work and changed memory access order can offset the removed array. A separately
qualified consumer, whole-workload comparison and proved production caller
contract are needed before adoption.

## Historical consumer reference

The published reference integration at
`8422e2ba331755648853ee36e3a68e2d65d9f6ee` retains the
[dated MLKEM/MLDSA candidate qualification](https://github.com/carstenartur/sandbox/blob/8422e2ba331755648853ee36e3a68e2d65d9f6ee/sandbox_math_cleanup/SCALAR_ACCUMULATORS.md#current-bouncy-castle-qualification-and-limits)
and its [pinned consumer test](https://github.com/carstenartur/sandbox/blob/8422e2ba331755648853ee36e3a68e2d65d9f6ee/qa/math-optimization/src/test/java/org/sandbox/math/qa/MlCurrentAccumulatorTest.java).
Those results retain their original integration and SDK identities. This generic
source slice does not include that consumer test or record a new consumer
execution, timing or allocation result.
