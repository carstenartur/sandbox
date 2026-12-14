# Ordinary Apply with a reusable packing snapshot

This qualification measures the actual Sandbox source transformation, with the explicit `reusePackedTablePlan` option. On this x86_64 executor, repeated complete parity encoding was **1.732–2.916×** the throughput of the strongest original Backblaze implementation for each of four fixed geometries. A short confirmation of the weakest gain, with the other known project JVM work paused, measured **1.615×**. This is separate evidence from the earlier Regelsuche SDK adapter benchmark.

## Source and correctness scope

Sandbox base is `8aebc210b09f30553c0831bbcf2df09d3de272bc`, plus the implementation in this change. The existing JGit fixture verifies Backblaze `JavaReedSolomon`, advertised `refs/heads/master`, exact reachable commit `d3c481dc69471e0c47ff6f67f33d53bde941675e`. The fixture used a local mirror with the verified upstream origin.

Both existing strict and mathematical scanner profiles discover all 12 registered loops and accept the same five ordinary Apply results. Every changed source has zero generated warnings. The second Apply accepts zero changes. [sources.tsv](sources.tsv) records all five original/generated SHA-256 pairs. The preselected timed candidate is the Apply output of `InputOutputByteTableCodingLoop`; its generated source SHA-256 is `c687bea3a23e48e22c662a455689789caef648b339b135f6878990a404edf30b`.

The focused suite and upstream fixture passed **47 tests, zero failures or errors**. They cover arbitrary nonlinear mutable maps, equal contents in different arrays, selected coefficient/table invalidation, unused suffixes, no caller-array retention, four concurrent callers, cold and populated-cache fallback, invalid bounds and partial writes, canonical source order, member-name collisions, malicious evidence, source selections, Java 8/17 compiled execution, ordinary Apply and Undo. The strict Eclipse warning profile is used for the new source tests. The pinned project checks all 12 variants against independent original parity and recovery, including guard bytes, for all four geometries. Separate probes check optimized/fallback branch selection; those probes are absent from timed code.

## Repeated complete encodes

Throughput counts input data bytes, in decimal MB/s. Each value is the median of three fresh JVM forks; each fork aggregates three windows of at least 250 ms after 400 ms warmup. All 12 originals are measured, and the strongest original is selected separately for each geometry.

| Geometry: data + parity, bytes, offset | Strongest original | Original MB/s | Apply MB/s | Ratio |
|---|---|---:|---:|---:|
| 17 + 3, 200000, 0 | OutputInputByteTableCodingLoop | 543.668 | 1438.007 | 2.645× |
| 17 + 3, 4096, 7 | OutputInputByteTableCodingLoop | 545.018 | 1434.073 | 2.631× |
| 10 + 4, 1048576, 13 | InputOutputByteTableCodingLoop | 426.440 | 1243.692 | 2.916× |
| **New holdout:** 6 + 2, 65537, 11 | OutputInputByteTableCodingLoop | 791.900 | 1371.236 | 1.732× |

The three-fork ranges are separated in all four comparisons. They are descriptive ranges, not confidence intervals. The full campaign contains 156 forks and 468 timed windows. See [forks.csv](forks.csv), [summary.csv](summary.csv) and [comparisons.csv](comparisons.csv); the raw file preserves run order, every window, first-call time and first-call allocation.

The separate six-fork confirmation keeps the new geometry and strongest original fixed. Apply measured **1308.329 MB/s**, versus **810.105 MB/s** for `OutputInputByteTableCodingLoop`: **1.615×**. Apply's fork range was 1179.248–1335.668 MB/s; the original's was 736.025–821.442 MB/s. All parity and recovery checks passed again. [confirmation/forks.csv](confirmation/forks.csv) retains every observation; [confirmation/summary.csv](confirmation/summary.csv) and [confirmation/comparisons.csv](confirmation/comparisons.csv) are separate from the full campaign. Both class inventories match the first campaign byte for byte.

## Cold costs and retained data

The first complete encode is measured before any other encoder invocation in that fresh JVM. It includes preparation and first execution/JVM costs, while codec construction and input allocation precede the timer. It is not a pure preparation microbenchmark.

| Case | Strongest original first encode, median ms | Apply first encode, median ms | Apply first-call allocated bytes |
|---|---:|---:|---:|
| calibration | 31.387 | 18.145 | 31576 |
| small_holdout | 2.708 | 3.372 | 31576 |
| large_holdout | 71.495 | 42.500 | 23184 |
| new_holdout | 5.460 | 5.551 | 15104 |

The small first call is slower with preparation; the new geometry's first-call medians are close. Three cold samples do not establish an amortization threshold. Repeated Apply calls allocate approximately 2088–2096 bytes per encode here, versus approximately 24–32 bytes for the corresponding originals. Most of the extra recurring allocation is the private 512-int scratch buffer.

The maximum retained static entry payload is 321 KiB per transformed helper, plus bounded object/array overhead. This is copied packed data, coefficient prefixes and selected byte maps. Caller arrays and input/output buffers are never retained. Rebuilding temporarily overlaps old/new snapshots, and concurrent calls can hold additional in-flight snapshots. Source contents are checked on every supported call; stable source arrays during a call remain an explicit requirement.

## Environment and interpretation

The machine reports x86_64 and AMD EPYC 9V74 80-Core Processor. The toolchain is Temurin OpenJDK `25.0.5.1+2-LTS`. The scanner target is Java 17; the timing harness compiles both complete source cohorts with `--release 21`. Child JVMs use `-Xms512m -Xmx512m -XX:ActiveProcessorCount=2`. This JVM processor setting is not OS CPU affinity; no affinity was imposed.

The full timing window, bounded by the compiled-class manifests, was **2026-12-14 02:45:52–02:51:04 Europe/Berlin**. This shared executor also ran project build work; no claim of an idle or dedicated machine is made. The short confirmation described in [PROTOCOL.md](PROTOCOL.md) ran **02:53:52–02:54:01 Europe/Berlin**, after pausing the other known project JVM work. CPU isolation and a second architecture remain unqualified. Neither this run nor the SDK adapter run establishes a universal crossover or performance guarantee.

Before/after class manifests are retained for both exact runtime class paths. Equality is checked by the Java harness. The five generated snapshot classes account for the difference between the original and applied class inventories. The protocol, generated-source identities, raw measurements and limitations are kept together here; historical reports remain unchanged.

## Reproduction

Use the qualified Java 25 toolchain and the repository's existing SDK bootstrap if its pinned artifacts are not already installed:

```sh
./mvnw -f qa/math-optimization/pom.xml test \
  '-Dtest=Java*Table*Test,MathCleanUpOptionsTest,ReedSolomonClassManifestsTest,ReedSolomonCodingLoopsTest' \
  -Dsandbox.math.backblaze=true \
  -Dsandbox.math.backblaze.preparedCandidate=true \
  -Dsandbox.math.backblaze.appliedTiming=true \
  -Dsandbox.math.backblaze.output=/absolute/new/output-directory
```

An optional `-Dsandbox.math.backblaze.mirror=/absolute/verified/mirror` uses the existing checked mirror path. The destination directory must not already exist. Add `-Dsandbox.math.backblaze.preparedConfirmation=true` for only the preselected new-geometry confirmation arms after the full inventory run. The ordinary Eclipse workbench/preview integration remains subject to the existing Tycho/UI CI gate; it was not run locally.
