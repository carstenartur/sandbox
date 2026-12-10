# SNTRU private streaming: conditional experiment, general rewrite rejected

The candidate preserves all five SHA-512 constructions and all five `ANY`
constraint checks of complete SNTRU encapsulation. It replaces concatenated
input buffers at four sites whose arrays are allocated privately in the
caller. The first hash of `publicKey.getEncoded()` retains its original
snapshot helper. No repeated digest is eliminated.

**The unrestricted source substitution is rejected.** A legal installed
policy can inspect the changed helper frame and throw on its new name. The
complete-KEM qualification exhibits this difference for every one of the six
parameter sets. Preserved call counts and private input arrays do not suffice
to prove equivalence of arbitrary callbacks.

## Functional qualification

Reference: `bcgit/bc-java@156bb51e412b7a2d087282b0fd53c2122a2653ef`.
`JavaCurrentSntruCandidateTest` obtains the pin through JGit, applies the
portable patch and compiles the candidate, bridge and tests using Java 8
compatibility. It compares independent class loaders with the same baseline
core binary. The Maven test passed with:

- Six BC JUnit tests, including private chunk boundaries, callback mutation,
  changed helper frames and mutable `LongDigest.K`.
- Six parameters: sntrup653, sntrup761, sntrup857, sntrup953, sntrup1013,
  sntrup1277.
- Twelve complete deterministic keygen/encaps/decaps comparisons, each also
  comparing three altered ciphertexts and their implicit rejection outputs.
- Thirty throwing-policy comparisons, covering all five constructor/check
  positions for every parameter, including exception identity in each run.
- Six borrowed-public-encoding cases, where the first callback mutates the
  array returned by an overriding `getEncoded()`; retaining the original
  snapshot is necessary and succeeds.
- Six frame-observation cases whose baseline/candidate outputs deliberately
  differ. This is a rejection witness, not a tolerated equivalence failure.

The new tests are registered in NTRU Prime's and lightweight crypto's
`AllTests`. Production `Utils` already contains casts and compound arithmetic
that trigger current javac lint; that source compilation excludes only
`options`, `cast` and `lossy-conversions`, with other warnings treated as
errors. The new tests and bridge compile with all warnings except obsolete
Java 8 option warnings treated as errors.

## Complete encapsulation measurement

The generic `CompiledCallBenchmarkRunner` measures the public
`generateEncapsulated` operation using a prepared public key and 16
deterministic random streams per parameter. Return handling obtains both the
secret and ciphertext, and combines them into an observed byte array. Both
sides run under the default policy in separate platform-parent class
loaders. Each JMH trial checks all 16 output pairs and input immutability,
and binds compiled classpaths and prepared inputs by digests.

The measurements below are conditional on that ordinary policy. They do not
reverse the rejection of a general callback-preserving rewrite.

| Parameter | Original µs | Candidate µs | Time change | Original B/op | Candidate B/op | Allocation mean change |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| sntrup653 | 208.01 ± 10.40 | 216.10 ± 15.17 | +3.89% | 44,201 | 42,822 | -3.12% |
| sntrup761 | 243.78 ± 8.54 | 245.20 ± 10.48 | +0.58% | 50,446 | 48,878 | -3.11% |
| sntrup857 | 281.11 ± 9.24 | 293.57 ± 20.11 | +4.43% | 56,567 | 54,812 | -3.10% |
| sntrup953 | 339.66 ± 26.89 | 346.01 ± 17.02 | +1.87% | 62,903 | 61,014 | -3.00% |
| sntrup1013 | 369.68 ± 22.11 | 403.12 ± 59.52 | +9.05% | 67,028 | 65,113 | -2.86% |
| sntrup1277 | 526.74 ± 25.86 | 534.48 ± 40.74 | +1.47% | 83,816 | 81,087 | -3.26% |

Every time interval overlaps its reference, and all time means are higher.
The approximately 3% allocation reductions also have overlapping intervals.
This short local run therefore establishes no complete-call speedup or
allocation improvement. The candidate remains unselected, even under the
restricted policy; the uncertainty and negative evidence are retained.

The local run uses Java 25.0.5, JMH 1.37, two forks, three 500 ms warmups and
five 500 ms measurement iterations per method. The team paused heavy
compilation during this window. `measurements.json` retains time and
allocation intervals; raw per-fork data and logs are in `evidence.zip`.
No claim is made for another JVM, CPU, policy implementation, key distribution
or for key generation throughput.

## Why further digest reuse remains blocked

`LongDigest.K` is a package-visible final reference to mutable contents. A
callback can change one entry between otherwise equal SHA-512 invocations;
the executable test obtains different hashes. Eliminating the second digest
while merely replaying its constructor/check would therefore be incorrect.

The extractor has a separate source dependency: it changes `encR` through
`updateDiffMask` before its second apparent hash occurrence. The second hash
must observe that changed value on implicit rejection. An array's identity
or a repeated textual expression does not establish a stable snapshot.

A future generic rule must prove stable complete state, ownership and the
actual observation contract. The source adapter's closed effect checks
reject opaque frame observers rather than using a SHA-512 name or source
hash as a purity exception. These experiments retain the useful restricted
candidate and the counterexamples as separate evidence.

## Reproduction and identities

The portable fixture and Maven command are in
[`fixtures/current-sntru`](../../fixtures/current-sntru/README.md).
The test writes original/candidate source and class receipts, six sets of
prepared inputs and bridge classes under
`qa/math-optimization/target/current-sntru-candidate`.
Use the generic compiled runner with bridge classes
`CurrentSntruCalls$P653`, `$P761`, `$P857`, `$P953`, `$P1013`, `$P1277` and the
matching prepared-input directory. Always give a fresh output filename and
honor the shared JMH lock.

`provenance.json` records the local BC and Sandbox commits, source/binary
hashes and the exact eligibility decision. `evidence.zip` contains raw JMH
records, invocation receipts, qualification receipts, compiled overlays and
prepared inputs. The upstream MIT license is included. `evidence.sha256`
binds the archive; absolute classpath paths are historical measurement
receipts and are regenerated in another workspace.
