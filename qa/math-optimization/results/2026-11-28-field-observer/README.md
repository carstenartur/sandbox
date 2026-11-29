# Bouncy Castle downstream field observations

These experiments use the [frozen Sandbox development tree](https://github.com/carstenartur/sandbox/commit/51df3ccd49bb6c5089145a8a19c9ea6717168d65) and record generated Java code, classes and endpoint measurements. The [direct allocation harness revision](https://github.com/carstenartur/sandbox/commit/f1d609048862114e4d711d8db9daa0a060a634af) adds the counter without changing the generated product. The source-bound producer's broader Java applicability is reviewed separately from these measurements.

On the pinned BLS12-381 implementation, the measured development version of ordinary Apply follows the local output of `sqrtOrSqrtZ` into both branches of `mapToCurveAndIso3`. The original factory builds both jointly signed representatives. The generated continuation checks equality of every limb after the branch-specific multiplications, the sign read and conditional negation. If either trial throws or the full observations disagree, it recomputes the exact scalar result and its continuation. The raw producer and its original callers retain their contract.

The SDK agreement test receives two completed observations. An isolated speculative calculation can fail, including the explicit range check in `Fp.reduceWide`. Its `RuntimeException` becomes a missing observation before any result or write is published. The exact source then determines the result and any observable exception. The proof applies to this source-bound caller and its successful observation guard.

Direct caller-thread measurements found 4.77% fewer bytes for G2 hashing and 3.76% fewer for BLS signing than the previous exact rewrite. Allocation relative to unmodified Bouncy Castle was statistically unresolved for both public calls. None of the four paired public-call timing intervals resolved an improvement. The measured development tree enables the guard through the explicit `cleanup.mathematics.rootObserverGuard` profile option. Existing profiles keep the exact producer.

## Getting the qualified edit

The [G2 review profile in its qualified development revision](https://github.com/carstenartur/sandbox/blob/bae156090d3f158285ee4625163863da3e1e591a/qa/math-optimization/profiles/bc-g2-observer.properties) enables the observer under Preserve Java behavior and Lower estimated runtime, with 3,000,000 file work units, 20,000 states and a 15-second deadline. Quick Assist on the sign comparison and whole-file Apply both produced the measured observer source SHA-256 `63268bb61219af73197610359d269b86411ef505d43cecf9d5b7cbdf1944b603`. Undo recovered the original bytes.

| File budget | States | Seconds | Selected sign comparison | Whole file |
| ---: | ---: | ---: | --- | --- |
| 100,000 (GUI default) | 2,000 | 5 | Budget exhausted, zero edits | Budget exhausted, zero edits |
| 1,000,000 | 2,000 | 5 | Budget exhausted, zero edits | Budget exhausted, zero edits |
| 2,000,000 | 20,000 | 15 | Budget exhausted, zero edits | Budget exhausted, zero edits |
| 3,000,000 | 2,000 | 5 | Timed observer source | Timed observer source |
| 3,000,000 | 20,000 | 15 | Timed observer source | Timed observer source |
| 100,000,000 | 20,000 | 60 | Timed observer source | Observer and exact raw-root rewrite |

The observer's SDK search receipt records 1,002,142 units. The total file budget also covers source analysis, candidate certification, Java emission and independent replay. The 3-million profile is a tested setting, and the deadline depends on host load. The checked caller is from the pinned upstream Git revision. The older 1.85.2 source archive uses separate `sqrtOrNull()` calls and does not contain `sqrtOrSqrtZ`.

## Complete public calls

| Endpoint | Original µs/op | Exact µs/op | Guard µs/op | Guard change vs. original, 95% CI | Guard change vs. exact, 95% CI |
| --- | ---: | ---: | ---: | ---: | ---: |
| G2 hash of 32-byte messages | 1,234.32 | 1,102.12 | 1,082.12 | −11.69% [−27.03%, +6.88%] | −1.71% [−4.68%, +1.34%] |
| BasicScheme sign, fixed 32-byte message | 3,931.11 | 3,066.73 | 2,956.32 | −23.73% [−52.41%, +22.25%] | −4.71% [−29.16%, +28.18%] |

The JMH GC profiler includes extra allocations in the last measurement iteration. The trial teardown recomputes 32 original and generated outputs, verifies signatures for the signing workload, hashes class files and closes resources. The following historical data include every iteration.

| Endpoint | Original B/op | Exact B/op | Guard B/op | Guard change vs. original, 95% CI | Guard change vs. exact, 95% CI |
| --- | ---: | ---: | ---: | ---: | ---: |
| G2 hash | 791,017 | 833,089 | 792,602 | +0.20% [−0.35%, +0.75%] | −4.86% [−5.17%, −4.55%] |
| BasicScheme sign | 2,700,469 | 2,749,139 | 2,636,973 | −2.35% [−9.94%, +5.89%] | −4.05% [−11.48%, +4.00%] |

Each arm ran in six fresh JVMs per endpoint, with all six arm orders. Each fork used one thread, six one-second warm-up iterations and six one-second measurement iterations. The absolute columns are arithmetic means of six fork means. Changes are geometric means of the within-round ratios. The intervals are two-sided 95% Student t intervals on those six log ratios. This was a shared AMD EPYC 9V74 host on Linux 6.18.57, pinned to logical CPUs 4 and 5, with Temurin 25.0.5+8, two active processors, G1 and JMH 1.37's GC profiler. The signing runs had considerable between-fork variation.

The hash workload cycles through 32 deterministic input messages. The signing workload uses one fixed key and one prepared 32-byte message on every timed invocation. Key generation, verification of 32 test signatures and comparison of point coordinates are outside the timed intervals. Both public methods return their result to the JMH consumer. A short nine-fork hash pilot preceded the reported series. One hash fork could not load the benchmark harness while Maven was rebuilding it and produced no measurements. Its slot was repeated with a frozen classpath. The reusable runner now freezes the harness before its first fork.

[Per-iteration JMH timing and allocation data, fork order, class hashes and statistics](measurements.json) · [Reproduction commands in the qualification checkout](https://github.com/carstenartur/sandbox/blob/f1d609048862114e4d711d8db9daa0a060a634af/qa/math-optimization/README.md#guarded-quadratic-root-qualification) · [Bouncy Castle source](https://github.com/bcgit/bc-java/tree/6560e91d0a164b8ab58266f141ee6daeec21a340)

## Allocation on the public caller thread

A separate Temurin 25 run read the calling thread's allocated-byte counter immediately before and after 64 public operations. Each fresh JVM warmed 512 calls per endpoint and ran eight measured blocks. Every result went to a volatile reference. Key generation, output checks, signature verification, class hashing and cleanup occur outside all counter windows. The hash cycles through the same 32 messages and signing uses the same fixed key and message as JMH.

| Endpoint | Original B/op | Exact B/op | Guard B/op | Guard change vs. original, 95% CI | Guard change vs. exact, 95% CI |
| --- | ---: | ---: | ---: | ---: | ---: |
| G2 hash | 779,046 | 823,042 | 783,823 | +0.61% [−0.02%, +1.25%] | −4.77% [−5.43%, −4.10%] |
| BasicScheme sign | 2,230,828 | 2,320,674 | 2,233,443 | +0.12% [−0.01%, +0.24%] | −3.76% [−3.89%, −3.62%] |

Each comparison uses the six paired fork means with the log-ratio interval described above. The independent fork series also contains a separately qualified experiment. Its measurements are outside these comparisons. [Block counters, fork order, JVM flags and qualification hashes](thread-allocations.json)

## Correctness and artifacts

The ordinary JDT analysis rechecked the SDK certificate and Java bindings, applied the change and undid it byte for byte. A whole-file Apply additionally qualifies the direct raw-root producer and is a fixed point on its second application. Editing `Fp2Wide.java` after analysis invalidates Apply. The candidate's unsigned schedule has one modular exponentiation and omits the raw-root character correction.

The 32 hash messages used 64 mapper calls, 33 on the square branch and 31 on the alternate branch. A separately compiled, instrumented copy observed two distinct raw representations in all 64 calls before normalization. All 64 converged after normalization. The unmodified original, untouched Apply classes and instrumented copy returned identical complete x/y limb arrays. The timed JVMs load the untouched Apply classes.

The original and guarded products each passed 59 unmodified Bouncy Castle tests, including 9 G2 hash-to-curve, 17 BasicScheme, 26 serialization and 7 prime-field tests. Independent frontend tests exercise an observer for which orientation remains visible, an observer that throws for only one representative, escaped arrays, object identity, wrong coordinates and altered emitted dispatch. The failed guard runs the exact source.

| Product | Source SHA-256 | Class manifest SHA-256 |
| --- | --- | --- |
| Original | `969b96583ddf32ea5e90487339ebaf1451ff0a1d351ba482e5446d9e946bcd3b` | `9af3b16e7a91b4f3e481e70fa78c0c29e5e88cc9738bb7f759beaa02a4811d98` |
| Existing exact raw-root Apply | `9de464791911cf2cfda1767dde723265fd29040b2b6385383adfe4d24e093c2a` | `8ba0a60d58a44406227a8653b81e28fc9927d5d3434199f2d16ef19f416944b7` |
| Downstream guard Apply | `63268bb61219af73197610359d269b86411ef505d43cecf9d5b7cbdf1944b603` | `15401a6cad6aca660f0af04f2fdc6dc1d4a40003970735d438acca3bbc0c857a` |

The upstream revision is `6560e91d0a164b8ab58266f141ee6daeec21a340`. The checked SDK source is `716bda333bd81e2c3e859c4f33d03155523c8a90`, and the Java observation identity is `e398cc8bcfe30667b78af287872bc16583dc4b8c841bbbc016fb1768c66c5bcc`. The previous exact export and its fresh requalification produced identical source and class manifest hashes. The hash-to-curve harness preceded the new fixed-message signing bridge. The measurement file identifies both harness classes separately. Each fork’s qualification hash resolves to its [original receipt](receipts/). The first hash-to-curve receipt predates removal of checkout-dependent paths from the observer identity. Requalification under the portable identity produced identical Java source and class manifests.
