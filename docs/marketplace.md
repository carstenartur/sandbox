# Eclipse Marketplace listing draft

## Sandbox — Java cleanups and refactoring for Eclipse

Preview changes to a Java project, migrate related JUnit tests together and turn a repeated edit into a rule your team can review.

**Start with one change.** In a development workspace, select a Java class, choose **Source → Clean Up…** and enable one Sandbox cleanup. Read the preview before applying it. Rebuild the project and run its tests.

* **JUnit** — Inspect the tests and fixtures that change together. Keep Vintage available for custom rules and runners. Check the names and number of successful invocations before and after the edit. Review the order of multiple setup methods manually.
* **TriggerPattern** — Turn an unsaved change into a rule. Restrict a UTF-8 replacement to strings, try it on the project and inspect skipped overloads before sharing the rule.
* **Mathematics Cleanup** — Explore supported Java calculations with Regelsuche. Review type assumptions and verification results before accepting a replacement. A simpler expression alone does not establish a speed improvement.

The plug-ins are experimental. Install only the features you need. Use Java 25 for the current Sandbox baseline. Command-line cleanup needs an Eclipse Java project with its classpath resolved.

[Installation](https://github.com/carstenartur/sandbox#-installation) · [Guided examples](https://carstenartur.github.io/sandbox/) · [JUnit capabilities](https://github.com/carstenartur/sandbox/blob/main/sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md) · [Release update site](https://carstenartur.github.io/sandbox/releases/)

## Editorial notes for the maintainer

The listing text ends above. Use the reviewed [shared fixture preview](../sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.png) with the caption “A shared fixture, two consumers and their manifest in one Eclipse preview.” This scenario uses a patched JDT host. Identify that host in the listing or use the [encoding preview](../sandbox_encoding_quickfix_help/images/encoding-keep-pinned.png) instead.

Before publishing, verify the installed feature versions and the existing Marketplace links. Keep the new batch view and lifecycle safeguard out of the release description until shipped.
