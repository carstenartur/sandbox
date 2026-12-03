# Sandbox 1.3.11 — release notes

The cleanup Maven plug-in can process ordinary Maven projects with their source roots, compiler settings and resolved dependencies. It also supports m2e project metadata and existing Eclipse workspaces. Check and diff preview edits in memory and preserve source bytes and modification times. [#1922](https://github.com/carstenartur/sandbox/pull/1922)

- The mining CLI and commit miner join the public Maven artifacts as `io.github.carstenartur:sandbox-mining-cli` and `io.github.carstenartur:sandbox-mining-core`. Each publishes a library JAR with transitive dependencies and a runnable `all` JAR. [#1923](https://github.com/carstenartur/sandbox/pull/1923)
- The encoding cleanup preserves `PrintWriter` constructors and the encoding of supplied writers. Regression tests compile the original and transformed Java with strict diagnostics. [#1924](https://github.com/carstenartur/sandbox/issues/1924)

## Mathematics cleanup

The mathematics cleanup uses Regelsuche 0.5.4 from Maven Central. [#2049](https://github.com/carstenartur/sandbox/pull/2049)

Two independently selectable options are off by default.

- `cleanup.mathematics.tableLoopInterchange` can reorder loops in table-based Reed–Solomon encoders. Enable it when the input and table rows remain stable and the caller has exclusive access to the output rows throughout the call. Where the selection permits, the cleanup extracts a private static kernel. The original loop handles inputs that fail the runtime guard. On the pinned Backblaze revision, four of twelve encoders changed. The fastest generated and original throughput ranges overlapped at all three measured geometries. [Backblaze protocol and measurements](https://github.com/carstenartur/sandbox/blob/a0fbb59c522e766e01535f3beb63d442f9189b98/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/README.md)
- `cleanup.mathematics.rootObserverGuard` can simplify a caller that consumes a quadratic-extension root. The cleanup checks the producer and its effects in the source. The generated guard compares downstream observations and falls back to the original path if they differ. The raw root method keeps its exact-coordinate contract. On the pinned Bouncy Castle G2 source, the qualification profile uses 3,000,000 work units. In the historical comparison with the exact-coordinate rewrite, the observer allocated 4.77% fewer bytes per hash and 3.76% fewer per signature. The timing measurements did not resolve a speedup. The Bouncy Castle 1.85.2 archive predates this G2 method. [G2 qualification and source identity](https://github.com/carstenartur/sandbox/pull/2015) · [Hashing and signing measurements](https://github.com/carstenartur/sandbox/pull/2011)

[Previous release notes for 1.3.10](https://github.com/carstenartur/sandbox/blob/v1.3.10/release_notes.md)
