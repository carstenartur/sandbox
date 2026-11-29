# HotSpot kernel layout pilot

Two guarded Backblaze variants ran with the existing inline fast block and
with that same block moved to a private static Java method. The guard and
original fallback were byte-for-byte identical. All four experimental source
copies passed the differential checks for parity, mutable tables, aliases,
exceptions and preceding writes.

Five fresh JVMs per arm and profile measured the public encode call at
17 data and 3 parity shards of 200,000 payload bytes each. The short profile
used 400 ms of warm-up, the longer profile used 3 s. Both measured three
250 ms windows. Each ordinary/experimental pair ran adjacently with
alternating order on Linux CPUs 7 and 8, JDK 25.0.5+8, the same AMD EPYC
9V74 host, 512 MiB fixed heap and two active processors. All 70 forks
recorded valid parity. Each raw row carries one fork and all three measured
windows, with elapsed nanoseconds, number of complete encodes and allocated
bytes for each window. Load is the end-of-fork one-minute host load average.

| Source | Warm-up | Original MB/s | Inline Apply MB/s | Pilot helper MB/s | Paired median helper/inline | Positive pairs |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| ByteOutputInput | 400 ms | 285.2 | 237.4 | 541.5 | 2.47× | 5/5 |
| ByteOutputInput | 3 s | 267.8 | 254.7 | 542.4 | 1.99× | 5/5 |
| OutputInputByte | 400 ms | 574.0 | 370.5 | 555.6 | 1.42× | 5/5 |
| OutputInputByte | 3 s | 563.4 | 436.5 | 568.1 | 1.37× | 4/5 |

Both sources met the predeclared paired criterion in both warm-up profiles.
The upstream default medians were 552.9 and 586.7 MB/s. Its fork ranges
overlap all four helper ranges. These comparisons cover one runner and a
single shard geometry.

All four experimental hot helpers contain the same 174 bytecode bytes
(SHA-256 `258041e5b1d7c9b587f1ffcaded03853027c0e1944950474db32cfead496c2aa`).
In seven separate JVMs, HotSpot logs showed C2 normal-entry compilation
for each original, inline and extracted implementation. The two extracted
kernels reached C2 after 0.219 and 0.176 seconds. The compiled wrappers
retained the call. Compiled sizes in the log are full HotSpot nmethod sizes,
including the code and its metadata. The results establish a layout effect on these runs.
Attributing the change to a specific C2 pass would require further evidence.

[Fixed pilot rule](plan.txt) · [All measured windows](forks.csv) ·
[Fork medians and ranges](summary.csv) · [Paired ratios](paired.csv) ·
[Bytecode sizes and hashes](bytecode.csv) · [Representative disassembly](javap.txt) ·
[Compilation records](jit.csv) · [Inlining decisions](inlining.txt)

Run [Replay.java](Replay.java) from this directory on Linux with JDK 25.
Point `UPSTREAM` to the unchanged Backblaze checkout at
`d3c481dc69471e0c47ff6f67f33d53bde941675e`, select two available cores
and give the runner a new output directory.

```sh
"$JAVA_HOME/bin/java" Replay.java --java-home "$JAVA_HOME" --upstream "$UPSTREAM" --cpus 7,8 --output "$OUT"
```

The runner applies the stored inline patch, extracts the pilot method, compiles
all three arms and writes 210 measured windows to `$OUT/windows.csv` in the
recorded 70-fork order.
To reproduce the separate JIT observations, add `-XX:+UnlockDiagnosticVMOptions`,
`-XX:+LogCompilation`, `-XX:+PrintCompilation` and `-XX:+PrintInlining` to a
single invocation per arm with the 3-second profile. Run
`javap -classpath OUT/ARM/classes -c -p com.backblaze.erasure.CLASS` for the
complete disassembly of each replayed class, substituting the output path,
arm and concrete class name.
