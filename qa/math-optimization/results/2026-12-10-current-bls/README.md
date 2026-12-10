# Current limb-backed BLS: checked traces and measured candidates

The reference is Bouncy Castle `bcgit/bc-java` commit
`156bb51e412b7a2d087282b0fd53c2122a2653ef`. Its `Fp2Element` stores
Montgomery limbs in an `int[]`; historical proofs for the older BigInteger
representation do not establish this implementation's field laws.

## Findings and selection

The strongest measured candidate replaces the square root used by G2
**decompression**, after which the existing encoded sign bit selects the
observable root. It reuses the norm-root routine already present in the G2
hash implementation. Public `Fp2Element.sqrtOrNull()` keeps its original exact
root choice. A separate public-exponent window improves that public routine.

The following are complete consumer calls. Time is microseconds per call;
allocation is bytes per call. Each row has its own baseline measurement.

| Candidate / consumer | Original time | Candidate time | Original allocation | Candidate allocation | Decision |
| --- | ---: | ---: | ---: | ---: | --- |
| Window / decompress and recompress | 895.79 ± 38.78 | 653.44 ± 48.59 | 549,408 | 321,882 | Keep as manual candidate: time −27.05%, allocation −41.41% |
| Norm root / decompress and recompress | 890.39 ± 68.42 | 108.22 ± 9.20 | 549,418 | 17,202 | Highest priority: time −87.85%, allocation −96.87% |
| Norm root / initialize signer, update, verify signature | 8,729.55 ± 414.24 | 7,949.48 ± 604.25 | 9,215,065 | 8,675,951 | Allocation −5.85%; time estimate −8.94%, intervals overlap |
| Common denominator / hash 32 bytes and compress | 1,253.61 ± 105.39 | 1,181.01 ± 67.93 | 771,893 | 758,192 | Allocation estimate −1.78%; time and allocation intervals overlap |
| Common denominator / hash 256 bytes and compress | 1,258.84 ± 46.77 | 1,237.07 ± 59.98 | 771,003 | 757,665 | Allocation estimate −1.73%; time and allocation intervals overlap |

Errors above are the uncertainty reported by JMH. These are coordinated quiet
local measurements on one Java 25 Linux x86_64 environment, with two forks,
three 500 ms warmups and five 500 ms measurements per method. They do not prove
portable speedups. The signature verification row prepares its public key
outside the timed operation; signature parsing, message hashing, subgroup and
pairing work remain inside `verifySignature`.

The common-denominator allocation errors are approximately 14–15 KB per call;
its roughly 13–14 KB mean reduction is a hypothesis for a longer measurement,
not an established allocation benefit. Norm verification has separated
allocation intervals. The complete raw allocation intervals remain in the
evidence alongside the time intervals.

Two rejected candidates remain in the evidence:

| Exploratory candidate / consumer | Allocation change | Time estimate | Consequence |
| --- | ---: | ---: | --- |
| Exact ordered trace / decompression | +0.51% | +9.69% | Do not automatically expand the current 721-run specialization |
| Projective carry / hash 32 bytes, compared with common-denominator version | +7.85% | +14.97% | Do not select projective composition for this upstream implementation |

The exploratory runs overlapped compilation. Their timings are provisional.
The projective allocation increase and lack of an allocation benefit from the
ordered trace are retained rather than discarded. Window-only verification
also showed a provisional time regression despite lower allocation; no
whole-verification timing claim is made for that variant.

## Implemented generic capability

Regelsuche `OrderedPowerTrace` specializes the control of a binary power loop
without changing the original sequence of multiplication and squaring calls.
The final unused square is retained. The independent replay consumes the
original integer exponent and checks every call; it does not assume
associativity, purity, fresh objects, total methods, or absent aliases.

Sandbox binds this certificate to the actual Java loop, operands, identity
read, JDK exponent checks, unchanged fallback and compiled generated source.
Its ordinary `Analyze → Apply → Undo` lifecycle works for small accepted
specializations. Mutable, aliased, throwing and nonassociative renamed test
classes exercise that contract. Forged generated loops are rejected by source
replay, even after their envelope hashes are replaced.

Automatic selection allows at most 16 emitted run blocks across the public
constants. The generic cap is independent of library names and source hashes.
`MathematicalAnalysis.prepareOrderedPowerCandidates` exposes larger verified
candidates for explicit measurement. On the pinned current `Fp2Element`, this
entry produces one Apply/Undo region, compiles with Java 8 compatibility, and
preserves 35 exact roots and 32 signed G2 decompressions. Automatic analysis
reports `ORDERED_POWER_EXPANSION_LIMIT` and retains the original method.

Bounded source constant derivation now also supports exact JDK
`BigInteger.subtract`; an opaque similarly named helper remains ineligible.

## What the measurements do not certify

