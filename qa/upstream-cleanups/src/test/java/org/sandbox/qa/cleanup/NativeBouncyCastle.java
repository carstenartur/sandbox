/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.DigestInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.sandbox.jdt.triggerpattern.test.policy.NativeTestInventory;
import org.sandbox.jdt.triggerpattern.test.policy.PinnedGitRepository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.util.FileUtils;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;

/** Native builds/tests belong to Maven/JUnit; the Gradle adapter only exports upstream facts. */
final class NativeBouncyCastle {
    static final String REF = "refs/tags/r1rv85v2";
    static final String COMMIT = "854bd5c4286e1530132418906bf6175da7d9d83c";
    static final String DATA_COMMIT = "ada04f6a4e53984e6a64a8524e02c616eb755712";
    // The tree is part of the pinned upstream commit, not supplied by a reusable cache.
    static final String DATA_TREE = "17aa9ed2a2d98d114b50951bd3bfe9a1fa1ac340";
    private static final long DATA_BYTES = 4_991_924_311L;
    private static final long REQUIRED_FREE_BYTES = 12_000_000_000L;
    private static final long REUSE_FREE_BYTES = 3_000_000_000L;
    static final List<String> TESTS = List.of(":core:test", ":util:test", ":pg:test", ":pkix:test",
            ":prov:test", ":tls:test", ":test:test", ":mls:test", ":mail:test", ":prov:test25", ":tls:test25");
    private static final List<String> MODULES = List.of("core", "util", "pg", "pkix", "prov", "tls", "test", "mls", "mail", "jmail");
    private static final List<String> STAMPED = List.of(
            "pg/src/main/java/org/bouncycastle/bcpg/ArmoredOutputStream.java",
            "pg/src/main/jdk1.4/org/bouncycastle/bcpg/ArmoredOutputStream.java",
            "pg/src/test/java/org/bouncycastle/bcpg/test/BCPGOutputStreamTest.java",
            "pg/src/test/java/org/bouncycastle/openpgp/test/ECDSAKeyPairTest.java",
            "pg/src/test/java/org/bouncycastle/openpgp/test/PGPv6SignatureTest.java");
    private final Path checkout, output, initScript;
    private BouncyCastleModel sourceModel;
    private Map<Path, String> preparedInputs;
    private Path baseline;

    NativeBouncyCastle(Path checkout, Path output, Path fixtures) {
        this.checkout = checkout;
        this.output = output;
        this.initScript = fixtures.resolve("bc-native.init.gradle");
    }

    BouncyCastleModel model() { return sourceModel; }
    Map<Path, String> preparedInputs() { return preparedInputs; }

    void prepare() throws Exception {
        prepare(null);
    }

