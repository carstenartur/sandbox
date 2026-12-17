# Beyond Quick Fixes: Reproducible Java Modernization with Eclipse Sandbox

Java modernization is rarely a single edit. A migration can span test fixtures, imports, API calls and project boundaries. Developers need to understand what changes, review the result and retain control over the final decision.

[Sandbox](https://github.com/carstenartur/sandbox) is an independent, experimental EPL-2.0 project built on Eclipse JDT. It explores how reusable source transformations can complement ordinary refactoring and AI-assisted development.

## Modernize tests without hiding the boundaries

The JUnit cleanup models selected JUnit 3 and 4 migrations to Jupiter, including annotations, assertions, lifecycle methods and certain coordinated fixture and parameterized-test patterns. The [capability matrix](https://github.com/carstenartur/sandbox/blob/main/sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md) documents supported cases and limitations. Custom runners and automatic removal of Vintage dependencies are not generally supported.

For a small illustrative example, a JUnit 4 test using org.junit.Test and org.junit.Assert.assertEquals can be migrated to Jupiter's org.junit.jupiter.api.Test and org.junit.jupiter.api.Assertions.assertEquals. More complex migrations require binding and scope checks; a successful compilation alone is not evidence of equivalent behavior.

## Turn a repeated edit into a project rule

Instead of repeatedly asking a developer or an AI assistant to perform the same edit, Sandbox offers a workflow to generalize an unsaved change into a project-specific rule. Developers choose placeholders, inspect guards, try the rule on their own project, preview the diff and save a .sandbox-hint file for their team.

The [change-to-rule guide](https://github.com/carstenartur/sandbox/blob/main/docs/triggerpattern-change-to-rule.md) documents this workflow. Compiler checks do not prove behavioral equivalence; review and project tests remain necessary.

## Connect local cleanup and code review

Sandbox supports Eclipse cleanup profiles and a [GitHub Actions workflow](https://github.com/carstenartur/sandbox/blob/main/GITHUB_ACTIONS.md) for reviewable cleanup proposals. These paths require valid Eclipse project metadata and classpaths. Arbitrary Maven or Gradle checkouts are not automatically resolved.

## Explore mathematical transformations

An optional mathematics cleanup connects typed Java calculations to the [Regelsuche](https://github.com/carstenartur/Regelsuche) search and proof SDK. Sandbox handles source bindings and edits while the SDK checks supported mathematical tasks. Strict Java semantics and mathematical opt-in are separate. Estimated operation savings are not measured speedups or constant-time guarantees.

## Experiment, qualify, contribute upstream

Sandbox is an independent project, not an official Eclipse Foundation product. Its goal includes developing and qualifying transformations that may subsequently be contributed to Eclipse JDT. The project README identifies the while-to-for converter as an example already integrated upstream; the precise upstream reference should be verified before editorial submission.

## Try it

Install [Sandbox from Eclipse Marketplace](https://marketplace.eclipse.org/content/sandbox), open Source → Clean Up, select a suitable cleanup, review the preview and run your normal tests. Use a development workspace first.

The project publishes [test reports](https://carstenartur.github.io/sandbox/tests/), [coverage](https://carstenartur.github.io/sandbox/coverage/) and [archived release 1.3.12](https://doi.org/10.5281/zenodo.25217407). Feedback, reproducible examples and contributions are welcome.

---

## Editorial qualification checklist (remove before submission)

- Pin the release and verify which described workflows are included in it rather than only on main.
- Execute the documented JUnit and change-to-rule examples in Eclipse 2026-12 with Java 25; record exact inputs, outputs and test results.
- Capture real cleanup preview and rule wizard screenshots using the documented screenshot workflow.
- Verify upstream merged PR references and attribution.
- If comparing IntelliJ or NetBeans, use equivalent fixtures, versions and settings; omit unsupported superiority claims.
- Verify current CI and link dated evidence rather than claiming green status from badges alone.
- Confirm author approval and appropriate AI disclosure.
- Publish through the existing GitHub Pages pipeline after review; then submit to Eclipse Community News and offer the article to the newsletter editor.

This draft is based on repository documentation; no new execution results or screenshots are claimed.
