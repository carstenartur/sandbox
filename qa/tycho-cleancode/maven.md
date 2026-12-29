# Run the Sandbox encoding cleanup through Maven

The [test project](maven/pom.xml) enables the real Tycho 5.0.4 Maven extension
and runs `org.eclipse.tycho:tycho-cleancode-plugin:5.0.4:cleanup` explicitly.
The project's target is the local Sandbox CLI plug-in directory. The cleanup
runs on a fresh copy. No changes to the main reactor or automated jobs are needed.

## Reproduce

Use Linux x86_64 with GTK, Xvfb, JDK 25, Maven and the extracted Sandbox
1.3.12 CLI. Set `CLI_HOME` to its root. Start in this directory.

```bash
xvfb-run -a bash run-maven.sh "$CLI_HOME"
```

The launcher accepts additional Maven settings after the CLI directory.
Maven Central access or a populated local repository is needed. The
Eclipse project has a Java nature, compiler preferences and a JRE container.
The bundle target comes from a temporary Directory location. Keep
`local=true` to use that target. The test explicitly includes
`sandbox_encoding_quickfix` and `org.eclipse.swt.gtk.linux.x86_64`.
Omitting the GTK fragment in our first trial prevented the Workbench from
loading `org.eclipse.swt.SWTError`. This fixture is platform specific.

## What to check

Inspect `first.log` and `second.log` in the printed directory. The launcher
compiles the source with `-Xlint:all -Werror` before and after each change.
[The Java check](VerifyMavenCleanup.java) requires two successful builds with
no error markers, the exact expected first edit and byte-identical output
after the second pass. To check a saved run again without Maven, run
`java VerifyMavenCleanup.java /path/to/printed-directory` from this directory.
The expected Java edit is small.

```diff
 import java.nio.charset.Charset;
+import java.nio.charset.StandardCharsets;
@@
-        return Charset.forName("UTF-8");
+        return StandardCharsets.UTF_8;
```

Use source comparisons to establish idempotence. A listed cleanup in
`target/cleanups.md` only identifies what Tycho selected for the pass.
The [registry test](README.md) separately covers the removal of a checked exception.
Neither test establishes that a coordinated JUnit migration can run through
this single-project goal.

## Observed on 29 December 2026

Both Maven invocations completed successfully using Maven 3.10.2,
Java 25.0.5 and the Sandbox 1.3.12 encoding bundle on Linux x86_64.
The local CLI also contained a development build of the unrelated JUnit
cleanup, which this profile does not select. The first run added the import
and changed the return expression. Both resulting sources had SHA-256
`548a65bb76926b1e91702004fe65fd04084c347f533ce6ef769e397f8812e0d2`.
Both Maven logs listed the cleanup even though only the first pass changed Java.
