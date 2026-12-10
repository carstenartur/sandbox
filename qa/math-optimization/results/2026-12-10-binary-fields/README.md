# Current binary-field qualification, 2026-12-10

Two generic capabilities are implemented and source-qualified: fixed exponent 254 with linear byte-field squaring, and computed eight-lane byte-field packing. Both produced actual current Bouncy Castle candidates through ordinary Sandbox Analyze/Apply/Undo. The complete-consumer measurements do **not** establish a time improvement: all ten baseline/candidate 99.9% confidence intervals overlap. Computed packing remains explicitly opt-in and its Bouncy Castle patch is an experimental candidate.

## Identity and correctness

- Upstream: `bcgit/bc-java`, commit `156bb51e412b7a2d087282b0fd53c2122a2653ef`.
- Runtime: Eclipse Temurin 25.0.5+8-LTS; source target: Java 8; JMH 1.37. The reported CPU model was AMD EPYC 9V74 80-Core Processor.
- Regelsuche source: `a228b733c54fe1e857452165db01707998e5c0bd`. Sandbox source: `90685fae3e76a319d2bf6ee4f40799b91a4db039`, including primitive and consent predecessors.
- Exact source digests, candidate commits, file digests, JVM parameters and the 36 passing focused JUnit tests are recorded in [receipt.json](receipt.json). The direct Bouncy Castle candidate tests passed 2/2; its existing complete Shamir suite passed 14/14.
- Primitive arithmetic: both byte fields, every byte base and exponent, out-of-range signed `int` bases, zero inverse, full Shamir reconstruction and share division. The inverse schedule has seven linear squares and four products instead of eight generic squares and seven products.
- Computed packing: all 65,536 scalar/value pairs, independent polynomial encoder and syndrome oracles, current 30/32/58 parity sizes and tails, high `int` bits, signed bytes, null/short arrays, aliases, original-byte recurrence, complete KEM and invalid-ciphertext comparisons at all three strengths.
- Source proof: renamed kernels, source effects, input masks, regenerated helper arithmetic, changed bounds, alias guards and carried bytes are covered by negative tests. Existing `GF256AES.mulFx8` is reused after its body and reduced-doubling helper are independently decoded. Admission follows source bodies and bindings independently of names.

## Complete Shamir reconstruction

Three JVM forks, three warmup iterations and five measured iterations per fork, 300 ms each, one thread and GC allocation profiling. The workload is the whole `getSecret()` call for a 32-byte secret. Numbers below are means with JMH 99.9% confidence intervals in microseconds. Negative mean change means a lower observed time; it is not a demonstrated speedup.

| Field | Shares | Original µs [CI] | Generated µs [CI] | Mean change | B/op original → generated |
|---|---:|---:|---:|---:|---:|
| AES 0x11b | 3 | 2.263 [1.852, 2.674] | 1.838 [1.708, 1.967] | -18.8% | 248.05 → 248.04 |
| AES 0x11b | 16 | 16.311 [14.931, 17.692] | 15.104 [13.516, 16.691] | -7.4% | 928.39 → 928.36 |
| RSA 0x11d | 3 | 2.066 [1.869, 2.264] | 1.828 [1.698, 1.958] | -11.5% | 248.05 → 248.04 |
| RSA 0x11d | 16 | 16.625 [13.488, 19.762] | 15.552 [14.238, 16.866] | -6.5% | 928.39 → 928.37 |

All four observed means are lower; allocation is unchanged. The intervals overlap, so the supported result is a checked arithmetic reduction and exact complete-consumer behavior, with inconclusive time measurements.

## Complete HQC encapsulation and decapsulation

Three JVM forks, three one-second warmup iterations and five one-second measured iterations per fork, one thread and GC allocation profiling. The common `HqcWorkspaceBenchmark` runs full public KEM endpoints after deterministic key setup. This baseline retains the original GF2x allocation behavior; no scratch-workspace candidate was included. Other collaborating builds were paused during this run.

| Endpoint | Strength | Original µs [CI] | Packed µs [CI] | Mean change | B/op original → packed |
|---|---:|---:|---:|---:|---:|
| encapsulate | 128 | 794.102 [757.910, 830.293] | 819.631 [764.148, 875.114] | +3.2% | 187918.4 → 187917.1 |
| encapsulate | 192 | 2365.482 [2284.975, 2445.990] | 2454.450 [2318.517, 2590.383] | +3.8% | 443862.4 → 443866.4 |
| encapsulate | 256 | 4864.817 [4736.912, 4992.722] | 4902.399 [4736.725, 5068.074] | +0.8% | 1002115.1 → 1002115.2 |
| decapsulate | 128 | 1231.349 [1180.990, 1281.708] | 1216.021 [1155.501, 1276.542] | -1.2% | 271424.8 → 271424.7 |
| decapsulate | 192 | 3506.614 [3180.618, 3832.610] | 3456.730 [3300.031, 3613.428] | -1.4% | 634478.3 → 634473.1 |
| decapsulate | 256 | 7399.239 [7135.342, 7663.135] | 7569.445 [7196.888, 7942.001] | +2.3% | 1442972.6 → 1442982.8 |

The mean changes are mixed, and every interval overlaps. The generated loops allocate no new arrays, but no complete-call allocation saving or time improvement was observed. This is a reason to keep the implementation available for explicit qualification without recommending the current HQC candidate as a performance improvement.

## Reproduce and inspect

- [Primitive source qualification and benchmark](../../BINARY_FIELD_CURRENT.md).
- [Computed packing qualification, caller contract and benchmark](../../COMPUTED_BYTE_PACKING_CURRENT.md).
- [Raw Shamir JMH JSON, gzip](shamir-jmh.json.gz) and [raw HQC JMH JSON, gzip](hqc-jmh.json.gz); [compact numerical values](metrics.json).
- [Exact primitive Bouncy Castle patch, gzip](polynomial.patch.gz), candidate commit `9696a529aa782aff821fd93fccd3276a6f196a6c`.
- [Exact HQC Bouncy Castle patch, gzip](reed-solomon.patch.gz), candidate commit `5d50df2c11b2d0fd394c0ae7c44f1729bb9a3a9b`.

The patches include targeted JUnit tests. They were generated from the pinned source by the checked adapters and compiled and tested as separate Bouncy Castle candidate commits. Decompress with `gzip -dc` and inspect or apply to the pinned upstream commit. The candidate patches remain subject to performance and upstream review.

Apply [polynomial-tests.patch.gz](polynomial-tests.patch.gz) after the primitive candidate and [packed-tests.patch.gz](packed-tests.patch.gz) after the packed candidate to register their new tests in the normal upstream `AllTests` suites. These packaging follow-ups leave the measured production code and the historical raw evidence unchanged.

Arithmetic uses fixed masks and shifts without operand-indexed tables. This is a source-level property; these tests and timings are not a proof of machine-level constant-time behavior. No speedup is inferred from kernel operation counts alone.