The four BC patches are manual experiment fixtures, not automatic certified
cleanup rules. No BC class name, method name or source hash is an eligibility
exception. The generic Montgomery schedule checker already proves its own
arithmetic model, but the complete Java limb implementation still needs a
source bridge proving word bounds, carries, modular interpretation, private
storage, aliasing and effects before field reassociation can be authorized.

The current norm helper has additional concrete source-shape gaps. A direct
source probe initially stopped at its `(P - 3) / 4` constant; generic constant
subtraction fixes that part. The scalar extractor next rejects branch-local
returns, and `P.subtract(c)` at the factory boundary needs the appropriate
canonicality argument. A public decompression-to-root substitution must also
prove the actual downstream sign observation and the complete factory and
class-initialization closure. The norm candidate now initializes the hash
class when first used by decompression. These steady-state measurements do not
measure that extra cold initialization cost.

The common denominator candidate shares the square of the SWU denominator
and uses the exact factor `H = x + (6 - 6i)` to obtain `H²` and `H³`. Its tests
independently compare the original coefficient tables, inverses and singular
case. The projective candidate carries a Jacobian point through addition and
cofactor work, but its additional allocation loses on this current backend.

## Source and test identities

| Local BC candidate commit | Change |
| --- | --- |
| `0aeb3352ec8fc0f5f111b2c9da5f7fce2918002f` | Public five-bit window, exact public root choice |
| `f20ef6f7dbd21350d6072f2cd822bfac82407038` | SWU CSE and common isogeny denominator |
| `6e3c0cd391cde4b7d97da09d15fe4d34950cd7df` | Norm root behind decompression sign selection |
| `374411dbf82a6606548b0e6610bc7a0a88bfa373` | Projective carry experiment, rejected for selection |

The linear BC branch contains all changes, while each measured overlay contains
only the production classes listed in `provenance.json`. In particular, the
norm comparison uses the original `Fp2Element`, and the projective comparison
uses the common-denominator candidate as its baseline. These details prevent
attributing another patch's improvement to the measured change.

`JavaCurrentBlsCandidateTest` obtains the exact upstream with the shared JGit
fixture, applies the checked-in patches, compiles each overlay and runs its BC
JUnit suites in isolated class loaders. It verifies 27 window tests, 12
denominator tests, 41 norm tests, 12 projective tests, and **54 tests for the
selected window + denominator + norm combination**. Existing upstream
serialization tests intentionally call deprecated convenience APIs; the
test compilations exclude deprecation warnings. Candidate production
sources use `--release 8 -Xlint:all,-options -Werror`.

## Reproduction

Build the pinned upstream core binary with Java 8 compatibility, excluding its
standalone benchmark sources. Keep its exact source and binary receipts.
Build/install the matching Regelsuche SDK, then run from the Sandbox root:

```sh
mvn -f qa/math-optimization/pom.xml \
  -Dregelsuche.version=0.5.5-SNAPSHOT \
  -Dsandbox.math.current.binary=/absolute/path/bc-base.jar \
  -Dsandbox.math.current.remote=https://github.com/bcgit/bc-java.git \
  -Dtest=JavaOrderedPowerCurrentTest,JavaCurrentBlsCandidateTest test
```

The Maven tests produce the original and checked ordered candidate under
`qa/math-optimization/target/current-ordered-power`, and the manual overlays,
source/class digests, functional counts, bridge classes and prepared inputs
under `qa/math-optimization/target/current-bls-candidates`.

Compile-time and runtime source dependencies must remain at the recorded
identity. For each desired comparison, invoke the generic existing-build
runner with the QA runtime classpath:

```sh
java -cp '<qa target/classes and dependencies>' \
  org.sandbox.math.qa.CompiledCallBenchmarkRunner \
  '<original classes and base jar>' \
  '<candidate classes, bridge classes and base jar>' \
  'CurrentBlsCalls$Decompress' '<prepared-input-directory>' '<new-output.json>'
```

Use `$Hash` with `hash32` or `hash256`, and `$Verify` with `verify`. Classpath
order is significant; overlays precede the bridge classes and base jar. The
runner refuses output overwrite and honors the shared JMH lock. It validates
all 16 prepared outputs and input immutability before timing, uses separate
platform-parent class loaders, and rechecks compiled classpath and input
digests at setup and teardown. Hashes establish freshness, not mathematical
correctness. The older `BlsBenchmark.VariantLoader` retains its existing fixed
cohort contract; this runner deliberately accepts arbitrary compiled
`Function<byte[], byte[]>` bridges for other code bases.

`measurements.json` contains the numeric summary, `provenance.json` the source
and bytecode identities, and `evidence.zip` all raw JMH JSON, logs, invocation
receipts, prepared inputs and functional qualification receipts. Absolute
classpath paths in the original receipts belong to that measurement; a new
workspace must regenerate its receipts. The `evidence.sha256` file binds the
archive. The four BC changes remain local manual candidates; publication and
integration of the generic SDK work are separate from these measurements.
