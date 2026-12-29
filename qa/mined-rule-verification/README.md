# Review a mined arithmetic edit with TriggerPattern and Regelsuche

A changed line can support a pattern that reproduces a bug perfectly. This
read-only check asks two different questions about the same candidate.

1. Can [Mining's verifier](../../sandbox_mining_core/src/main/java/org/sandbox/mining/core/candidate/CandidateVerifier.java)
   tie the supplied spans to one local diff hunk and make exactly one
   TriggerPattern replacement? It recompiles the examples with JDT, compares
   the complete resulting syntax tree and rejects a match on the negative case.
2. Does Regelsuche independently produce the same expression for the original
   Java calculation and verify it again under `PRESERVE_JAVA`? The [reviewer](ArithmeticReview.java)
   translates both JDT expressions into typed SDK expressions and checks the
   actual proposed output before accepting the verification result.

[example.json](example.json) is a synthetic local fixture. No external repository
or model is called. [factor.hint](factor.hint) is the corresponding draft for
inspection. The tests check that it agrees with the JSON. Do not install the
draft automatically. An individual match is insufficient evidence for every
future use of a generalized rule.

## Run locally

Use Linux, Bash, JDK 25, `unzip`, `sha256sum` and the unpacked Sandbox CLI
1.3.12. Point `CLI_HOME` at the directory containing `plugins`. Set `CONSOLE`
to `junit-platform-console-standalone-6.1.3.jar` and `ANNOTATIONS` to
`error_prone_annotations-2.48.0.jar`. From the repository root run the tests
and then review one file.

```bash
q=qa/mined-rule-verification
bash "$q/run.sh" "$CLI_HOME" "$CONSOLE" "$ANNOTATIONS"
bash "$q/run.sh" "$CLI_HOME" "$CONSOLE" "$ANNOTATIONS" "$q/example.json"
```

The launcher builds only the necessary mining classes, uses the released
TriggerPattern runtime and verifies the checksum of the bundled Regelsuche
0.5.5 SDK. Its temporary files are removed at exit. Only `VERIFIED_EXAMPLE`
returns a successful review. When checking a stored candidate, replace
`example.json` with its path. No approval, promotion or source edit is performed.
The input hunk is checked for consistency. Fetching or authenticating the
original commit remains a separate step.

## Scope and negative controls

The supported example has one method, three final primitive `int` parameters
and one return expression over those parameters using binary addition,
multiplication and parentheses. The surrounding source must stay unchanged.
A missing proof, unsupported shape or different optimizer output leaves the
edit unverified. A different result is not necessarily a counterexample.

The 13 tests include a wrong file, a partial return expression, a missing
hunk, an overbroad rule and seven negative Java examples. They cover floating
point, mixed widths, boxed arithmetic, volatile reads, increments, method calls
and an inconsistent repeated operand. One mutation deliberately changes the
expected output and rule to `x * (y * z)`. The mining replay agrees with this
erroneous edit. The SDK comparison returns `DIFFERENT_EDIT`.

This optional review leaves normal mining and cleanup dependencies unchanged.
It establishes no performance claim.
