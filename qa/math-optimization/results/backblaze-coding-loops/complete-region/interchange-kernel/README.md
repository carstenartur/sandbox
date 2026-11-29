# Backblaze table-kernel qualification

At Backblaze revision `d3c481dc69471e0c47ff6f67f33d53bde941675e`, four of the twelve original implementations produced guarded private kernels. Across three geometries and 144 fresh JVM forks, eight candidate-to-original comparisons had higher disjoint fork ranges and four overlapped. The fastest original and fastest generated ranges overlapped at all three geometries.

[Reproduction protocol](PROTOCOL.md) · [Input and output source hashes](sources.tsv) · [Pinned full report, raw fork measurements, generated patch and environment](https://github.com/carstenartur/sandbox/tree/981fd4afce1e589e387c969658070590c149daa7/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/)

The archived timing series predates runtime class manifests. Fresh runs record the actual Java 21 class trees before and after timing.
