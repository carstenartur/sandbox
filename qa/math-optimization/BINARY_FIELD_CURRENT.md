# Current binary-field qualification

The ordinary mathematical cleanup recognizes a masked byte-field product and
power loop by source bindings. Class and method names do not authorize a rewrite.
The field must have closed dispatch and an immutable, completely initialized
reduction polynomial. Regelsuche checks the field, all square-map outputs, and
the independently decoded exponent schedule. The fast path keeps `0^254 = 0`,
uses no secret-indexed lookup, and preserves the original loop for other powers.

## Reproduce the current-source gate

```sh
./mvnw -f qa/math-optimization/pom.xml \
  -Dtest=JavaByteFieldPowerTest,JavaFieldInversionTest,BouncyCastleByteFieldCurrentTest \
  -Dsandbox.math.bc.byteField.current=true test
```

The fixture uses the reusable JGit checkout with repository, advertised ref and
commit identity checks. An optional `sandbox.math.bc.sourceMirror` path can reuse
a local clone whose origin and `refs/heads/main` match the same upstream
repository and exact commit. The isolated checkout reads only committed Git
objects; uncommitted mirror files never enter the cohort. It never substitutes
a released binary for current source. The functional gate writes generated source, complete compiled cohorts
and a qualification receipt under `target/current-byte-field`.

## Complete-consumer benchmark

Run the generated JMH harness `BinaryFieldShamirBenchmark` after the source gate,
with three separate JVM forks, GC allocation profiling and JSON output. Its
`qualification` parameter points to that receipt. The two variants execute the
same complete `ShamirSplitSecret.getSecret()` call, including copied input shares,
coefficient construction, vector multiplication and clearing. `field=0,1`
selects the two upstream reduction polynomials; `shares` and `bytes` describe the
complete workload. Inputs are deterministic public benchmark data.

Any measured result belongs to the pinned source, emitted source, runtime and
workload. Eleven field operations in the inverse chain do not imply a particular
percentage improvement in the complete consumer.

The recorded 2026-12-10 qualification and raw measurements are under
[`results/2026-12-10-binary-fields`](results/2026-12-10-binary-fields/README.md).
The observed mean Shamir times were lower for all four measured shapes, but every
original/generated confidence interval overlapped. Allocations were unchanged.
That run supports functional equivalence and the reduced arithmetic schedule;
it does not establish a statistically clear complete-call time improvement.
