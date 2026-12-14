# Prepared packing: source-bound qualification protocol

Registered before timing on 2026-12-14. The implementation and source-selection decisions precede the new geometry's timing.

- Sandbox base: `8aebc210b09f30553c0831bbcf2df09d3de272bc`, plus this change.
- Upstream: `https://github.com/Backblaze/JavaReedSolomon.git`, advertised `refs/heads/master`, exact reachable commit `d3c481dc69471e0c47ff6f67f33d53bde941675e`, checked by the existing JGit fixture.
- Apply options: existing table-loop interchange, packed outputs and explicit `reusePackedTablePlan`, Java target 17. Both existing strict and mathematical scanner profiles must emit identical source hashes, and a second Apply must be empty.
- Semantic cohort: all 12 original registered coding loops and all resulting ordinary Apply files. Compare complete parity and recovery with a separately loaded original implementation, including guard bytes. Focused source tests separately cover arbitrary nonlinear mutable tables, content invalidation, alias fallback, exceptions, parallel calls, Java 8/17, Undo and evidence tampering.
- Timed candidate fixed in advance: ordinary Apply of `InputOutputByteTableCodingLoop`, the upstream default. The other four transformed sources are qualified for correctness, without extrapolating the measured speed to their compiled classes.
- Compare against all 12 originals and report the strongest original separately for every geometry. The candidate is never compared only with a slow source order.

| Case | Data | Parity | Bytes per shard | Offset |
|---|---:|---:|---:|---:|
| calibration | 17 | 3 | 200000 | 0 |
| small_holdout | 17 | 3 | 4096 | 7 |
| large_holdout | 10 | 4 | 1048576 | 13 |
| new_holdout | 6 | 2 | 65537 | 11 |

Three fresh JVM forks per original/candidate/geometry. Retain the old frozen original order, add the new geometry in variant/fork order, shuffle with seed 4711, and keep the candidate adjacent to its corresponding original with alternating order. Each fork records its first complete encode before any other encoder invocation, including allocation and first-call/JVM costs. It then verifies against an original class path, warms for 400 ms and measures three windows of at least 250 ms. Four input-buffer sets rotate; input construction and correctness checks are outside the measured windows. Repeat-call allocation includes the private 512-int scratch and the upstream encoder's allocations.

Cold timing includes preparation and first execution; it does not isolate a pure preparation microbenchmark. The original implementation has the same first-encode measurement. No amortization claim follows from three cold samples.

The child uses `-Xms512m -Xmx512m -XX:ActiveProcessorCount=2`. Source and compiled-class manifests identify the exact output. Raw forks retain every window and cold result; summaries use the median of the three per-fork aggregate throughputs. Range comparisons are descriptive, not confidence intervals. Existing historical measurements and the separately published Regelsuche SDK adapter numbers remain unchanged.

## Short confirmation after the complete campaign

The first campaign overlapped other project build activity on the shared executor. Before the confirmation, those JVM builds were paused. The production implementation and driver remain unchanged. The complete campaign's weakest gain was the new geometry; its strongest original was `OutputInputByteTableCodingLoop`. Confirm only these two arms with three fresh forks each, alternating original/candidate, candidate/original, original/candidate. Keep all six cold and repeated-call results and both class manifests. This checks the specific load concern without rerunning or selecting among the entire inventory again. Enable with `-Dsandbox.math.backblaze.preparedConfirmation=true` alongside the prepared candidate and applied timing options.
