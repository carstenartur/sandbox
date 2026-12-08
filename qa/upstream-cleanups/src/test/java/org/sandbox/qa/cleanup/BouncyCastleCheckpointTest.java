/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Small synthetic contract fixtures; these are not upstream qualification receipts. */
class BouncyCastleCheckpointTest {
    private static final Gson JSON = new com.google.gson.GsonBuilder().serializeNulls().create();
    private static final String COMMIT = "a".repeat(40), DIGEST = "b".repeat(64), CHECKPOINT = "c".repeat(64);

    @Test
    void jarIdentityIgnoresContainerTimesButRetainsEntryBytesAndOrder(@TempDir Path root) throws Exception {
        var entries = new LinkedHashMap<String, String>();
        entries.put("first.class", "first bytes");
        entries.put("second.class", "second bytes");
        Path first = jar(root.resolve("first.jar"), entries, 1_000_000);
        Path later = jar(root.resolve("later.jar"), entries, 2_000_000);
        assertNotEquals(NativeBouncyCastle.hash(first), NativeBouncyCastle.hash(later));
        assertEquals(BouncyCastleContext.binaryDigest(first), BouncyCastleContext.binaryDigest(later));
        entries.put("second.class", "modified bytes");
        assertNotEquals(BouncyCastleContext.binaryDigest(first), BouncyCastleContext.binaryDigest(jar(root.resolve("changed.jar"), entries, 1_000_000)));
        var reversed = new LinkedHashMap<String, String>();
        reversed.put("second.class", "second bytes");
        reversed.put("first.class", "first bytes");
        assertNotEquals(BouncyCastleContext.binaryDigest(first), BouncyCastleContext.binaryDigest(jar(root.resolve("reversed.jar"), reversed, 1_000_000)));
        Path duplicate = jar(root.resolve("duplicate.jar"), Map.of("one.class", "one", "two.class", "two"), 1_000_000);
        String container = new String(Files.readAllBytes(duplicate), StandardCharsets.ISO_8859_1);
        Files.write(duplicate, container.replace("two.class", "one.class").getBytes(StandardCharsets.ISO_8859_1));
        assertThrows(AssertionError.class, () -> BouncyCastleContext.binaryDigest(duplicate), "Duplicate ZIP names must never hide an entry");
    }

    @Test
    void binaryContextHasCanonicalObjectKeysAcrossProcesses(@TempDir Path checkout) throws Exception {
        Path directory = Files.createDirectory(checkout.resolve("classes"));
        Files.writeString(directory.resolve("Example.class"), "exact bytes");
        Path generated = jar(checkout.resolve("generated.jar"), Map.of("META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nClass-Path: z.jar a.jar\r\n\r\n"), 1_000_000);
        var identity = context(checkout, Set.of(directory, generated), directory, generated);
        assertEquals("{\"sha256\":\"GENERATED_OUTPUT\",\"state\":\"DIRECTORY\"}",
                identity.get("compile/core/classpath/stable/0"));
        assertEquals("{\"manifest\":[{\"entry\":\"z.jar\",\"input\":{\"state\":\"ABSENT\"}},"
                + "{\"entry\":\"a.jar\",\"input\":{\"state\":\"ABSENT\"}}],"
                + "\"sha256\":\"GENERATED_OUTPUT\",\"state\":\"FILE\"}",
                identity.get("compile/core/classpath/stable/1"));
        String serializedDirectory = "{\"sha256\":\"" + BouncyCastleContext.treeDigest(directory, false)
                + "\",\"state\":\"DIRECTORY\"}";
        assertEquals(NativeBouncyCastle.hash(serializedDirectory.getBytes(StandardCharsets.UTF_8)),
                BouncyCastleContext.binaryDigest(directory));
    }

