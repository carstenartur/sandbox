# Conditional SNTRU private-input streaming

The fixture targets `bcgit/bc-java@156bb51e412b7a2d087282b0fd53c2122a2653ef`.
The compressed unified patch preserves all five SHA-512 constructions and
`ANY` policy callbacks in encapsulation. It streams only the four array
inputs allocated privately by the caller. The public-key encoding keeps its
original snapshot helper. Duplicate hash reuse is deliberately absent.

This is **not an unconditional semantics-preserving rewrite**. Installed
constraints can inspect the changed helper frame. The qualification contains
six complete-KEM counterexamples and therefore records
`selection=rejected-unconditional-policy`. Private arrays alone do not
justify changing arbitrary callbacks. Full-call measurements concern the
restricted ordinary/default policy case only.

`JavaCurrentSntruCandidateTest` obtains the pin through JGit, applies the
patch, compiles Java 8 overlays and compares isolated baseline/candidate
class loaders. It covers all six parameters, two deterministic key seeds,
valid and tampered decapsulation, all five throwing callback positions,
mutation of a borrowed public-key encoding, and observable helper frames.
The six BC unit tests additionally cover chunk boundaries and mutable
`LongDigest.K`. They are registered in the respective upstream `AllTests`.

`CurrentSntruCalls` supplies complete `generateEncapsulated` benchmarks with
prepared public keys and 16 deterministic random streams per parameter. Its
keys and random streams are public test data. Source and class receipts are
written beside generated overlays under
`qa/math-optimization/target/current-sntru-candidate`.

Run from the Sandbox root:

```sh
mvn -f qa/math-optimization/pom.xml \
  -Dregelsuche.version=0.5.5-SNAPSHOT \
  -Dsandbox.math.current.binary=/absolute/path/bc-base.jar \
  -Dsandbox.math.current.remote=https://github.com/bcgit/bc-java.git \
  -Dtest=JavaCurrentSntruCandidateTest test
```

The Bouncy Castle portions retain the
[upstream MIT license](../current-bls/BOUNCY_CASTLE_LICENSE.txt).
