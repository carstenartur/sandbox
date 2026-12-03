# Bouncy Castle cleanup qualification

## Intent and authorization

Carsten requested closing the gaps found in the 3 December audit: qualify all
registered Sandbox Java cleanups against Bouncy Castle, make the standalone
mathematics QA compilation fail on warnings, and stop treating partially parsed
corpora as complete qualification. The preceding proposal and this request
authorize implementation and verification using the existing Maven/JUnit tools.

## Approach

Extend the existing `qa/upstream-cleanups` fixture and its registered profiles.
It already checks installed implementations, actual Apply, dependent compilation
units and restoration. A second independent cleanup runner would duplicate those
contracts. Mathematical archive analysis remains a smaller complementary check.

Use an exact upstream repository/ref/commit and real source-set/classpath inputs.
Record source, runtime and profile identity. Every profile starts from the original
tree; run the upstream build/tests on actual transformed sources and compare test
inventories. Preserve evidence on failures. Missing inputs and unparsed selected
sources must fail qualification, not silently reduce its scope.

Enable `-Xlint:all -Werror` for all standalone mathematics implementation and test
sources; repair warnings with typed code. No broad suppression or warning-category
exclusions. Keep compiler checks before and after transformations.

## Constraints and limits

- Java 25, Regelsuche 0.5.4 and the existing Eclipse baseline remain in use.
- Maven/JUnit owns assertions and local entry points; workflows only invoke them.
- Reuse cached dependencies and pinned JGit fixtures. No new Python automation.
- Preserve type-safe Charset APIs, behavior-profile consent and exact Undo.
- Do not modify upstream tests to obtain passing output or claim skipped inputs pass.
- Crypto qualification establishes stated source/compiler/behavior properties;
  it must not label runtime samples a proof of constant-time execution.
- Keep review changes small; split independent changes before exceeding policy.
