# Does Tycho execute a Sandbox cleanup?

The [probe](probe/ProbeTest.java) launches Tycho 5.0.4’s `CleanUp.call()` inside the Eclipse runtime from Sandbox 1.3.12. This is the task that Tycho’s `cleanup` goal passes to Eclipse. The test exercises discovery through JDT’s cleanup registry, project import, build and source editing. It does not resolve a Maven target platform or exercise the Maven goal’s reporting code.

## Reproduce the classpath and registry check

Use Linux x86_64, JDK 25, Xvfb and the extracted [Sandbox CLI](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12). Run from this directory. The script checks the hashes of both Tycho jars and prints the temporary output directory.

```bash
tycho=https://repo.maven.apache.org/maven2/org/eclipse/tycho
work=$(mktemp -d)
for plugin in tycho-cleancode-plugin tycho-eclipse-plugin; do
  curl -fsSL "$tycho/$plugin/5.0.4/$plugin-5.0.4.jar" -o "$work/$plugin.jar"
done
xvfb-run -a bash run-probe.sh "$CLI_HOME" "$work/tycho-cleancode-plugin.jar" "$work/tycho-eclipse-plugin.jar"
```

The test creates its own sample project. Each pass gets an empty workspace, a separate Equinox configuration and its own copy of the input. Tycho removes existing workspace registrations before importing a project, so the test refuses a nonempty workspace. Do not direct it at your development workspace.

The test checks the actual Java source and Eclipse error markers. Tycho collects cleanup descriptions before performing changes, so seeing a description in a Markdown report alone does not establish that the source changed.

## Observed result on 29 December 2026

Both JUnit runs passed on Java 25 with the released Sandbox 1.3.12 runtime, Tycho 5.0.4 and Xvfb. The first run added the `java.nio.charset.StandardCharsets` import and changed the method as follows.

```diff
-    byte[] encode(String text) throws java.io.UnsupportedEncodingException {
-        return text.getBytes("UTF-8");
+    byte[] encode(String text) {
+        return text.getBytes(StandardCharsets.UTF_8);
```

The second run produced byte-identical source. Both outputs had SHA-256 `29ec977502b618bbfc3f5ff8cf0fbecb1f9ad2792e1998b376509b723577f434`. Each build had zero Eclipse error markers and one project-level `noExplicitEncoding` warning. The sample leaves the project's file encoding unspecified. The cleanup concerns the encoding used by the Java call.

To limit indexing on the test host, we set `JAVA_BASE_API` to an absolute path to a jar containing the Java 21 `java.base` signatures from JDK 25’s `lib/ct.sym`, including `module-info.class`. The launcher otherwise uses the standard Eclipse JRE container.

For a separate Maven integration check see the [Maven goal instructions](maven.md) and [launcher](run-maven.sh).
