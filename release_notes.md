# Sandbox 1.3.12 — release notes

Sandbox 1.3.12 updates the tested Eclipse baseline to **2026-12 / Platform 4.42**, using **Java 25**, and consumes **Regelsuche 0.5.5 from Maven Central**. The mathematics runtime receipt binds the seven runtime JARs and their published POMs to the Regelsuche release source. [Baseline](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/.github/copilot-instructions.md) · [Runtime qualification](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/sandbox_math_cleanup/lib/qualification.json)

## Cleanup correctness and installation

- Fix array-stream import collisions exposed by Bouncy Castle qualification. [Change](https://github.com/carstenartur/sandbox/commit/201afa278c5dcaf65357fed1b0fd98d34ff9433a)
- Preserve cleanup safety when Java bindings are missing or incompatible, and retain Charset-based rewrites without introducing resource-diagnostic regressions. [Binding safety](https://github.com/carstenartur/sandbox/commit/8e608f1d78b1e7543b8d38d3c540d1e01cac6bb8) · [Charset and resource diagnostics](https://github.com/carstenartur/sandbox/commit/68ca60dac6ab28d2b371c53a6f2e0f6cc8985adc)
- Keep Maven source roots stable during the initial Oomph import. Publish PDE manifest changes before waiting for classpath updates. Installation verification now follows Oomph's native Finish/restart/resume path after a successful manual p2 update. [Source roots](https://github.com/carstenartur/sandbox/commit/5901f313662197c4cbbde723ba7c2a1571d3d8e4) · [PDE updates](https://github.com/carstenartur/sandbox/commit/4e38f58ee4c579f5e435ac67dc84ce24e7694fec) · [Installer restart](https://github.com/carstenartur/sandbox/commit/1812c050e0164ebfba53e20b408e0d9534a3e587)

## Mathematics cleanup

The ordinary Java cleanup extends its source-checked mathematics integrations for modular fixed powers and immutable public-exponent portfolios. Existing shared polynomial denominator rewrites now use budgeted SDK certificates and stronger replay; repeated immutable expressions can match across whitespace and comment differences. Candidate ranking accounts for the original Java operations and removed modular boundaries. Complete private static Barrett helpers can be recognized when their correction branches and input bounds are proved from source. Mathematical verification, independent Java replay, runtime guards and the final cost gate remain required; these changes do not imply a general JVM speedup. [Supported source fragments and limits](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/sandbox_math_cleanup/GENERIC_CHECKED_PLANS.md)

### Private temporary arrays

The new `cleanup.mathematics.privateArrayStorage` option enables bounded reuse of proven private loop-local `int`/`long` scratch arrays and conversion of independent array accumulator lanes to typed scalar locals.

The option is **off by default and excluded from Select All**. It explicitly permits changed allocation-failure behavior; ownership, access order, ordinary effects and the supported loop shape must still be proved. This is not a general ownership analysis, and it does not qualify arbitrary recursive Bouncy Castle workspaces. [Contract and examples](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/sandbox_math_cleanup/GENERIC_CHECKED_PLANS.md#private-primitive-scratch-arrays)

### Packed byte-table outputs and optional reuse

Two additional settings are **off by default**:

- `cleanup.mathematics.packedTableOutputs` packs two to four independent byte-table outputs. It requires the existing `cleanup.mathematics.tableLoopInterchange` opt-in.
- `cleanup.mathematics.reusePackedTablePlan` additionally retains one immutable packing snapshot per generated helper. It requires both settings above.

Inputs, coefficients and lookup arrays must remain stable during each call, and output arrays must be exclusively owned. Snapshot reuse checks the selected contents on every call, supports changes between calls and retains no caller arrays. Its static payload is bounded by **321 KiB per helper**, plus object overhead; each call also uses a private **512-int scratch buffer**. Concurrent preparation can temporarily retain additional snapshots. Bounds and alias failures keep the original fallback behavior, including partial writes and exceptions. Generated application code uses JDK types only. [Full contract](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/sandbox_math_cleanup/GENERIC_CHECKED_PLANS.md#optional-packed-table-outputs)

The committed Backblaze qualification measures the actual ordinary Apply output against all twelve original implementations. Repeated complete encodes on four fixed geometries achieved 1.732–2.916× the strongest original throughput on the tested shared x86_64 host; a separate confirmation of the weakest case measured 1.615×. The small cold first call was slower. These measurements do not establish a universal speedup or crossover point. [Protocol, raw measurements and limitations](https://github.com/carstenartur/sandbox/blob/f2a5f81e64e2244fd6716dd5d784d785ee0142fe/qa/math-optimization/results/prepared-packing/README.md)

[Previous release notes for 1.3.11](https://github.com/carstenartur/sandbox/blob/v1.3.11/release_notes.md)