    @Test
    void manifestDependencyPresenceAndBytesRemainPartOfGeneratedJarContext(@TempDir Path root) throws Exception {
        Path checkout = Files.createDirectory(root.resolve("checkout"));
        Path generated = jar(checkout.resolve("generated.jar"), Map.of("META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nClass-Path: ../dependency.jar\r\n\r\n"), 1_000_000);
        var before = context(checkout, Set.of(generated), generated);
        Path dependency = jar(root.resolve("dependency.jar"), Map.of("Dependency.class", "present"), 1_000_000);
        var present = context(checkout, Set.of(generated), generated);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before, present, List.of()));
        Files.delete(dependency);
        assertEquals(before, context(checkout, Set.of(generated), generated));
        jar(generated, Map.of("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nClass-Path: //host/dependency.jar\r\n\r\n"), 1_000_000);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.binaryDigest(generated));
    }

    @Test
    void onlyDeclaredOutputBytesMayChangeAndClasspathOrderRemainsExact(@TempDir Path checkout) throws Exception {
        Path output = Files.createDirectory(checkout.resolve("classes"));
        Path compiled = Files.writeString(output.resolve("Changed.class"), "original bytecode");
        Path dependency = Files.writeString(checkout.resolve("dependency.bin"), "original dependency");
        var before = context(checkout, Set.of(output), output, dependency);
        Files.writeString(compiled, "delta bytecode");
        var changed = context(checkout, Set.of(output), output, dependency);
        assertNotEquals(before, changed);
        BouncyCastleContext.assertStableAfterDelta(before, changed, List.of());
        var reordered = context(checkout, Set.of(output), dependency, output);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before, reordered, List.of()));
        Files.writeString(dependency, "different dependency");
        var otherDependency = context(checkout, Set.of(output), output, dependency);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before, otherDependency, List.of()));
    }

    @Test
    void sourceSelectionCanChangeOnlyForExactCreatedOrDeletedDeltaPaths() {
        Map<String, String> before = Map.of("compile/core/files", "[\"@checkout/Keep.java\",\"@checkout/Removed.java\"]");
        Map<String, String> after = Map.of("compile/core/files", "[\"@checkout/Keep.java\",\"@checkout/Added.java\"]");
        var changes = List.of(new BouncyCastleCheckpoint.Change("Removed.java", DIGEST, null, null),
                new BouncyCastleCheckpoint.Change("Added.java", null, CHECKPOINT, "payload/Added.java"));
        BouncyCastleContext.assertStableAfterDelta(before, after, changes);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before, after, List.of()));
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before,
                Map.of("compile/core/files", "[\"@checkout/Added.java\"]"), changes));
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before,
                Map.of("compile/core/files", "[\"@checkout/Keep.java\"]"), changes));
    }

    @Test
    void symbolicRootsAndBinaryAncestorsCannotLookLikeAbsentInputs(@TempDir Path root) throws Exception {
        Path actual = Files.createDirectory(root.resolve("actual"));
        Files.writeString(actual.resolve("class.bin"), "bytes");
        Path link = Files.createSymbolicLink(root.resolve("link"), actual);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.treeDigest(link, false));
        assertThrows(AssertionError.class, () -> BouncyCastleContext.binaryDigest(link.resolve("missing.jar")));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.fileManifest(root));
    }

    @ParameterizedTest
    @ValueSource(strings = {"@arguments", "--module-path=/untracked", "--class-path=/untracked",
            "--processor-module-path=/untracked", "--processor-path=/untracked", "--upgrade-module-path",
            "--module-source-path", "--patch-module", "-bootclasspath", "-Xbootclasspath/a:/untracked",
            "--system", "--source-path", "-sourcepath", "-agentpath:/untracked", "-agentlib:untracked"})
    void unsupportedFileArgumentsFailClosed(String option, @TempDir Path root) {
        var context = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        var arguments = new JsonArray();
        arguments.add(option);
        assertThrows(AssertionError.class, () -> context.arguments("compile/arguments", arguments));
    }

    @Test
    void separatedModulePathsBindActualBytesAndTheirOrder(@TempDir Path root) throws Exception {
        Path module = Files.writeString(root.resolve("module.bin"), "module");
        var arguments = new JsonArray();
        arguments.add("--module-path"); arguments.add(module.toString());
        var before = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        before.arguments("compile/arguments", arguments);
        Files.writeString(module, "modified module");
        var after = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        after.arguments("compile/arguments", arguments);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before.identity(), after.identity(), List.of()));
    }

    @Test
    void privateHomeRootsRelocateInsideQuotedAndUnquotedJvmProperties(@TempDir Path root) throws Exception {
        Path first = root.resolve("first"), second = root.resolve("second");
        var before = new BouncyCastleContext(Map.of(first, "native-home"), Set.of());
        var after = new BouncyCastleContext(Map.of(second, "native-home"), Set.of());
        var arguments = new JsonArray();
        arguments.add("-Duser.home=" + first); arguments.add("-Duser.home=\"" + first + "\"");
        before.arguments("gradle/jvm", arguments);
        var relocated = new JsonArray();
        relocated.add("-Duser.home=" + second); relocated.add("-Duser.home=\"" + second + "\"");
        after.arguments("gradle/jvm", relocated);
        assertEquals(before.identity(), after.identity());
        assertTrue(before.identity().get("gradle/jvm").contains("@native-home"));
    }

    @Test
    void privateNativeEnvironmentExcludesCredentialsButRetainsVerifiedVectors(@TempDir Path root) throws Exception {
        Path cache = Files.createDirectory(root.resolve("cache")), home = Files.createDirectory(root.resolve("home"));
        var environment = new TreeMap<>(Map.of("GRADLE_USER_HOME", cache.toString(), "GITHUB_TOKEN", "private",
                "GITHUB_OUTPUT", "/changing/path", "JAVA_TOOL_OPTIONS", "-javaagent:/untracked.jar"));
        NativeBouncyCastle.configureNativeEnvironment(environment, root.resolve("vectors"), home);
        assertFalse(environment.containsKey("GITHUB_TOKEN") || environment.containsKey("GITHUB_OUTPUT"));
        assertFalse(environment.get("JAVA_TOOL_OPTIONS").contains("untracked"));
        assertEquals(root.resolve("vectors").toString(), environment.get("BC_TEST_DATA_HOME"));
        assertEquals(home.toString(), environment.get("HOME"));
        Files.writeString(cache.resolve("init.gradle"), "untracked code");
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.configureNativeEnvironment(environment, root, home));
        Files.delete(cache.resolve("init.gradle"));
        environment.put("CISCO_EST_SERVER_HOME", "/external/server");
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.configureNativeEnvironment(environment, root, home));
    }

    @Test
    void childBuildscriptDependenciesAreHashedIndependently(@TempDir Path root) throws Exception {
        Path input = jar(root.resolve("plugin.jar"), Map.of("version.txt", "first"), 1_000_000);
        var projects = new JsonArray();
        var parent = new JsonObject(); parent.addProperty("project", ":"); parent.add("classpath", new JsonArray());
        var child = new JsonObject(); child.addProperty("project", ":prov");
        var classpath = new JsonArray(); classpath.add(input.toString()); child.add("classpath", classpath);
        projects.add(parent); projects.add(child);
        var before = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        before.buildClasspaths(projects);
        jar(input, Map.of("version.txt", "modified"), 1_000_000);
        var after = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        after.buildClasspaths(projects);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before.identity(), after.identity(), List.of()));
        projects.remove(1);
        var missing = new BouncyCastleContext(Map.of(root, "checkout"), Set.of());
        missing.buildClasspaths(projects);
        assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(before.identity(), missing.identity(), List.of()));
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.cleanup.gradleModelProbe", matches = ".+")
    void actualGradleApiExportsChildBuildscriptAndControlledTestInputs(@TempDir Path root) throws Exception {
        Path project = Files.createDirectory(root.resolve("project"));
        Path core = Files.createDirectory(project.resolve("core"));
        Files.writeString(project.resolve("gradle.properties"), "org.gradle.jvmargs=-Xmx256m\n");
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'native-context-probe'\ninclude 'core', 'test'\n");
        var testLibraries = new java.util.TreeSet<>(List.of(System.getProperty("surefire.test.class.path")
                .split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))));
        testLibraries.add(Path.of(Class.forName("org.junit.platform.launcher.Launcher")
                .getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        String testClasspath = testLibraries.stream().filter(path -> path.endsWith(".jar"))
                .map(path -> "'" + path.replace("\\", "\\\\").replace("'", "\\'") + "'")
                .collect(java.util.stream.Collectors.joining(", "));
        Files.writeString(core.resolve("build.gradle"), """
                buildscript { dependencies { classpath files(rootProject.file('../plugin-input.jar')) } }
                plugins { id 'java' }
                dependencies { testImplementation files(%s) }
                java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }
                tasks.named('test') {
                    useJUnitPlatform()
                    jvmArgumentProviders.add({ ['-Dprobe.provider=present'] } as org.gradle.process.CommandLineArgumentProvider)
                }
                tasks.withType(JavaCompile).configureEach {
                    options.forkOptions.jvmArgumentProviders.add({ ['-Dprobe.compiler=present'] } as org.gradle.process.CommandLineArgumentProvider)
                }
                """.formatted(testClasspath));
        Path input = jar(root.resolve("plugin-input.jar"), Map.of("version.txt", "initial"), 1_000_000);
        Path source = Files.createDirectories(core.resolve("src/main/java/probe"));
        Files.writeString(source.resolve("Input.java"), "package probe; public final class Input {}\n");
        Path resources = Files.createDirectories(core.resolve("src/main/resources"));
        Files.writeString(resources.resolve("input.txt"), "native resource\n");
        Path testSource = Files.createDirectories(core.resolve("src/test/java/probe"));
        Files.writeString(testSource.resolve("InputTest.java"), """
                package probe;
                class InputTest {
                    @org.junit.jupiter.api.Test void executes() {
                        if (!"present".equals(System.getProperty("probe.provider"))) throw new AssertionError("missing JVM provider");
                        if (java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()
                                .contains("-XX:+ExitOnOutOfMemoryError")) throw new AssertionError("daemon options leaked to test worker");
                        System.out.println("Complete native test output");
                    }
                }
                """);
        // Force a reversed local-JAR order with an unrelated JAR between them.
        // The native compiler/test tasks must reorder only those local slots,
        // retain the project-produced core JAR and resolve duplicate resources
        // in the actual worker using the same order reported by the model.
        Path testProject = Files.createDirectory(project.resolve("test"));
        Path libs = Files.createDirectory(testProject.resolve("libs"));
        jar(libs.resolve("z.jar"), Map.of("order-probe.txt", "z"), 1_000_000);
        jar(libs.resolve("a.jar"), Map.of("order-probe.txt", "a"), 1_000_000);
        jar(testProject.resolve("marker.jar"), Map.of("marker.txt", "marker"), 1_000_000);
        Files.writeString(testProject.resolve("build.gradle"), """
                plugins { id 'java' }
                dependencies {
                    implementation files('libs/z.jar', 'marker.jar', 'libs/a.jar')
                    implementation project(':core')
                    testImplementation files(%s)
                }
                java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }
                tasks.named('test') { useJUnitPlatform() }
                def checkOrder = { cp ->
                    def selected = cp.files.findAll { it.name in ['a.jar', 'marker.jar', 'z.jar'] }*.name
                    assert selected == ['a.jar', 'marker.jar', 'z.jar']
                }
                tasks.withType(JavaCompile).configureEach { task ->
                    doFirst { checkOrder(task.classpath) }
                }
                tasks.withType(Test).configureEach { task ->
                    doFirst { checkOrder(task.classpath) }
                }
                """.formatted(testClasspath));
        Path consumerSource = Files.createDirectories(testProject.resolve("src/main/java/probe"));
        Files.writeString(consumerSource.resolve("Consumer.java"),
                "package probe; public final class Consumer { public static Class<?> dependency() { return Input.class; } }\n");
        Path consumerTests = Files.createDirectories(testProject.resolve("src/test/java/probe"));
        Files.writeString(consumerTests.resolve("OrderTest.java"), """
                package probe;
                class OrderTest {
                    @org.junit.jupiter.api.Test void actualWorkerUsesOrderedLibraries() throws Exception {
                        if (Consumer.dependency() != Input.class) throw new AssertionError("missing core dependency");
                        try (var input = getClass().getClassLoader().getResourceAsStream("order-probe.txt")) {
                            if (input == null || input.read() != 'a') throw new AssertionError("unexpected actual classpath order");
                        }
                    }
                }
                """);
        Path home = Files.createDirectory(root.resolve("home"));
        Path log = root.resolve("gradle.log"), model = root.resolve("model.json");
        Path temporary = Files.createDirectory(root.resolve("temporary-test-output"));
        Path fixtures = Path.of(System.getProperty("sandbox.cleanup.repo")).resolve("qa/upstream-cleanups/src/testFixtures");
        var command = List.of(System.getProperty("sandbox.cleanup.gradleModelProbe"), "--offline", "--no-daemon",
                "--no-parallel", "--no-configuration-cache", "--no-build-cache", "--console=plain", "--stacktrace",
                "--max-workers=1", NativeBouncyCastle.daemonJvmArguments(project), "--init-script", fixtures.resolve("bc-native.init.gradle").toString(),
                "-Dsandbox.bc.model=" + model, "-Dsandbox.bc.outcomes=" + root.resolve("tasks.json"),
                "-Dsandbox.bc.results=" + root.resolve("tests"), "-Dsandbox.bc.temporary=" + temporary,
                "sandboxModel", ":core:test", ":test:test");
        var builder = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("GRADLE_USER_HOME", System.getProperty("sandbox.cleanup.gradleModelCache"));
        NativeBouncyCastle.configureNativeEnvironment(builder.environment(), root.resolve("vectors"), home);
        Process process = builder.start();
        try {
            assertTrue(process.waitFor(90, java.util.concurrent.TimeUnit.SECONDS), "Small Gradle API probe timed out");
            assertEquals(0, process.exitValue(), Files.readString(log));
            var exported = JSON.fromJson(Files.readString(model), JsonObject.class);
            assertEquals("9.1.0", exported.get("gradleVersion").getAsString());
            var daemonArguments = exported.getAsJsonArray("gradleJvmArgs").asList().stream()
                    .map(value -> value.getAsString()).toList();
            assertTrue(daemonArguments.containsAll(List.of("-Xmx256m", "-XX:+ExitOnOutOfMemoryError")));
            var projects = exported.getAsJsonArray("buildClasspaths");
            var child = projects.asList().stream().map(value -> value.getAsJsonObject())
                    .filter(value -> value.get("project").getAsString().equals(":core")).findFirst().orElseThrow();
            assertTrue(child.getAsJsonArray("classpath").asList().stream().anyMatch(value -> value.getAsString().equals(input.toString())));
            var context = new BouncyCastleContext(Map.of(project, "checkout"), Set.of());
            context.buildClasspaths(projects);
            jar(input, Map.of("version.txt", "modified"), 1_000_000);
            var changed = new BouncyCastleContext(Map.of(project, "checkout"), Set.of());
            changed.buildClasspaths(projects);
            assertThrows(AssertionError.class, () -> BouncyCastleContext.assertStableAfterDelta(context.identity(), changed.identity(), List.of()));
            for (var item : exported.getAsJsonArray("views")) {
                var view = item.getAsJsonObject();
                if (view.get("name").getAsString().startsWith("bc-test-")) {
                    assertLocalTestLibraryOrder(view.getAsJsonArray("classpath"));
                }
            }
            var consumerTest = exported.getAsJsonArray("tests").asList().stream().map(value -> value.getAsJsonObject())
                    .filter(value -> value.get("task").getAsString().equals(":test:test")).findFirst().orElseThrow();
            assertLocalTestLibraryOrder(consumerTest.getAsJsonArray("classpath"));
            assertTrue(Files.readString(root.resolve("tests/test-test/TEST-probe.OrderTest.xml"))
                    .contains("name=\"actualWorkerUsesOrderedLibraries()\""));
            JsonObject test = exported.getAsJsonArray("tests").get(0).getAsJsonObject();
            Path xml = root.resolve("tests/core-test/TEST-probe.InputTest.xml");
            assertTrue(Files.readString(xml).contains("name=\"executes()\""), "The real selected native test must execute");
            assertTrue(Files.readString(xml).contains("Complete native test output"), "XML retains complete test output");
            byte[] xmlBytes = Files.readAllBytes(xml), logBytes = Files.readAllBytes(log);
            assertTrue(Files.isRegularFile(temporary.resolve("core-test/results.bin")), "Real Gradle binary results must use the private temporary tree");
            assertTrue(Files.size(temporary.resolve("core-test/results.bin")) > 0);
            assertEquals(temporary.resolve("core-test").toString(), test.get("binaryDirectory").getAsString());
            assertFalse(test.get("htmlReport").getAsBoolean());
            assertFalse(Files.exists(core.resolve("build/reports/tests/test/index.html")));
            BouncyCastleTemporaryOutputs.release(root.toRealPath());
            assertFalse(Files.exists(temporary));
            assertArrayEquals(xmlBytes, Files.readAllBytes(xml));
            assertArrayEquals(logBytes, Files.readAllBytes(log));
            assertTrue(Files.isRegularFile(core.resolve("build/classes/java/main/probe/Input.class")));
            assertTrue(Files.isRegularFile(core.resolve("build/classes/java/test/probe/InputTest.class")));
            assertTrue(Files.isRegularFile(core.resolve("build/libs/core.jar")));
            assertEquals(root.resolve("vectors").toString(), test.getAsJsonObject("environment").get("BC_TEST_DATA_HOME").getAsString());
            assertFalse(test.getAsJsonObject("environment").has("GITHUB_TOKEN"));
            assertEquals(1, test.getAsJsonArray("jvmArgs").asList().stream()
                    .filter(value -> value.getAsString().equals("-Dprobe.provider=present")).count(), "Capture actual JVM providers exactly once");
            assertEquals(1, exported.getAsJsonArray("views").get(0).getAsJsonObject().getAsJsonArray("compilerJvmArgs").asList().stream()
                    .filter(value -> value.getAsString().equals("-Dprobe.compiler=present")).count(), "Capture compiler JVM providers exactly once");
            for (String key : List.of("javaHome", "jvmArgs", "environment", "workingDir", "classpath", "classes", "framework")) assertTrue(test.has(key), key);
            assertTrue(exported.getAsJsonArray("outputs").asList().stream().anyMatch(value -> value.getAsString().endsWith("/build/resources/main")));
        } finally {
            if (process.isAlive()) { process.descendants().forEach(ProcessHandle::destroyForcibly); process.destroyForcibly(); }
            String destination = System.getProperty("sandbox.cleanup.gradleModelProbeOutput");
            if (destination != null) {
                Path proof = Files.createDirectories(Path.of(destination));
                for (String name : List.of("gradle.log", "model.json", "tasks.json", "temporary-storage.properties"))
                    if (Files.exists(root.resolve(name))) Files.copy(root.resolve(name), proof.resolve(name));
                if (Files.exists(root.resolve("tests"))) UpstreamCleanupTest.copyTree(root.resolve("tests"), proof.resolve("tests"));
            }
        }
    }

    private static void assertLocalTestLibraryOrder(JsonArray classpath) {
        var selected = classpath.asList().stream().map(value -> Path.of(value.getAsString()).getFileName().toString())
                .filter(name -> List.of("a.jar", "marker.jar", "z.jar").contains(name)).toList();
        assertEquals(List.of("a.jar", "marker.jar", "z.jar"), selected);
    }

    @Test
    void matrixAssignmentsMustCoverEveryPairAndEveryNonemptyDigest() {
        var mappings = new TreeMap<>(Map.of("core/first", BouncyCastleCheckpoint.BASELINE, "core/second", DIGEST));
        BouncyCastleCheckpoint.validateAssignments(mappings, Set.of(DIGEST), Set.of("core"), Set.of("first", "second"));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateAssignments(mappings, Set.of(), Set.of("core"), Set.of("first", "second")));
        mappings.remove("core/first");
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateAssignments(mappings, Set.of(DIGEST), Set.of("core"), Set.of("first", "second")));
        mappings.put("core/unexpected", BouncyCastleCheckpoint.BASELINE);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateAssignments(mappings, Set.of(DIGEST), Set.of("core"), Set.of("first", "second")));
    }

    @Test
    void payloadSealRejectsChangedMissingExtraAndEscapingFiles(@TempDir Path root) throws Exception {
        Path file = Files.writeString(root.resolve("payload"), "original");
        var manifest = BouncyCastleCheckpoint.fileManifest(root);
        BouncyCastleCheckpoint.verifyFiles(root, manifest, Set.of());
        Files.writeString(file, "modified");
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.verifyFiles(root, manifest, Set.of()));
        Files.delete(file);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.verifyFiles(root, manifest, Set.of()));
        Files.writeString(file, "original");
        Files.writeString(root.resolve("extra"), "additional");
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.verifyFiles(root, manifest, Set.of()));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.safe(root, "../outside"));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.safe(root, "."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"version", "status", "commit", "run", "producer"})
    void failedOldOrUnrelatedMatrixCannotBeImported(String field, @TempDir Path root) throws Exception {
        var json = JSON.toJsonTree(matrix(Map.of(), Map.of())).getAsJsonObject();
        if (field.equals("version")) json.addProperty(field, 0);
        else json.addProperty(field, field.equals("status") ? "FAIL" : "different");
        var invalid = JSON.fromJson(json, BouncyCastleCheckpoint.Matrix.class);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateMatrixHeader(invalid, COMMIT));
        String digest = BouncyCastleCheckpoint.seal(root, "matrix.json", invalid);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.read(root, digest, COMMIT, Set.of(), root.resolve("verification")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"version", "status", "commit", "run", "producer", "checkpoint", "delta"})
    void nativeResultsAreBoundToTheCurrentProducerAndAssignedCheckpoint(String field, @TempDir Path root) {
        var loaded = loaded(root, Map.of(DIGEST, List.of()));
        var valid = nativeResult(Map.of());
        String artifact = "bc-native-result-" + DIGEST;
        BouncyCastleCheckpoint.validateNativeHeader(valid, loaded, COMMIT, artifact);
        var json = JSON.toJsonTree(valid).getAsJsonObject();
        if (field.equals("version")) json.addProperty(field, 0);
        else json.addProperty(field, "different");
        var invalid = JSON.fromJson(json, BouncyCastleCheckpoint.NativeResult.class);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateNativeHeader(invalid, loaded, COMMIT, artifact));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.validateNativeHeader(valid, loaded, COMMIT, "other-artifact"));
    }

    @Test
    void aggregateRequiresAllElevenTasksExactXmlAndEveryAssignedDelta(@TempDir Path root) throws Exception {
        var loaded = loaded(Files.createDirectory(root.resolve("checkpoint")), Map.of(DIGEST, List.of()));
        Path baseline = Files.createDirectory(loaded.baseline());
        nativeEvidence(baseline, true);
        Path results = Files.createDirectory(root.resolve("results"));
        Path output = Files.createDirectory(root.resolve("aggregate"));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.aggregate(loaded, results, COMMIT, output));
        assertFalse(Files.exists(output.resolve("qualification-status.txt")));
        Path result = Files.createDirectory(results.resolve("bc-native-result-" + DIGEST));
        nativeEvidence(Files.createDirectory(result.resolve("run")), true);
        nativeEvidence(Files.createDirectory(result.resolve("prepare")), false);
        Files.writeString(result.resolve("context-before.json"), "{}");
        Files.writeString(result.resolve("context-after.json"), "{}");
        Files.writeString(result.resolve("run/inputs-after-native.json"), "{}");
        resealNative(result);
        Path replay = Files.createDirectory(root.resolve("replay"));
        BouncyCastleDispatch.replay(loaded, result, COMMIT, replay, DIGEST, 33, CHECKPOINT, 2, producer("bc-native"), 2);
        assertEquals(Files.readString(result.resolve("native.sha256")).strip(), JSON.fromJson(
                Files.readString(replay.resolve("verified-receipt/receipt.json")), BouncyCastleDispatch.Receipt.class).nativeSeal());
        Path invalidReplay = Files.createDirectory(root.resolve("invalid-replay"));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.replay(loaded, result, COMMIT, invalidReplay,
                DIGEST, 33, CHECKPOINT, 2, "foreign", 2));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.replay(loaded, result, COMMIT, invalidReplay,
                DIGEST, 33, CHECKPOINT, 2, producer("bc-native"), 1));
        assertFalse(Files.exists(invalidReplay.resolve("verified-receipt")));
        BouncyCastleCheckpoint.aggregate(loaded, results, COMMIT, output);
        assertEquals("PASS", Files.readString(output.resolve("qualification-status.txt")).strip());
        Files.delete(output.resolve("qualification-status.txt"));
        Files.delete(result.resolve("run/tests/tls-test25/TEST-fixture.xml"));
        resealNative(result);
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.replay(loaded, result, COMMIT, invalidReplay,
                DIGEST, 33, CHECKPOINT, 2, producer("bc-native"), 2));
        assertFalse(Files.exists(invalidReplay.resolve("verified-receipt")));
        nativeEvidence(result.resolve("run"), true);
        Path xml = result.resolve("run/tests/core-test/TEST-fixture.xml");
        Files.writeString(xml, "<testsuite name='fixture'><testcase classname='Fixture' name='different'/></testsuite>");
        resealNative(result);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.aggregate(loaded, results, COMMIT, output));
        assertFalse(Files.exists(output.resolve("qualification-status.txt")));
        nativeEvidence(result.resolve("run"), true);
        String tasks = Files.readString(result.resolve("run/tasks.json"));
        Files.writeString(result.resolve("run/tasks.json"), tasks.replace("\"didWork\":true", "\"didWork\":false"));
        resealNative(result);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.aggregate(loaded, results, COMMIT, output));
        assertFalse(Files.exists(output.resolve("qualification-status.txt")));
        nativeEvidence(result.resolve("run"), true);
        var contradictory = JSON.fromJson(Files.readString(result.resolve("run/tasks.json")), JsonArray.class);
        contradictory.asList().stream().map(value -> value.getAsJsonObject())
                .filter(value -> value.get("kind").getAsString().equals("test")).findFirst().orElseThrow()
                .addProperty("failure", "failed despite the contradictory process exit");
        Files.writeString(result.resolve("run/tasks.json"), JSON.toJson(contradictory));
        resealNative(result);
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.aggregate(loaded, results, COMMIT, output));
        assertFalse(Files.exists(output.resolve("qualification-status.txt")));
    }

    private static Map<String, String> context(Path checkout, Set<Path> outputs, Path... entries) throws Exception {
        var context = new BouncyCastleContext(Map.of(checkout, "checkout"), outputs);
        var paths = new JsonArray();
        for (Path entry : entries) paths.add(entry.toString());
        context.paths("compile/core/classpath", paths);
        return context.identity();
    }

    private static Path jar(Path file, Map<String, String> entries, long time) throws Exception {
        try (var jar = new JarOutputStream(Files.newOutputStream(file))) {
            for (var value : entries.entrySet()) {
                var entry = new JarEntry(value.getKey());
                entry.setTime(time);
                jar.putNextEntry(entry);
                jar.write(value.getValue().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
        }
        return file;
    }

    private static String run() { return System.getenv().getOrDefault("GITHUB_RUN_ID", "local"); }
    private static String producer(String job) { return System.getenv().containsKey("GITHUB_RUN_ID") ? job : "local"; }

    private static BouncyCastleCheckpoint.Matrix matrix(Map<String, String> assignments, Map<String, List<BouncyCastleCheckpoint.Change>> deltas) {
        return new BouncyCastleCheckpoint.Matrix(1, "MATRIX_COMPLETE", COMMIT, run(), producer("bc-matrix"), "/original",
                Map.of(), Map.of(), assignments, deltas, Map.of());
    }

    private static BouncyCastleCheckpoint.Loaded loaded(Path root, Map<String, List<BouncyCastleCheckpoint.Change>> deltas) {
        var view = new BouncyCastleModel.View("bc-core-main", ":core:compileJava", "1.8", "1.8", 8,
                "UTF-8", System.getProperty("java.home"), List.of(), List.of(), List.of(), List.of(), List.of(), "/classes");
        return new BouncyCastleCheckpoint.Loaded(root, CHECKPOINT, matrix(Map.of("core/first", DIGEST), deltas),
                new BouncyCastleModel(List.of(view), List.of()));
    }

    private static BouncyCastleCheckpoint.NativeResult nativeResult(Map<String, String> files) {
        return new BouncyCastleCheckpoint.NativeResult(1, "NATIVE_DELTA_COMPLETE", COMMIT, run(), producer("bc-native"),
                CHECKPOINT, DIGEST, "/changed", files);
    }

    private static void resealNative(Path root) throws Exception {
        Files.deleteIfExists(root.resolve("native.json"));
        Files.deleteIfExists(root.resolve("native.sha256"));
        BouncyCastleCheckpoint.seal(root, "native.json", nativeResult(BouncyCastleCheckpoint.fileManifest(root)));
    }

    private static void nativeEvidence(Path evidence, boolean tests) throws Exception {
        var tasks = new ArrayList<JsonObject>();
        var names = new TreeMap<String, String>();
        names.put(":core:compileJava", "compile");
        for (String module : List.of("core", "util", "pg", "pkix", "prov", "tls", "test", "mls", "mail", "jmail")) names.put(":" + module + ":jar", "jar");
        if (tests) NativeBouncyCastle.TESTS.forEach(task -> names.put(task, "test"));
        names.forEach((task, kind) -> {
            var state = new JsonObject();
            state.addProperty("task", task); state.addProperty("kind", kind); state.addProperty("didWork", true);
            state.add("failure", com.google.gson.JsonNull.INSTANCE);
            for (String flag : List.of("noSource", "skipped", "upToDate")) state.addProperty(flag, false);
            tasks.add(state);
        });
        Files.writeString(evidence.resolve("tasks.json"), JSON.toJson(tasks));
        Files.writeString(evidence.resolve("exit-code.txt"), "0");
        Files.writeString(evidence.resolve("gradle.log"), "SANDBOX_JAVAC_BEGIN\t:core:compileJava\nSANDBOX_JAVAC_END\t:core:compileJava\n");
        if (tests) for (String task : NativeBouncyCastle.TESTS) {
            Path directory = Files.createDirectories(evidence.resolve("tests/" + task.substring(1).replace(':', '-')));
            Files.writeString(directory.resolve("TEST-fixture.xml"), "<testsuite name='fixture'><testcase classname='Fixture' name='mustRun'/></testsuite>");
        }
    }
}
