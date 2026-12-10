# Current HQC workspace candidate

`workspace.patch.gz` contains the exact ordinary Apply output for current
Bouncy Castle `156bb51e412b7a2d087282b0fd53c2122a2653ef`, an independent
polynomial/alias test, a 32-call test sharing one GF2x object across four
threads, and their registration in the normal HQC `AllTests` suite.
The [Bouncy Castle license](../current-bls/BOUNCY_CASTLE_LICENSE.txt) applies.
The candidate was developed with AI assistance; it has not been submitted upstream.

`HqcCurrentWorkspaceTest` checks the canonical origin and exact committed
objects through the shared JGit fixture, applies the production Sandbox
adapter, compares the full KEM endpoints and polynomial oracles, and checks
that this upstream patch contains that exact generated source. It compiles
and runs both additional BC tests for Java 8. The analysis and initial native
preview retain one work account and deadline; generated scratch belongs to
each call, never to the shared HQC engine or a global cache.

```sh
./mvnw -f qa/math-optimization/pom.xml -Dtest=HqcCurrentWorkspaceTest \
  -Dsandbox.math.bc.current.checkout=/absolute/path/to/bc-java-mirror test
```

The original measured candidate was local BC commit `fa286f2`; `8315d72`
only adds normal-suite registration. Measured production classes are unchanged.
See the [complete-consumer report](../../results/hqc-private-workspace-2026-12-10/README.md).
