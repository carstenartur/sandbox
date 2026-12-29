# Your build is green. Are you still running the same tests?

A team ports two JUnit 4 classes to Jupiter. All three original tests passed.
Four pass after conversion. Where did the fourth come from?

The base class declares `inheritedCase`. Both subclasses add one test of their
own. Only `Leaf` has a custom runner that excludes inherited tests. When the
runner disappears, Jupiter discovers the inherited method on both subclasses.
No assertion failed. The extra invocation could still allocate another
workspace or repeat an expensive fixture.

## Run the experiment

Use JDK 25, the standalone JUnit Platform console JAR 6.1.3 and the
[Sandbox 1.3.12 CLI distribution](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12).
Set `CONSOLE` to the JAR and `CLI` to the unpacked CLI directory.
Run the [example](../../qa/demos/junit/DiscoveryDemo.java) from the repository root in Bash.

```bash
out=$(mktemp -d)
support=("$CLI"/plugins/org.sandbox.junit.migration.support_*.jar)
test "${#support[@]}" -eq 1 && test -f "${support[0]}" || exit 1
cp="$CONSOLE:${support[0]}"
javac -Xlint:all -Werror -cp "$cp" -d "$out" qa/demos/junit/DiscoveryDemo.java
java -cp "$out:$cp" DiscoveryDemo
```

| Discovery | Leaf | Sibling | Passed |
| --- | --- | --- | ---: |
| JUnit 4 with the local runner | own | inheritedCase, sibling | 3 |
| Jupiter without the policy | inheritedCase, own | inheritedCase, sibling | 4 |
| Jupiter with the Sandbox marker | own | inheritedCase, sibling | 3 |

The demo models the original policy with a small local runner and includes
the real Sandbox support JAR throughout. The final leaf carries
`@org.sandbox.junit.jupiter.IgnoreInheritedTests`. The JAR registers a
[Platform discovery filter](../../sandbox-junit-migration-support/src/main/java/org/sandbox/junit/jupiter/InheritedTestsFilter.java).
Removing the marker from the last leaf causes the demo's inventory check to fail.

## Choose the boundary of the migration

[In the pinned JDT UI checkout](../qa/eclipse-community-java-modernization.md#replay-the-inherited-test-policy)
37 sources explicitly pair the inherited-test marker with the custom runner.
A small support library preserves this particular policy. A one-off runner
with project-specific side effects may be easier to port directly.

Before converting a second group, review the first group's new, missing,
duplicated and skipped invocations. Two passes can still mean one method
ran twice while another disappeared. Keep the engines, selection and source
revision with the reports. Review parameter names explicitly. Finally, break
an assertion on purpose in a disposable copy. Counting a test cannot tell you
whether it still checks the same contract.

Try the [inventory verifier](https://github.com/carstenartur/sandbox/tree/5732d0e25299d544ff085673c71a22c6e30b6f60/qa/migration-verifier)
or review the [six migration cases](https://github.com/carstenartur/sandbox/tree/cfc26ca0323e10aa6057224ff14389c51303a772/qa/tool-comparison).
