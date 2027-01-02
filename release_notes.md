# Sandbox 1.3.13 — review JUnit migrations in Eclipse

Sandbox 1.3.13 targets Eclipse 2026-12 (Platform 4.42) with Java 25. The main change is how you review a project-wide JUnit migration before applying it.

## Review a batch

Open **Window → Show View → Other… → Java → JUnit Migration Batches** and load a successful [project-wide CHECK report](https://github.com/carstenartur/sandbox/blob/v1.3.13/sandbox_cleanup_application/README.md#reviewing-a-junit-migration-in-batches) produced with `--batch-max-files`. Inspect the files, shared dependencies and prerequisites. An oversized batch keeps related sources together. **Copy arguments** copies the selected batch ID, receipt and apply options for the original command. The view is read-only. [PR #2109](https://github.com/carstenartur/sandbox/pull/2109)

## Preserve lifecycle order

A 1.3.12 regression case exposed a change in the execution order of two setup methods. The coordinated cleanup now retains JUnit 4 classes with multiple local hooks in the same lifecycle phase when the order is uncertain. Keep Vintage available, make the order explicit and check again. [Regression cases](https://github.com/carstenartur/sandbox/tree/v1.3.13/qa/migration-cases)

## Check the test results

Build the [standalone verifier](https://github.com/carstenartur/sandbox/tree/v1.3.13/qa/migration-verifier) from the source checkout with `./mvnw -f qa/migration-verifier package`. It compares JUnit XML from separate builds, including repeated invocations, skips and exception types, and writes JSON and Markdown summaries. It rejects reused files, including hard links. Matching reports alone cannot establish that assertions or lifecycle order stayed the same.

## Build and server updates

The Git server uses JGit Storage Hibernate 0.13.0. The Eclipse UI tests wait for stable GTK preview frames before comparing screenshots. Maven Central deployments now include the Sandbox version in their display name.

[All changes since 1.3.12](https://github.com/carstenartur/sandbox/compare/v1.3.12...v1.3.13)

[Previous release notes for 1.3.12](https://github.com/carstenartur/sandbox/blob/v1.3.12/release_notes.md)
