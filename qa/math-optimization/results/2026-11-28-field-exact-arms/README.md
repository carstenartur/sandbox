# Exact exits within a joint-sign root program

The prototype avoided the second observer evaluation on 34 of 64 intermediate roots of the pinned Bouncy Castle G2 hash. All 32 public hash results had identical raw coordinates. Direct allocation counts found a further 0.60% reduction at that endpoint relative to the previously qualified observer. Neither complete public-call timing resolved a difference. The prototype runs on the research branch and is outside the 0.5.4 SDK and 1.3.11 Sandbox release candidates. [Baseline product and public-call measurements](../2026-11-28-field-observer/README.md)

## Java applicability of the prototype

This frozen research checkout predates the [subsequent admission proof for copied Java producer prefixes](https://github.com/carstenartur/sandbox/commit/b8c06ff90048b26119baf597786f38377f0837fb). Its Java adapter can accept a different program that observes its method frame, local class identity or implicit exception message. The mathematical two-contract exit comparison and the concrete Bouncy Castle measurements in this report remain scoped to their checked programs. Any broader Java integration requires the stronger producer-prefix, binding and initialization proofs. The corrected baseline independently regenerated the same measured Bouncy Castle observer classes.

## Certificate and Java replay

The Java adapter quotes one original field program, modulus and primality evidence. It requests independently checked certificates with the exact-pair and joint-sign observation contracts. An exit may use the exact result only when both programs have the same SSA prefix, compare the same pair of registers in the same order, and agree on the complete exit instructions, both coordinate registers and the character-normalization flag. The adapter considers each exit independently and charges structural comparisons, including the literal words. The existing SDK verifier already supports these two observation contracts.

The second evaluation is omitted only after the exact pair has been successfully materialized into the original product. If the factory throws, the guard takes its previous fallback. The independent Java replay checks the marker on the appropriate return, the coordinate order, the original local boolean and the originating factory. In the other 30 of 64 executions, the two observed raw inputs were distinct and converged to the same complete raw value. The square and alternate mapping branches respectively occurred 33 and 31 times.

Genuine proof tests cover both directions, with independently accepted programs that have only their equal or only their unequal exit in common. Other tests change the source identity, observation contract, guard registers, prefix, instructions, normalization, coordinate order, marker and returned boolean. The pinned source passed normal Apply, byte-identical Undo, whole-file fixed point, dependency invalidation and the 59 original upstream tests independently on each side.

| Artifact | SHA-256 |
| --- | --- |
| Source-bound observer identity | `e398cc8bcfe30667b78af287872bc16583dc4b8c841bbbc016fb1768c66c5bcc` |
| Prototype identity | `a66acafbb81ce06667f59d2ee686c325132372acd724b399945bfe4af04cbdba` |
| Previous observer Java source | `63268bb61219af73197610359d269b86411ef505d43cecf9d5b7cbdf1944b603` |
| Prototype Java source | `d1574a306ca46adff3adc788a5671430a2e607b36659821945eeaf1ae935d381` |
| Prototype class manifest | `e0316758dff692c1ee0cbe42dc0d95fc4bd5d56730e078ffb087634a93f645f7` |

## Public hash and signing calls

The two product variants used the same upstream source, key, prepared messages and benchmark bridge. Twenty-four JMH forks interleaved the two variants in six paired rounds per endpoint, with six one-second warm-up and six one-second measurement iterations. Timing varied considerably on the shared host, including one 126-ms signing iteration on the previous observer. All measurements are included. Both states' source, class and output checks ran around each trial. The GC profiler also counts trial teardown allocations in the final iteration. A separate counter measured only allocations on the calling thread around 64 operations, with 512 warm-up calls and eight measured blocks per endpoint per fork. Each pairwise interval uses six paired log ratios and five degrees of freedom, with nominal 95% coverage per endpoint. [All timed forks](measurements.json) · [Direct block counters](thread-allocations.json)

| Full endpoint | Previous observer µs/op | Prototype µs/op | Paired time change, 95% CI | Previous observer B/op, direct | Prototype B/op, direct | Paired allocation change, 95% CI |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 32-byte G2 hash | 1,471.51 | 1,039.23 | −25.31% [−50.80%, +13.39%] | 783,823 | 779,113 | −0.60% [−1.17%, −0.03%] |
| BasicScheme sign, fixed message | 6,752.60 | 2,422.98 | −34.61% [−73.91%, +63.90%] | 2,233,443 | 2,232,908 | −0.024% [−0.167%, +0.119%] |

The JMH GC profiler reported −1.17% [−2.67%, +0.36%] for the hash and −2.06% [−5.95%, +1.99%] for signing. The source-bound decision eliminates a second continuation and its temporary objects on the common exit. The direct estimate applies to these complete public operations on this corpus and VM.

To reproduce, qualify the [baseline commit](https://github.com/carstenartur/sandbox/commit/f1d609048862114e4d711d8db9daa0a060a634af) and this checkout against the pinned SDK and Bouncy Castle source. Use `BouncyCastleGuardedRootTest#completeMontgomeryObservationOnThePinnedCaller` in separate output directories. For each directory run the `generated` workloads and direct counter with the trial ordering and arguments recorded above. The compared source and compiled-class manifests are recorded in both original [JMH receipts](receipts/).
