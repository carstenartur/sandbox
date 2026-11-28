# Guarded loop interchange with an extracted kernel on Backblaze JavaReedSolomon

The Eclipse mathematics cleanup with `cleanup.mathematics.tableLoopInterchange=true` scanned all twelve encoder implementations at upstream revision `d3c481dc69471e0c47ff6f67f33d53bde941675e`. It recognized six byte-table reductions and produced four changes. The Java caller must keep the input, coefficient and lookup arrays stable and must have exclusive access to the output matrix and its rows throughout the call. The option is disabled by default.

The two reductions starting from scalar zero and two reductions storing the first term moved to input–output–position order. The input–output–position implementation already has that schedule. The remaining table implementation uses the transposed lookup of a mutable table. The six multiplication-based encoders served as controls. All twelve originals participate in the same benchmark.

Both Java profiles produced exactly the same four generated source hashes. The qualification compiled the output, verified byte-exact Undo and ran the same cleanup a second time with zero additional edits. The complete public codec produced correct parity and detected corruption. The low-level tests compared aliases involving input, coefficient, output and table rows, null and short buffers, out-of-range counts, signed window overflow, exception classes and pre-exception writes. Non-diagonal table mutations distinguished the two lookup orientations. Separate instrumented copies entered the generated private static kernel on valid disjoint shards and the original fallback for aliases, null input rows and thousands of one-byte output rows. The timed programs contain the ordinary, uninstrumented Apply edits.

The scanner recorded four accepted source regions and eight text edits. Each region supplies a call-site replacement and a private static method declaration. The ordinary output and the experimental [layout pilot](https://github.com/carstenartur/sandbox/blob/22e55d67b353dbd0c54a3ab3b5b02c60543c494d/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/pilot/README.md) share the same four caller bytecode sequences and the same 174-byte kernel. The [previous inline implementation](https://github.com/carstenartur/sandbox/blob/22e55d67b353dbd0c54a3ab3b5b02c60543c494d/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange/README.md) and its measurements remain available. The [cross-run comparison](previous-layout.csv) includes contemporaneous original and default medians for both studies. The original and generated methods in the table below were measured together in the new qualification.

## Complete public encode throughput

The generated methods had higher median throughput than their own original in 11 of 12 comparisons. Eight had disjoint, higher fork ranges and four overlapped. The fastest generated median exceeded the fastest original median at each of the three geometries. Across all twelve comparisons against the fastest original, eleven fork ranges overlapped and one fell entirely below the original.

Values are payload MB/s, aggregated across three independent JVMs per implementation and geometry. Each geometry gives data shards + parity shards × payload bytes per shard. In the last three columns, “above” or “below” means the three candidate fork rates were entirely above or below the comparator's three rates. “Overlap” includes inconclusive comparisons. The raw results contain all twelve original encoder variants, the normal upstream default and every candidate.

| Candidate class | Geometry | Original → Apply MB/s | Change | Own original ranges | vs. default | vs. fastest original |
| --- | --- | ---: | ---: | --- | ---: | ---: |
| ByteInputOutput | 17+3 × 200,000 | 143.3 → 584.3 | +307.8% | above | 1.05× (overlap) | 1.02× (overlap) |
| ByteInputOutput | 17+3 × 4,096 | 143.7 → 590.4 | +310.8% | above | 1.02× (overlap) | 1.02× (overlap) |
| ByteInputOutput | 10+4 × 1,048,576 | 80.5 → 326.2 | +305.4% | above | 0.74× (below) | 0.74× (below) |
| ByteOutputInput | 17+3 × 200,000 | 268.8 → 550.7 | +104.9% | above | 0.99× (overlap) | 0.96× (overlap) |
| ByteOutputInput | 17+3 × 4,096 | 283.6 → 568.2 | +100.3% | above | 0.98× (overlap) | 0.98× (overlap) |
| ByteOutputInput | 10+4 × 1,048,576 | 77.0 → 455.1 | +491.3% | above | 1.03× (overlap) | 1.03× (overlap) |
| OutputByteInput | 17+3 × 200,000 | 312.0 → 487.6 | +56.3% | overlap | 0.87× (overlap) | 0.85× (overlap) |
| OutputByteInput | 17+3 × 4,096 | 355.7 → 550.1 | +54.7% | above | 0.95× (overlap) | 0.95× (overlap) |
| OutputByteInput | 10+4 × 1,048,576 | 106.4 → 422.2 | +296.7% | above | 0.96× (overlap) | 0.96× (overlap) |
| OutputInputByte | 17+3 × 200,000 | 573.7 → 530.5 | -7.5% | overlap | 0.95× (overlap) | 0.92× (overlap) |
| OutputInputByte | 17+3 × 4,096 | 567.4 → 583.8 | +2.9% | overlap | 1.01× (overlap) | 1.01× (overlap) |
| OutputInputByte | 10+4 × 1,048,576 | 252.8 → 437.1 | +72.9% | overlap | 0.99× (overlap) | 0.99× (overlap) |

| Geometry | Default median MB/s | Fastest original | Fastest original median MB/s |
| --- | ---: | --- | ---: |
| 17+3 × 200,000 | 558.6 | `OutputInputByteTableCodingLoop` | 573.7 |
| 17+3 × 4,096 | 577.2 | `InputOutputByteTableCodingLoop` | 577.2 |
| 10+4 × 1,048,576 | 441.9 | `InputOutputByteTableCodingLoop` | 441.9 |

The sources and geometry choices were known during development. These measurements apply to this JVM, host, and the observed fork ranges. Throughput includes the runtime guard and the complete upstream public encode call. Each original/candidate pair was timed adjacently, alternating which member ran first. The 144 JVMs contributed 432 timed windows.

[Protocol](PROTOCOL.md) · [All 48 implementation/geometry summaries](summary.csv) · [All 36 paired comparisons](comparisons.csv) · [All fork measurements](forks.csv) · [Generated patch](generated.patch) · [Source hashes](sources.tsv) · [Environment](environment.json) · [Recorded host load](runtime-load.tsv)

## Reproduce

Use the [pinned SDK receipt](https://github.com/carstenartur/sandbox/blob/06c8a5409edcbf286baf6f974f502f41a948201c/sandbox_math_cleanup/lib/qualification.json), JDK 25.0.5+8, and a fresh output directory. The qualification runs both profiles, checks the four timed hashes and runs the complete fork schedule. The reported run used Linux CPUs 7 and 8; adapt the affinity on other hosts.

```sh
taskset -c 7,8 ./mvnw -f qa/math-optimization/pom.xml test -Dtest=ReedSolomonCodingLoopsTest \
  -Dsandbox.math.backblaze=true -Dsandbox.math.backblaze.loopOrderCandidate=true \
  -Dsandbox.math.backblaze.appliedTiming=true \
  -Dsandbox.math.backblaze.output="$(pwd)/qa/math-optimization/target/backblaze-interchange"
```
