# Combined Java source adapter qualification — 2026-12-11

This is functional qualification of the combined private-array, Barrett and scalar
binary-field source adapters with the refreshed shared Regelsuche SDK. It does not
establish a JVM speed or allocation improvement.

## Frozen source

- Public source commit: [`2c4986f5b66a9f423f17f5b8530fac11dbd7400d`](https://github.com/carstenartur/sandbox/tree/2c4986f5b66a9f423f17f5b8530fac11dbd7400d).
- Source tree: `1930a9efce241bdc9629e87a655ecdc53d5b3dbf`.
- The local tested commit `b1dbc94073b99e57ce0c5a890581e6339a5fbcda`
  has exactly that tree. The public commit has different Git metadata, not different
  file contents.
- SDK source: `carstenartur/Regelsuche@d6187057d41058ffcc3994156e245424524ca775`.
- Qualification JVM: Java `25.0.5+8`; Maven `3.9.16`.

The source snapshot precedes this evidence-only addition. Production changes remain
separately reviewable; this combined audit branch is not a large integration PR.

## Result

| Inventory | Result |
|---|---:|
| Expected standalone test classes | 178 |
| Completed test classes | 178 |
| Test cases reported | 1,591 |
| Passed | 1,574 |
| Failures | 0 |
| Errors | 0 |
| Conditional upstream cases skipped | 17 |

`test-inventory.csv` enumerates every class and its complete JUnit result. The class
set was compared with the default Surefire test-name patterns in the freshly
compiled test output. There are no missing or additional classes. The optional
upstream cases need their separate opt-in qualification; they are not counted as
passed here.

## Execution and recovery

The complete inventory was executed across several Maven invocations, with an
independent test JVM per class. This is not a claim that one uninterrupted full
suite invocation succeeded.

Longer local executions received external SIGKILLs. One execution session also
disappeared without a final runner record. Completed JUnit reports were retained,
and each recovery selected exactly the classes that had not completed. The final
inventory contains no failing test report. All interruption logs are preserved in
the archive; the available evidence does not establish the cause of the kills.

The final recovery used a smaller Maven parent process:

```text
MAVEN_OPTS=-Xmx256m -XX:ActiveProcessorCount=2
-DreuseForks=false -DforkCount=1
```

The test-fork heap, product search budgets, timeouts, compiler policy and assertions
were unchanged. Six classes (54 tests) passed before the first offline packaging
attempt reported missing standard Maven plugin dependencies. The next normal
online `verify` invocation resolved those dependencies. That group and the final
three offline groups completed `verify` successfully. No successful test class was
repeated to obtain a different result.

The archive contains the exact commands and class partitions, the interruption and
recovery logs, all final JUnit XML/text reports, the original complete-inventory
plan, and the final source/inventory check. The public and local source trees were
checked for equality before the report was written.

## Reproduction

Use Java 25 and the repository's SDK bootstrap instructions for the pinned SDK,
then run the ordinary standalone Maven qualification from the frozen source:

```sh
mvn -f qa/math-optimization/pom.xml \
  -DreuseForks=false -DforkCount=1 clean verify
```

A machine with enough resources can run that command continuously. The archived
recovery commands are provided for audit, not as replacements for repository CI.
Native Eclipse/Tycho and actual Bouncy Castle opt-in qualification remain separate
gates. No release or broad performance conclusion follows from this functional
inventory alone.

See `qualification-summary.json` for the machine-readable source identities and
`SHA256SUMS.txt` for the retained evidence hashes.
