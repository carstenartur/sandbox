# Guarded loop interchange on Backblaze JavaReedSolomon

The Eclipse mathematics cleanup with `cleanup.mathematics.tableLoopInterchange=true` scanned all twelve encoder implementations at upstream revision `d3c481dc69471e0c47ff6f67f33d53bde941675e`. It recognized six byte-table reductions and produced four changes. The Java caller must ensure that input and table rows stay stable and that output rows are exclusively accessible throughout the call. The option is disabled by default.

The two reductions starting from scalar zero and two reductions storing the first term moved to input–output–position order. The input–output–position implementation already has that schedule. The remaining table implementation uses the transposed lookup of a mutable table. The six multiplication-based encoders remained unchanged. All twelve originals participate in the same benchmark.

Both Java profiles produced exactly the same four generated source hashes. The qualification compiled the output, verified byte-exact Undo and ran the same cleanup a second time with zero additional edits. The complete public codec produced correct parity and detected corruption. The low-level tests compared aliases involving input, coefficient, output and table rows, null and short buffers, out-of-range counts, signed window overflow, exception classes and pre-exception writes. Non-diagonal table mutations distinguished the two lookup orientations. Separate instrumented copies showed the optimized branch ran on valid disjoint shards and the original branch ran for aliases and null input rows. The timed programs contain the ordinary, uninstrumented Apply edits.

## Complete public encode throughput

Values are payload MB/s, aggregated across three independent JVMs per implementation and geometry. Each geometry gives data shards + parity shards × payload bytes per shard. In the last three columns, “above” or “below” means the three candidate fork rates were entirely above or below the comparator's three rates. “Overlap” includes inconclusive comparisons. The raw results contain all twelve original encoder variants, the normal upstream default and every candidate.

| Candidate class | Geometry | Original → Apply MB/s | Change | Own original ranges | vs. default | vs. fastest original |
| --- | --- | ---: | ---: | --- | ---: | ---: |
| ByteInputOutput | 17+3 × 200,000 | 119.3 → 323.0 | +170.8% | above | 0.53× (below) | 0.53× (below) |
| ByteInputOutput | 17+3 × 4,096 | 144.7 → 546.2 | +277.4% | above | 0.89× (overlap) | 0.89× (overlap) |
| ByteInputOutput | 10+4 × 1,048,576 | 94.8 → 158.9 | +67.6% | above | 0.45× (below) | 0.45× (below) |
| ByteOutputInput | 17+3 × 200,000 | 288.0 → 219.6 | -23.7% | below | 0.36× (below) | 0.36× (below) |
| ByteOutputInput | 17+3 × 4,096 | 281.4 → 573.0 | +103.6% | above | 0.93× (below) | 0.93× (below) |
| ByteOutputInput | 10+4 × 1,048,576 | 75.2 → 261.7 | +248.2% | above | 0.75× (overlap) | 0.75× (overlap) |
| OutputByteInput | 17+3 × 200,000 | 318.5 → 288.8 | -9.3% | overlap | 0.47× (below) | 0.47× (below) |
| OutputByteInput | 17+3 × 4,096 | 338.4 → 623.9 | +84.4% | above | 1.01× (overlap) | 1.01× (overlap) |
| OutputByteInput | 10+4 × 1,048,576 | 101.2 → 343.2 | +239.2% | above | 0.98× (overlap) | 0.98× (overlap) |
| OutputInputByte | 17+3 × 200,000 | 413.5 → 441.9 | +6.9% | overlap | 0.72× (below) | 0.72× (below) |
| OutputInputByte | 17+3 × 4,096 | 577.5 → 603.8 | +4.5% | overlap | 0.98× (overlap) | 0.98× (overlap) |
| OutputInputByte | 10+4 × 1,048,576 | 241.2 → 411.5 | +70.6% | above | 1.18× (overlap) | 1.18× (overlap) |

| Geometry | Default median MB/s | Fastest original | Fastest original median MB/s |
| --- | ---: | --- | ---: |
| 17+3 × 200,000 | 610.0 | `InputOutputByteTableCodingLoop` | 610.0 |
| 17+3 × 4,096 | 616.6 | `InputOutputByteTableCodingLoop` | 616.6 |
| 10+4 × 1,048,576 | 349.6 | `InputOutputByteTableCodingLoop` | 349.6 |

Eight of the twelve candidate–geometry comparisons had higher fork ranges than their own source implementation, three overlapped, and one had a lower range. Ten candidate medians were higher than their own original. ByteOutputInput on 17+3 × 200,000 fell from 288.0 to 219.6 MB/s. The best generated medians on the small and large geometries exceeded the upstream default by 1.2% and 17.7%, respectively, with overlapping fork ranges. On the calibration geometry the strongest original reached 610.0 MB/s and the strongest candidate reached 441.9 MB/s. None of the twelve comparisons to the fastest upstream encoder met the protocol's criterion for higher throughput. The data support keeping this a workload-specific opt-in. A separate [HotSpot layout pilot](../interchange-kernel/pilot/README.md) measured the effect of moving the same inner loops to a private static method.

The sources and geometry choices were known during development. These measurements apply to this JVM, host, and the observed fork ranges. Throughput includes the runtime guard and the complete upstream public encode call. Each original/candidate pair was timed adjacently, alternating which member ran first. The 144 JVMs contributed 432 timed windows.

[Protocol](PROTOCOL.md) · [All 48 implementation/geometry summaries](summary.csv) · [All 36 paired comparisons](comparisons.csv) · [All fork measurements](forks.csv) · [Generated patch](generated.patch) · [Source hashes](sources.tsv) · [Environment](environment.json) · [Recorded host load](runtime-load.tsv)

## Reproduce

Use the [SDK receipt for these measurements](https://github.com/carstenartur/sandbox/blob/06c8a5409edcbf286baf6f974f502f41a948201c/sandbox_math_cleanup/lib/qualification.json), JDK 25.0.5+8, and a fresh output directory. The qualification runs both profiles, checks the four timed hashes and runs the complete fork schedule. The reported run used Linux CPUs 7 and 8; adapt the affinity on other hosts.

```sh
taskset -c 7,8 ./mvnw -f qa/math-optimization/pom.xml test -Dtest=ReedSolomonCodingLoopsTest \
  -Dsandbox.math.backblaze=true -Dsandbox.math.backblaze.loopOrderCandidate=true \
  -Dsandbox.math.backblaze.appliedTiming=true \
  -Dsandbox.math.backblaze.output="$(pwd)/qa/math-optimization/target/backblaze-interchange"
```
