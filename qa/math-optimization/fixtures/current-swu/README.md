# Current simplified SWU candidate

`swu.patch.gz` applies to Bouncy Castle commit
`156bb51e412b7a2d087282b0fd53c2122a2653ef`. It contains the ordinary Sandbox
Apply result with review-only formatting/comment changes, two new JUnit tests,
and their registration in the upstream `AllTests` suite. The Bouncy Castle
[license](../current-bls/BOUNCY_CASTLE_LICENSE.txt) applies to that patch.
The candidate was developed with AI assistance and has not been submitted upstream.

The four regions replace exponent-two modular powers with guarded multiply/mod
operations. Guards retain the original calls for null, subclassed, excessively
large or invalid values. The general modular inverse remains unchanged.
The new tests exercise an observable `BigInteger.modPow` override and null input.

The Maven/JGit fixture checks the exact upstream identity, reruns the ordinary
production scanner, compares the full generated/reviewed AST, compiles the
reviewed class and its tests for Java 8 with strict javac, and executes eight
new/existing Bouncy Castle tests, including the current RFC hash-to-curve vectors.
The unchanged production benchmark continues to use the exact Java-17 scanner
output. The source pin is a fixture identity, not an eligibility rule.

```sh
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=BouncyCastleCurrentSwuTest \
  -Dsandbox.math.bc.current.checkout=/absolute/path/to/bc-java-mirror \
  -Dsandbox.math.current.binary=/absolute/path/to/current-core.jar test
```

The mirror must advertise the pinned `main` and the canonical bcgit origin.
The binary must be built from that same upstream commit; its exact digest is
recorded in the fixture receipt. A local candidate working tree is allowed:
JGit reads the pinned committed objects, not uncommitted source files.
By default the source scan and review receipt use a fresh JUnit temporary
directory, so repeated test runs are isolated. To retain them for a benchmark,
add `-Dsandbox.math.swu.output=/absolute/path/to/new-current-swu-output`.
That directory must not already exist: the production scanner deliberately
refuses to overwrite earlier evidence.

See the [whole-call experiment and its limitations](../../results/2026-12-10-current-swu/README.md).
