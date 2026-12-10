# HQC: one private workspace per complete multiplication

## Source and correctness

Upstream is `bcgit/bc-java` commit
`156bb51e412b7a2d087282b0fd53c2122a2653ef`. The source adapter discovers the
private recursive call graph and proves the real 16-cell helper initialization.
It generates one fresh local workspace per `GF2x.mul` and passes it through the
existing sequential recursion. Zero cell 0 is never written; cells 1–15 are
overwritten before every read. No shared engine field or global pool is added.

`HqcCurrentWorkspaceTest` checks the pinned JGit source, compiles its dependency
closure and independently compiles original and generated `GF2x` with strict
Java 8 compatibility. Thirty products over ten sizes, including all HQC sizes,
match a separate carryless polynomial oracle; output aliases with either input
are included. Complete encapsulation, decapsulation and modified-ciphertext
outputs match for all three parameter sets. Source Apply/Undo is byte exact.
The upstream candidate additionally tests 32 concurrent multiplications through
one shared `GF2x` instance using four threads.

The final generated source removes indentation left on a blank line. Both
final class hashes equal the classes actually measured. The original measured
source hash and final source hash are retained in [receipt.json](receipt.json)
to make that formatting change explicit.

## Complete consumer measurements

JMH 1.37 on Temurin 25.0.5+8, one thread, three independent forks per arm,
three one-second warmup iterations and five one-second measured iterations.
Heap bounds are 256–512 MiB. The ordinary JMH process lock was respected;
other task benchmarks and builds were paused during this run. Raw measurements
and per-fork samples are in [jmh.json.gz](jmh.json.gz).

Each arm loads the same source-compiled Bouncy Castle dependency closure in an
isolated class loader, with only `GF2x` replaced in the optimized arm. Key
generation, private-key expansion, method-handle setup and initial KEM round
trip happen before timing. Timed encapsulation includes constructing the
returned ciphertext/secret representation in the common harness; timed
decapsulation includes the complete cached-private-key KEM call. Search,
compilation and profile setup are not included in per-call measurements.

| Complete call | Strength | Original µs | Workspace µs | Mean time change | Original B/op | Workspace B/op | Allocation change |
|---|---:|---:|---:|---:|---:|---:|---:|
| Encapsulation | 128 | 804.37 | 724.30 | −9.95% | 187,919.83 | 118,215.47 | −37.09% |
| Encapsulation | 192 | 2,295.13 | 2,273.78 | −0.93% | 443,855.66 | 234,189.19 | −47.24% |
| Encapsulation | 256 | 5,052.97 | 4,470.53 | −11.53% | 1,002,116.68 | 372,543.76 | −62.82% |
| Decapsulation | 128 | 1,269.35 | 1,143.23 | −9.94% | 271,425.04 | 166,880.18 | −38.52% |
| Decapsulation | 192 | 3,522.92 | 3,264.60 | −7.33% | 634,491.09 | 319,951.31 | −49.57% |
| Decapsulation | 256 | 7,539.37 | 6,577.64 | −12.76% | 1,442,989.83 | 498,550.16 | −65.45% |

Allocation intervals are separated in all six comparisons. The 99.9% timing
intervals separate for decapsulation at 128 and 256 bits and encapsulation at
256 bits. They overlap for both smaller encapsulation sets; the 192-bit
decapsulation intervals also touch/overlap. The six mean reductions therefore
do not establish six independently resolved latency improvements. This single
host/JDK experiment does not establish a portable JVM allocation or time bound.

## Reproduction

First run the pinned current-source qualification documented in
[private scratch workspaces](../../../../sandbox_math_cleanup/PRIVATE_SCRATCH_WORKSPACES.md).
Then invoke `org.openjdk.jmh.Main HqcWorkspaceBenchmark` with the QA runtime
classpath, `-p cohort=/path/to/hqc-workspace -prof gc -foe true -rf json`.
The benchmark annotations retain the fork, warmup and measurement settings.