    void prepare(VectorData data) throws Exception {
        Map<Path, String> original = trackedFingerprints(checkout);
        var stamps = new TreeMap<Path, byte[]>();
        for (String path : STAMPED) stamps.put(Path.of(path), Files.readAllBytes(checkout.resolve(path)));
        Path compilation = run("compile-baseline", data == null ? null : data.directory(), false, true);
        var actual = trackedFingerprints(checkout);
        var changed = new TreeSet<>(original.keySet());
        changed.addAll(actual.keySet());
        changed.removeIf(path -> java.util.Objects.equals(original.get(path), actual.get(path)));
        assertEquals(stamps.keySet(), changed, "Unexpected tracked mutations in the pinned native preparation");
        for (var entry : stamps.entrySet()) {
            byte[] prepared = Files.readAllBytes(checkout.resolve(entry.getKey()));
            assertArrayEquals(new String(entry.getValue(), StandardCharsets.UTF_8)
                    .replace("BCPG v1.85", "BCPG v1.85.2").getBytes(StandardCharsets.UTF_8), prepared,
                    "Only the upstream PG version-stamp delta is expected: " + entry.getKey());
            for (String phase : List.of("before", "prepared")) {
                Path saved = output.resolve("native-preparation").resolve(phase).resolve(entry.getKey());
                Files.createDirectories(saved.getParent());
                Files.write(saved, phase.equals("before") ? entry.getValue() : prepared);
            }
        }
        Files.write(output.resolve("native-preparation/changed-files.tsv"), changed.stream()
                .map(path -> path + "\t" + original.get(path) + "\t" + actual.get(path)).toList());
        Path modelFile = output.resolve("bc-model.json");
        var json = JsonParser.parseString(Files.readString(modelFile)).getAsJsonObject();
        assertEquals("9.1.0", json.get("gradleVersion").getAsString(), "Pinned native wrapper version");
        var model = BouncyCastleModel.read(checkout, modelFile);
        sourceModel = model;
        assertEquals(38, model.views().size(), "The pinned Gradle compilation inventory changed");
        for (String module : MODULES)
            assertTrue(model.views().stream().anyMatch(view -> view.task().equals(":" + module + ":compileJava")),
                    "Native module is missing: " + module);
        assertNativeCompilerTasks(compilation.resolve("tasks.json"), model,
                MODULES.stream().map(module -> ":" + module + ":jar").collect(java.util.stream.Collectors.toSet()));
        assertCompilerDiagnostics(compilation.resolve("gradle.log"));
        preparedInputs = Map.copyOf(inputFingerprints());
        Files.write(output.resolve("native-preparation/input-sha256.tsv"), new TreeMap<>(preparedInputs).entrySet().stream()
                .map(entry -> entry.getKey() + "\t" + entry.getValue()).toList());
    }

    void assertPreparedInputs() throws Exception {
        assertNotNull(preparedInputs, "Native preparation must precede cleanup execution");
        assertEquals(preparedInputs, inputFingerprints(), "Cleanup execution changed the prepared native baseline");
    }

    BouncyCastleVectors.Snapshot prepareAndTestBaseline(VectorData data) throws Exception {
        prepare(data);
        assertEquals(DATA_COMMIT, data.headCommit());
        data.verifyCurrent("Preparation changed pinned vectors");
        Path verified = run("baseline", data.directory(), true, true);
        compareTests(verified, verified);
        assertPreparedInputs();
        var verifiedVectors = data.verifyCurrent("Baseline tests changed pinned vectors");
        BouncyCastleTemporaryOutputs.release(verified);
        baseline = verified;
        return verifiedVectors;
    }

    static void requireVectorSpace(Path output, String phase) throws IOException {
        // A borrowed, already allocated tree requires no clone or second working tree.
        long required = reusableVectors() == null ? REQUIRED_FREE_BYTES : REUSE_FREE_BYTES;
        long available = Files.getFileStore(output).getUsableSpace();
        Files.writeString(output.resolve("space-" + phase + ".properties"),
                "required.bytes=" + required + "\navailable.bytes=" + available + "\nvector.mode="
                + (reusableVectors() == null ? "CLONE" : "BORROW") + "\n");
        assertTrue(available >= required, "Bouncy Castle qualification needs at least " + required
                + " free bytes for " + (reusableVectors() == null ? "the full vector clone and builds" : "fresh builds and evidence")
                + "; available=" + available + " at " + output + ". No vectors were omitted.");
    }

    static VectorData prepareVectors(Path output) throws Exception {
        requireVectorSpace(output, "vectors");
        Path reusable = reusableVectors();
        if (reusable != null) return BouncyCastleVectors.borrow(reusable, output,
                URI.create("https://github.com/bcgit/bc-test-data.git"), "refs/heads/main", DATA_COMMIT,
                DATA_TREE, 1851, DATA_BYTES);
        return exportVectors(output, URI.create("https://github.com/bcgit/bc-test-data.git"),
                "refs/heads/main", DATA_COMMIT, 1851, DATA_BYTES);
    }

    private static Path reusableVectors() {
        String path = System.getProperty("sandbox.cleanup.bcTestData");
        return path == null || path.isBlank() ? null : Path.of(path);
    }

