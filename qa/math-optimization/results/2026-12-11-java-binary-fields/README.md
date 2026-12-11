# Scalar binary-field Java source qualification — 2026-12-11

This qualification uses the SDK source/artifacts in
[`qualification.json`](../../../../sandbox_math_cleanup/lib/qualification.json):
Regelsuche `d6187057d41058ffcc3994156e245424524ca775`, Temurin 25.0.5+8 and
Maven 3.9.16. It establishes a Java consumer of the ordinary checked scalar
`FIELD_*` optimizer, not a measured JVM or native Eclipse result.

## Qualified source path

`JavaBinaryFieldSource` proves complete same-class private static scalar helpers
by their AST structure and resolved bindings, independently of names. The bounded
polynomial multiplication loop and constant-exponent power loop use int values.
The shared mathematical core establishes irreducibility and square columns for
explicit polynomial low-bit representations of degrees 2–8. Ordinary integer
arithmetic does not acquire field semantics implicitly.

The existing mathematical opt-in is required. Existing selection, file work,
deadline/cancellation, candidate ranking, compiler warnings, Apply and Undo gates
are retained. Rendering calls the original proved multiplication/power helpers
or emits checked normalization masks and square-column expressions. Fresh Java
re-extraction and all three existing SDK semantic/trace proofs are mandatory.
No additional runtime dependency or library-name/hash selector is generated.

Parser/template/domain work is reserved from the original source account, with a
scope restricted to the remaining file work. Invalid emitted Java and failed
semantic replay retain their already-spent work. The fresh-AST alias is removed
even when replay fails. Computed packed/lane candidates remain unqualified.

## Checks

The final focused run compiled production and tests with Java 25, `-Xlint:all`
and `-Werror`. **45 tests passed, zero failures, errors or skips**, in 27.811 s:

| Suite | Tests | Purpose |
| --- | ---: | --- |
| `JavaBinaryFieldSourceRoundTripTest` | 11 | Source, actual Analyze/Apply/Undo, independent javac execution, boundaries and replay mutations |
| `JavaEmissionVerifierTest` | 13 | Existing complete-body and exception-preserving independent replay |
| `JavaCandidateRankingTest` | 8 | Existing source-aware cost/ranking behavior |
| `JavaBarrettSourceContractTest` | 5 | Source binding and reserved-work regression after the shared replay changes |
| `JavaBarrettSourceRoundTripTest` | 8 | Compiled source/runtime/Undo regression including the warning-clean fixture correction |

Reproduce the matched suites with the qualified Java 25 toolchain and exact
receipt artifacts:

```sh
./mvnw -o -f qa/math-optimization/pom.xml test \
  '-Dtest=JavaBinaryFieldSourceRoundTripTest,JavaEmissionVerifierTest,JavaCandidateRankingTest,JavaBarrettSourceContractTest,JavaBarrettSourceRoundTripTest'
```

The field fixtures independently compile original/generated application source
with `javac --release 17 -Xlint:all -Werror`, execute all field elements for
degrees 2–8, and include signed/high-bit inputs and the two degree-eight
polynomials 283 and 285. They exercise powers, inverse-or-zero exponents,
normalization, exponent zero, renamed helpers, composed inputs, multiple outputs,
nested helper-to-square emission and array reads. Mutation controls change actual
columns, source loop shape, masks, reduction polynomial, qualifiers and effects.
Low work and cancellation retain the original. The tests also keep the concrete
unused-private-helper and unused-array-capture compiler-warning counterexamples.

## Limits and interpretation

Java costs reflect the complete bound helper and actual emitted scalar structure.
They are advisory structural values, not JVM instruction counts or runtime/
allocation measurements. No source-specific measured speedup is claimed here.
The successful scalar source contract does not establish support for arbitrary
byte/limb kernels, reducible rings, dynamic exponents or missing source bodies.
`FIELD_PACK`, `FIELD_PACKED_MULTIPLY` and `FIELD_LANE` still lack a qualified Java
renderer. Existing optional table-output packing is a separate adapter.

Repository CI, native Eclipse qualification, a product release and full-workload
measurements must be reported with their own exact commit/artifact identities.
This focused qualification does not relabel old screenshots or performance data.
