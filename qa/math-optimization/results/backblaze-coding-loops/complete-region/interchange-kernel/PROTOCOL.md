# Qualifying the extracted guarded kernel

Run the [guarded-interchange protocol](../interchange/PROTOCOL.md) on each of the
twelve upstream encoders, under both Java profiles. Preserve the previously
timed inline Java sources and throughput as a separate [reference](https://github.com/carstenartur/sandbox/blob/22e55d67b353dbd0c54a3ab3b5b02c60543c494d/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange/README.md).
The option, SDK, upstream revision, geometries, timing windows and fork
ordering are the same as in that protocol.

Record both upstream and ordinary Apply source hashes for every changed
class. Report four accepted source regions and eight text edits. Each checked
region needs a call-site replacement and a helper-declaration insertion.
For branch selection, parse a separate copy of the actual Apply source
and identify the private static method called by its fast branch. Instrument
the entry to that kernel and the original fallback. Valid disjoint shards
must reach the kernel. Aliased or malformed rows and thousands of one-byte
outputs must reach the fallback. Compile and time the ordinary, uninstrumented
output. The two Java profiles must produce identical source hashes.

Report each of the four candidates against its own original, the upstream
default and the fastest of all twelve original implementations measured in
the same run. The earlier [layout pilot](https://github.com/carstenartur/sandbox/blob/22e55d67b353dbd0c54a3ab3b5b02c60543c494d/qa/math-optimization/results/backblaze-coding-loops/complete-region/interchange-kernel/pilot/README.md) used a hand-extracted copy
of the fast block. Its two warm-up profiles motivated this qualification.

New timing runs also record the complete Java 21 benchmark class paths under
`timing/`. Each arm writes `original-classes-{before,after}.sha256` or
`applied-classes-{before,after}.sha256`. Every line contains the SHA-256 of
one class file and its relative POSIX path, sorted by path and separated by
two spaces. The inventories include the benchmark driver. The harness writes
the first manifests before launching any child JVM, writes the second after
the forks and requires byte-identical manifests before publishing the timing
summary. Historical runs retain their original evidence.