    record VectorData(Path directory, String headCommit, BouncyCastleVectors.Snapshot pinned,
            boolean owned, BouncyCastleVectors.Lease lease) implements AutoCloseable {
        Map<Path, String> fingerprints() { return pinned.fingerprints(); }

        BouncyCastleVectors.Snapshot verifyCurrent(String phase) throws Exception {
            var current = BouncyCastleVectors.inspect(directory);
            assertEquals(pinned.tree(), current.tree(), phase + ": Git tree (paths, modes and blobs)");
            assertEquals(pinned.fingerprints(), current.fingerprints(), phase + ": SHA-256 inventory");
            BouncyCastleVectors.assertInventory(current, pinned.files(), pinned.bytes());
            return current;
        }

        @Override public void close() throws IOException {
            try {
                if (owned && Files.exists(directory)) FileUtils.delete(directory.toFile(), FileUtils.RECURSIVE | FileUtils.RETRY);
            } finally {
                if (lease != null) lease.close();
            }
        }
    }

    static VectorData exportVectors(Path output, URI remote, String ref, String commit,
            long expectedFiles, long expectedBytes) throws Exception {
        Path directory = output.resolve("bc-test-data"), privateClone = output.resolve("bc-test-data-git");
        assertFalse(Files.exists(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS), "Refuse an existing vector directory");
        assertFalse(Files.exists(privateClone, java.nio.file.LinkOption.NOFOLLOW_LINKS), "Refuse an existing private clone");
        boolean owned = false;
        try (var source = PinnedGitRepository.cloneAtCommitCompact(privateClone, remote, ref, commit)) {
            assertEquals(commit, source.headCommit());
            var snapshot = BouncyCastleVectors.inspect(source.directory());
            try (var repository = new FileRepositoryBuilder().setGitDir(privateClone.resolve(".git").toFile()).build()) {
                assertEquals(repository.resolve("HEAD^{tree}").name(), snapshot.tree(), "Checkout differs from pinned Git objects");
            }
            if (DATA_COMMIT.equals(commit)) assertEquals(DATA_TREE, snapshot.tree(), "Pinned vector tree identity");
            BouncyCastleVectors.assertInventory(snapshot, expectedFiles, expectedBytes);
            Files.createDirectory(directory);
            owned = true;
            // Same-volume renames preserve every name/byte without a second 4.65 GiB working tree.
            try (var entries = Files.list(source.directory())) {
                for (Path entry : entries.filter(path -> !path.getFileName().toString().equals(".git")).toList())
                    Files.move(entry, directory.resolve(entry.getFileName()), StandardCopyOption.ATOMIC_MOVE);
            }
            var data = new VectorData(directory, commit, snapshot, true, null);
            data.verifyCurrent("Export changed pinned vectors");
            BouncyCastleVectors.writeReceipt(output, remote, ref, commit, snapshot, "OWNED_EXPORT", directory);
            // The fixture closes JGit before deleting its now metadata-only private checkout.
            return data;
        } catch (Exception | Error failure) {
            if (owned) try {
                FileUtils.delete(directory.toFile(), FileUtils.RECURSIVE | FileUtils.RETRY);
            } catch (IOException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            throw failure;
        }
    }

    void verifyVariants(VectorData data) throws Exception {
        assertPreparedInputs();
        Map<Path, String> originalInputs = preparedInputs;
        // Release vectors immediately after native checks; the caller also handles earlier failures.
        try (data) {
            assertEquals(DATA_COMMIT, data.headCommit());
            data.verifyCurrent("Pinned vectors changed during cleanup preparation");
            assertNotNull(baseline, "The complete native baseline must pass before the cleanup matrix");
            Map<String, Path> validated = new LinkedHashMap<>();
            List<Path> executions;
            try (var files = Files.walk(output.resolve("corpus"))) {
                executions = files.filter(path -> path.getFileName().toString().equals("result.txt")
                        && output.resolve("corpus").relativize(path).getNameCount() == 3).sorted().toList();
            }
            assertFalse(executions.isEmpty(), "No cleanup executions to qualify natively");
            var receipts = new ArrayList<String>();
            for (Path result : executions) {
                assertEquals(originalInputs, inputFingerprints(), "Every candidate and reused receipt must start with identical native inputs");
                assertEquals("PASS", Files.readString(result).strip(), result.toString());
                Path evidence = result.getParent();
                Map<Path, byte[]> original = new LinkedHashMap<>();
                Map<Path, byte[]> delta = new TreeMap<>();
                for (String changed : Files.readAllLines(evidence.resolve("changed-files.txt"))) {
                    Path path = Path.of(changed).toAbsolutePath().normalize();
                    assertTrue(path.startsWith(checkout), "Cleanup changed a file outside the native checkout");
                    Path relative = checkout.relativize(path);
                    assertFalse(relative.startsWith(".sandbox-cleanup-projects"), "Cleanup changed synthetic compiler metadata: " + relative);
                    Path generated = evidence.resolve("generated").resolve(relative);
                    byte[] bytes = Files.exists(generated) ? Files.readAllBytes(generated) : null;
                    byte[] prior = Files.exists(path) ? Files.readAllBytes(path) : null;
                    assertFalse(Arrays.equals(prior, bytes), "Changed-file receipt contains an unchanged file");
                    original.put(path, prior);
                    delta.put(relative, bytes);
                }
                String digest = deltaDigest(delta);
                Path verified = delta.isEmpty() ? baseline : validated.get(digest);
                String mode = delta.isEmpty() ? "IDENTICAL_TO_BASELINE" : verified == null ? "EXECUTED" : "IDENTICAL_TO_VALIDATED_DELTA";
                try {
                    if (verified == null) {
                        data.verifyCurrent("Pinned vectors changed before native execution");
                        for (var entry : delta.entrySet()) writeOrDelete(checkout.resolve(entry.getKey()), entry.getValue());
                        verified = run("delta-" + digest, data.directory(), true, false);
                        data.verifyCurrent("Native tests changed pinned vectors");
                        compareTests(baseline, verified);
                        assertNoNewWarnings(baseline.resolve("gradle.log"), verified.resolve("gradle.log"), checkout);
                        var expectedInputs = new TreeMap<>(originalInputs);
                        for (var entry : delta.entrySet()) {
                            if (entry.getValue() == null) expectedInputs.remove(entry.getKey());
                            else expectedInputs.put(entry.getKey(), hash(entry.getValue()));
                        }
                        assertEquals(expectedInputs, inputFingerprints(), "Native build changed source inputs beyond the exact cleanup delta");
                        for (var entry : delta.entrySet()) {
                            Path path = checkout.resolve(entry.getKey());
                            assertArrayEquals(entry.getValue(), Files.exists(path) ? Files.readAllBytes(path) : null,
                                    "The native build overwrote a cleanup change (including generated sources): " + entry.getKey());
                        }
                        validated.put(digest, verified);
                    }
                    receipts.add(output.resolve("corpus").relativize(evidence) + "\t" + mode + "\t" + digest
                            + "\t" + output.relativize(verified));
                } finally {
                    for (var entry : original.entrySet()) writeOrDelete(entry.getKey(), entry.getValue());
                    for (var entry : original.entrySet())
                        assertArrayEquals(entry.getValue(), Files.exists(entry.getKey()) ? Files.readAllBytes(entry.getKey()) : null,
                                "Native qualification failed to restore source: " + entry.getKey());
                    assertEquals(originalInputs, inputFingerprints(), "Native input inventory was not restored");
                    Files.write(output.resolve("native-qualification.tsv"), receipts);
                }
                if (mode.equals("EXECUTED")) BouncyCastleTemporaryOutputs.release(verified);
            }
            assertEquals(executions.size(), receipts.size(), "Incomplete native qualification");
            data.verifyCurrent("Pinned vectors changed before final acceptance");
        }
    }

    /** Executes one complete assigned delta from a separately verified portable matrix. */
    Path verifyDelta(VectorData data, Map<Path, byte[]> delta, Path verifiedBaseline, Path baselineCheckout) throws Exception {
        assertFalse(delta.isEmpty(), "Unchanged mappings reuse the full baseline and are not native jobs");
        assertPreparedInputs();
        var original = new TreeMap<Path, byte[]>();
        for (var entry : delta.entrySet()) {
            Path path = checkout.resolve(entry.getKey()).normalize();
            assertTrue(path.startsWith(checkout) && !entry.getKey().isAbsolute(), "Delta escapes native checkout");
            byte[] bytes = Files.exists(path) ? Files.readAllBytes(path) : null;
            assertFalse(Arrays.equals(bytes, entry.getValue()), "Native delta contains unchanged bytes");
            original.put(path, bytes);
        }
        Path verified;
        try {
            for (var entry : delta.entrySet()) writeOrDelete(checkout.resolve(entry.getKey()), entry.getValue());
            data.verifyCurrent("Vectors changed before native execution");
            // Export the compiler/test model of THIS execution, not the preparation model.
            verified = run("delta-" + deltaDigest(delta), data.directory(), true, true);
            data.verifyCurrent("Native tests changed pinned vectors");
            compareTests(verifiedBaseline, verified);
            assertNoNewWarnings(verifiedBaseline.resolve("gradle.log"), verified.resolve("gradle.log"), baselineCheckout, checkout);
            var expected = new TreeMap<>(preparedInputs);
            for (var entry : delta.entrySet()) {
                if (entry.getValue() == null) expected.remove(entry.getKey());
                else expected.put(entry.getKey(), hash(entry.getValue()));
            }
            var actual = inputFingerprints();
            assertEquals(expected, actual, "Native build changed inputs beyond the exact cleanup delta");
            var portable = new TreeMap<String, String>();
            actual.forEach((path, hash) -> portable.put(path.toString().replace('\\', '/'), hash));
            Files.writeString(verified.resolve("inputs-after-native.json"), new com.google.gson.Gson().toJson(portable));
            for (var entry : delta.entrySet()) {
                Path path = checkout.resolve(entry.getKey());
                assertArrayEquals(entry.getValue(), Files.exists(path) ? Files.readAllBytes(path) : null,
                        "Native build overwrote a cleanup change: " + entry.getKey());
            }
        } finally {
            for (var entry : original.entrySet()) writeOrDelete(entry.getKey(), entry.getValue());
            assertPreparedInputs();
            for (var entry : original.entrySet()) assertArrayEquals(entry.getValue(),
                    Files.exists(entry.getKey()) ? Files.readAllBytes(entry.getKey()) : null, "Delta was not restored");
        }
        // The caller rechecks the restored portable context, including live vectors, before sealing this result.
        return verified;
    }

    private Path run(String name, Path data, boolean tests, boolean model) throws Exception {
        Path evidence = Files.createDirectories(output.resolve("native").resolve(name));
        Path results = evidence.resolve("tests");
        assertFalse(Files.exists(results), "Refuse stale native test results: " + results);
        var command = new ArrayList<String>();
        command.add(System.getProperty("sandbox.cleanup.gradle", checkout.resolve("gradlew").toString()));
        if (Boolean.getBoolean("sandbox.cleanup.gradleOffline")) command.add("--offline");
        command.addAll(List.of("--no-daemon", "--no-parallel", "--no-configuration-cache", "--no-build-cache",
                "--console=plain", "--stacktrace", "--rerun-tasks", "--max-workers="
                + Integer.getInteger("sandbox.cleanup.workers", Runtime.getRuntime().availableProcessors()),
                "--init-script", initScript.toString(), "-Dsandbox.bc.results=" + results,
                "-Dsandbox.bc.outcomes=" + evidence.resolve("tasks.json"),
                "-Dsandbox.bc.model=" + output.resolve("bc-model.json")));
        if (tests) command.add("-Dsandbox.bc.temporary=" + Files.createDirectory(evidence.resolve("temporary-test-output")));
        // Recompile against fresh output so stale classes cannot satisfy a removed declaration.
        command.addAll(MODULES.stream().map(module -> ":" + module + ":clean").toList());
        command.add(model ? "sandboxModel" : "sandboxCompile");
        if (tests) command.addAll(TESTS);
        Files.write(evidence.resolve("command.txt"), command);
        var builder = new ProcessBuilder(command).directory(checkout.toFile()).redirectErrorStream(true)
                .redirectOutput(evidence.resolve("gradle.log").toFile());
        Path home = evidence.resolve("home");
        Files.createDirectory(home);
        configureNativeEnvironment(builder.environment(), data, home);
        System.out.println("NATIVE " + name + " " + evidence);
        Process process = builder.start();
        try {
            assertTrue(process.waitFor(180, TimeUnit.MINUTES), "Native qualification timed out: " + evidence);
            Files.writeString(evidence.resolve("exit-code.txt"), Integer.toString(process.exitValue()));
            assertEquals(0, process.exitValue(), "Native build or tests failed: " + evidence.resolve("gradle.log"));
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
        if (sourceModel != null) {
            assertNativeCompilerTasks(evidence.resolve("tasks.json"), sourceModel,
                    MODULES.stream().map(module -> ":" + module + ":jar").collect(java.util.stream.Collectors.toSet()));
            assertCompilerDiagnostics(evidence.resolve("gradle.log"));
        }
        if (tests) assertExecutedTests(evidence);
        return evidence;
    }

    static void assertExecutedTests(Path evidence) throws IOException {
        assertEquals("0", Files.readString(evidence.resolve("exit-code.txt")).strip(), "Native process must exit successfully");
        var outcomes = JsonParser.parseString(Files.readString(evidence.resolve("tasks.json"))).getAsJsonArray();
        assertEquals(new TreeSet<>(TESTS), outcomes.asList().stream().map(element -> element.getAsJsonObject())
                .filter(row -> row.get("kind").getAsString().equals("test"))
                .map(row -> row.get("task").getAsString()).collect(java.util.stream.Collectors.toCollection(TreeSet::new)),
                "Exact native test task inventory");
        for (String task : TESTS) {
                var matches = outcomes.asList().stream().map(element -> element.getAsJsonObject())
                        .filter(row -> row.get("task").getAsString().equals(task)).toList();
                assertEquals(1, matches.size(), "Missing or duplicate native test task: " + task);
                var state = matches.getFirst();
                assertTrue(state.has("failure") && state.get("failure").isJsonNull(), "Native test task declares failure: " + state);
                assertTrue(state.get("didWork").getAsBoolean(), "Native tests did not execute: " + state);
                assertFalse(state.get("noSource").getAsBoolean() || state.get("skipped").getAsBoolean()
                        || state.get("upToDate").getAsBoolean(), "Native test task was skipped: " + state);
        }
    }

    static void configureDiagnosticLocale(Map<String, String> environment) {
        environment.put("LC_ALL", "C.UTF-8");
        environment.put("JAVA_TOOL_OPTIONS", environment.getOrDefault("JAVA_TOOL_OPTIONS", "")
                + " -Duser.language=en -Duser.country=US");
    }

    static void configureNativeEnvironment(Map<String, String> environment, Path data, Path privateHome) throws IOException {
        assertFalse(environment.containsKey("CISCO_EST_SERVER_HOME"), "External EST servers are outside this pinned qualification context");
        Path gradleHome = Path.of(environment.getOrDefault("GRADLE_USER_HOME",
                Path.of(System.getProperty("user.home"), ".gradle").toString())).toAbsolutePath().normalize();
        for (String external : List.of("init.gradle", "init.gradle.kts", "init.d", "gradle.properties")) {
            assertTrue(Files.notExists(gradleHome.resolve(external), java.nio.file.LinkOption.NOFOLLOW_LINKS),
                    "External Gradle init/properties are outside the qualification context: " + gradleHome.resolve(external));
        }
        environment.clear();
        environment.put("HOME", privateHome.toString());
        environment.put("GRADLE_USER_HOME", gradleHome.toString());
        environment.put("PATH", Path.of(System.getProperty("java.home"), "bin") + ":/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        environment.put("JAVA_HOME", System.getProperty("java.home"));
        environment.put("BC_JDK25", System.getProperty("java.home"));
        if (data != null) environment.put("BC_TEST_DATA_HOME", data.toString());
        configureDiagnosticLocale(environment);
        environment.put("JAVA_TOOL_OPTIONS", environment.get("JAVA_TOOL_OPTIONS") + " -Duser.home=\""
                + privateHome.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
    }

    static void assertNativeCompilerTasks(Path outcomes, BouncyCastleModel model, Set<String> jars) throws IOException {
        var states = new TreeMap<String, JsonObject>();
        for (var row : JsonParser.parseString(Files.readString(outcomes)).getAsJsonArray()) {
            var state = row.getAsJsonObject();
            String kind = state.get("kind").getAsString();
            if (kind.equals("compile") || kind.equals("jar"))
                assertNull(states.put(state.get("task").getAsString(), state), "Duplicate compiler/JAR task outcome");
        }
        var populated = new TreeSet<>(jars);
        model.views().forEach(view -> populated.add(view.task()));
        var expected = new TreeSet<>(populated);
        model.empty().forEach(empty -> expected.add(empty.task()));
        assertEquals(expected, states.keySet(), "Native compiler/JAR task inventory changed");
        states.values().forEach(state -> assertTrue(state.has("failure") && state.get("failure").isJsonNull(),
                "Native compiler/JAR task declares failure: " + state));
        for (String task : populated) {
            var state = states.get(task);
            assertTrue(state.get("didWork").getAsBoolean(), "Native compile/JAR did not execute: " + state);
            assertFalse(state.get("noSource").getAsBoolean() || state.get("skipped").getAsBoolean()
                    || state.get("upToDate").getAsBoolean(), "Populated native task was skipped: " + state);
        }
        for (var empty : model.empty()) assertTrue(states.get(empty.task()).get("noSource").getAsBoolean(),
                "Declared empty native context changed: " + empty.task());
    }

    private Map<Path, String> inputFingerprints() throws Exception {
        Map<Path, String> result = trackedFingerprints(checkout);
        assertNotNull(sourceModel, "Prepare the native source model before qualifying variants");
        for (var view : sourceModel.views()) for (String root : view.roots()) {
            if (!Files.isDirectory(Path.of(root))) continue;
            try (var files = Files.walk(Path.of(root))) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList())
                    result.put(checkout.relativize(file), hash(file));
            }
        }
        return result;
    }

    private static Map<Path, String> trackedFingerprints(Path checkout) throws Exception {
        var result = new TreeMap<Path, String>();
        try (var repository = new FileRepositoryBuilder().findGitDir(checkout.toFile()).build()) {
            var index = repository.readDirCache();
            for (int i = 0; i < index.getEntryCount(); i++) {
                Path path = Path.of(index.getEntry(i).getPathString());
                if (Files.exists(checkout.resolve(path))) result.put(path, hash(checkout.resolve(path)));
            }
        }
        return result;
    }

    static Map<Path, String> vectorFingerprints(Path checkout) throws Exception {
        checkout = BouncyCastleVectors.checkedDirectory(checkout);
        final Path root = checkout;
        var result = new TreeMap<Path, String>();
        try (var paths = Files.walk(checkout)) {
            for (Path path : paths.filter(path -> !path.equals(root) && !path.startsWith(root.resolve(".git"))).toList()) {
                assertFalse(Files.isSymbolicLink(path), "Unexpected vector symlink: " + path);
                if (Files.isDirectory(path)) result.put(checkout.relativize(path), "DIRECTORY");
                else {
                    assertTrue(Files.isRegularFile(path), "Unexpected native vector entry: " + path);
                    result.put(checkout.relativize(path), hash(path));
                }
            }
        }
        return result;
    }

    static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static String hash(Path path) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(path), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static void compareTests(Path baseline, Path actual) throws IOException {
        for (String task : TESTS) {
            String directory = task.substring(1).replace(':', '-');
            NativeTestInventory.compare(baseline.resolve("tests").resolve(directory), actual.resolve("tests").resolve(directory),
                    actual.resolve(directory + "-comparison.json"));
        }
    }

    static String deltaDigest(Map<Path, byte[]> delta) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (var entry : new TreeMap<>(delta).entrySet()) {
            digest.update(entry.getKey().toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update((byte) (entry.getValue() == null ? 0 : 1));
            if (entry.getValue() != null) digest.update(MessageDigest.getInstance("SHA-256").digest(entry.getValue()));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeOrDelete(Path path, byte[] bytes) throws IOException {
        if (bytes == null) Files.deleteIfExists(path);
        else { Files.createDirectories(path.getParent()); Files.write(path, bytes); }
    }

    static void assertNoNewWarnings(Path before, Path after, Path checkout) throws IOException {
        assertNoNewWarnings(before, after, checkout, checkout);
    }

    static void assertNoNewWarnings(Path before, Path after, Path beforeCheckout, Path afterCheckout) throws IOException {
        Map<String, Long> baseline = diagnostics(before, beforeCheckout).warnings(), actual = diagnostics(after, afterCheckout).warnings();
        actual.forEach((warning, count) -> assertTrue(count <= baseline.getOrDefault(warning, 0L),
                "New native compiler warning: " + warning + " (" + count + ")"));
    }

    private void assertCompilerDiagnostics(Path log) throws IOException {
        assertCompilerDiagnostics(log, sourceModel, checkout);
    }

    static void assertCompilerDiagnostics(Path log, BouncyCastleModel model, Path checkout) throws IOException {
        assertEquals(model.views().stream().map(BouncyCastleModel.View::task)
                        .collect(java.util.stream.Collectors.toSet()), diagnostics(log, checkout).tasks(),
                "Native diagnostic inventory does not cover every populated compiler task");
    }

    private record Diagnostics(Map<String, Long> warnings, Set<String> tasks) { }

    private static Diagnostics diagnostics(Path log, Path checkout) throws IOException {
        var pattern = Pattern.compile("^(.*\\.java):[0-9]+: warning: (.*)$");
        // javac can report additional absolute source paths inside a diagnostic
        // (for example -Xlint:auxiliaryclass), not only in the leading location.
        var checkoutPath = Pattern.compile("(?<![\\w/\\\\.-])"
                + Pattern.quote(checkout.toString() + java.io.File.separator));
        var result = new TreeMap<String, Long>();
        var tasks = new TreeSet<String>();
        var jars = MODULES.stream().map(module -> ":" + module + ":jar").collect(java.util.stream.Collectors.toSet());
        String task = null;
        String context = null;
        try (var lines = Files.newBufferedReader(log, StandardCharsets.UTF_8)) {
            for (String line; (line = lines.readLine()) != null;) {
                if (line.startsWith("> Task ")) {
                    assertNull(context, "Gradle task changed before compiler diagnostics ended");
                    task = line.substring("> Task ".length()).split(" ", 2)[0];
                } else if (line.startsWith("SANDBOX_JAVAC_BEGIN\t")) {
                    assertNull(context, "Overlapping native diagnostic contexts; parallel compilation is unsupported");
                    context = line.substring("SANDBOX_JAVAC_BEGIN\t".length());
                    assertTrue(tasks.add(context), "Duplicate native diagnostic context: " + context);
                } else if (line.startsWith("SANDBOX_JAVAC_END\t")) {
                    assertNotNull(context, "Native diagnostic end without a start");
                    assertEquals(context, line.substring("SANDBOX_JAVAC_END\t".length()), "Mismatched native diagnostic context");
                    context = null;
                } else {
                    assertFalse(line.contains("only showing the first") && line.contains("warnings"), "Truncated native compiler diagnostics");
                    var matcher = pattern.matcher(line);
                    String warning = matcher.matches() ? matcher.group(1) + ": " + matcher.group(2)
                            : line.startsWith("warning: ") ? line : null;
                    if (warning != null) {
                        warning = checkoutPath.matcher(warning).replaceAll("@checkout/");
                        String owner = context != null ? context : line.startsWith("warning: ") && jars.contains(task) ? task : null;
                        assertNotNull(owner, "Unattributed native compiler warning: " + warning);
                        result.merge(owner + "\t" + warning, 1L, Long::sum);
                    }
                }
            }
        }
        assertNull(context, "Unfinished native diagnostic context");
        return new Diagnostics(result, tasks);
    }
}
