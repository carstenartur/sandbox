# Current SWU full-call experiment, 2026-12-10

The ordinary Sandbox scanner found four guarded modular-square regions in the
current Bouncy Castle simplified SWU class. All original exception/subclass
fallbacks remain. The separate upstream-review patch has the same AST as that
ordinary Apply output and passes eight current/new BC tests through the portable
[Maven/JGit fixture](../../fixtures/current-swu/README.md).

This experiment measures the complete public `hashToCurve` call plus point
encoding, using separate class loaders for original and generated code. Trial
setup compares 64 deterministic messages and checks that the actual call path
loads each replacement. JMH 1.37 used Temurin 25.0.5+8, two forks, three 500-ms
warmup iterations and five 500-ms measured iterations per fork, with GC profiling.
The exact benchmark output targets Java 17; the reviewed patch also compiles for
Java 8. Source, binary, patch and raw-result digests are in [receipt.json](receipt.json).

**Concurrent compilation occurred during this run. Timing is exploratory and
does not establish a speedup or a stable regression.** The allocation means are
lower in all eight comparisons; allocation intervals are disjoint in seven of
the eight cases. BLS G1 with 32-byte messages remains inconclusive even for that
allocation comparison. These observations are local to the pinned source/JVM.

| Complete hash-to-curve call | Message bytes | Original → generated µs | Original → generated B/op |
|---|---:|---:|---:|
| P-256 | 32 | 105.36 → 159.21 | 53,235 → 50,428 |
| P-256 | 256 | 108.52 → 115.12 | 53,408 → 50,601 |
| P-384 | 32 | 212.45 → 218.80 | 76,259 → 72,420 |
| P-384 | 256 | 247.89 → 213.22 | 76,550 → 72,702 |
| P-521 | 32 | 420.65 → 440.97 | 101,808 → 96,130 |
| P-521 | 256 | 428.61 → 447.47 | 102,116 → 96,440 |
| BLS12-381 G1 | 32 | 1,009.30 → 1,085.08 | 632,798 → 628,976 |
| BLS12-381 G1 | 256 | 1,042.40 → 960.49 | 636,776 → 629,742 |

The exact 99.9% intervals and means are preserved in
[measurements.json](measurements.json); the complete unrounded
[JMH output](jmh.json.gz) also contains per-fork observations.
The implementation is a checked source candidate. A deployment recommendation
requires a quiet, representative workload measurement; operation counts and
allocation means alone do not provide that recommendation.

To reproduce, first run the source qualification above with
`-Dsandbox.math.swu.output=/absolute/path/to/new-current-swu-output` to retain
the scan in a directory that does not already exist. Then invoke the existing
`BouncyCastleHashToCurveBenchmark` against that completed scan and the exact
pinned binary, with the established JMH parameters and `-prof gc`.
The benchmark verifies manifest/source/binary freshness at setup and teardown.
