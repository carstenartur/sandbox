/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.sandbox.jdt.triggerpattern.test.policy.NativeTestInventory;

/** Versioned successful matrix handoff; only the aggregate gate grants complete qualification. */
final class BouncyCastleCheckpoint {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int VERSION = 1;
    static final String BASELINE = "BASELINE";
    record Change(String path, String before, String after, String payload) { }
    record Matrix(int version, String status, String commit, String run, String producer, String originalCheckout,
            Map<String, String> context, Map<String, String> inputs, Map<String, String> assignments,
            Map<String, List<Change>> deltas, Map<String, String> files) { }
    record NativeResult(int version, String status, String commit, String run, String producer, String checkpoint,
            String delta, String checkout, Map<String, String> files) { }
    record Loaded(Path root, String digest, Matrix matrix, BouncyCastleModel model) {
        Path baseline() { return root.resolve("baseline"); }
    }

    private BouncyCastleCheckpoint() { }

    static Loaded create(Path checkout, Path output, String commit, Map<String, String> context,
            NativeBouncyCastle nativeBuild, Set<String> profiles) throws Exception {
        Path root = output.resolve("checkpoint");
        assertFalse(Files.exists(root), "Refuse an existing checkpoint");
        Files.createDirectory(root);
        for (String name : List.of("corpus", "native-preparation", "helper-inputs", "bc-model.json",
                "test-data-identity.txt", "test-data-sha256.tsv", "test-data-storage.properties", "source-identity.txt", "product-commit.txt",
                "product-SHA256SUMS", "helper-compile.log", "org.sandbox.qa.cleanup.corpus_1.0.0.jar")) {
            copy(output.resolve(name), root.resolve(name));
        }
        copy(output.resolve("native/baseline"), root.resolve("baseline"));
        var inputs = new TreeMap<String, String>();
        nativeBuild.preparedInputs().forEach((path, hash) -> inputs.put(relative(path), hash));
        var assignments = new TreeMap<String, String>();
        var deltas = new TreeMap<String, List<Change>>();
        for (Path result : results(root.resolve("corpus"))) {
            String key = relative(root.resolve("corpus").relativize(result.getParent()));
            List<Change> changes = changes(root, checkout, inputs, key);
            String digest = changes.isEmpty() ? BASELINE : deltaDigest(root, changes);
            assignments.put(key, digest);
            if (!changes.isEmpty()) deltas.putIfAbsent(digest, changes);
        }
        var matrix = new Matrix(VERSION, "MATRIX_COMPLETE", commit, runIdentity(), producerIdentity(), checkout.toString(),
                new TreeMap<>(context), inputs, assignments, deltas, fileManifest(root));
        String digest = seal(root, "matrix.json", matrix);
        var loaded = read(root, digest, commit, profiles, output.resolve("checkpoint-verification"));
        Path github = optionalPath("githubOutput");
        if (github != null) {
            Files.writeString(github, "checkpoint_sha=" + digest + "\n"
                    + BouncyCastleDispatch.outputs(deltas.keySet()), StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        }
        return loaded;
    }

    static Loaded read(Path root, String expected, String commit, Set<String> profiles, Path verification) throws Exception {
        requireDigest(expected);
        assertEquals(expected, NativeBouncyCastle.hash(root.resolve("matrix.json")), "Checkpoint digest must match the producing job");
        assertEquals(expected, Files.readString(root.resolve("matrix.sha256")).strip(), "Checkpoint seal mismatch");
        Matrix matrix = JSON.fromJson(Files.readString(root.resolve("matrix.json")), Matrix.class);
        validateMatrixHeader(matrix, commit);
        verifyFiles(root, matrix.files(), Set.of("matrix.json", "matrix.sha256"));
        assertEquals(commit, Files.readString(root.resolve("product-commit.txt")).strip(), "Product identity changed");
        assertEquals(NativeBouncyCastle.COMMIT, matrix.context().get("source.commit"));
        assertEquals(NativeBouncyCastle.DATA_COMMIT, matrix.context().get("vectors.commit"));
        assertEquals(NativeBouncyCastle.DATA_TREE, matrix.context().get("vectors.tree"));
        assertEquals(BouncyCastleContext.treeDigest(root.resolve("helper-inputs"), false), matrix.context().get("helper.inputs"));
        UpstreamCleanupTest.verifyBcCorpus(root.resolve("corpus"), profiles);
        BouncyCastleModel model = JSON.fromJson(Files.readString(root.resolve("bc-model.json")), BouncyCastleModel.class);
        var expectedProjects = model.views().stream().map(BouncyCastleModel.View::name).collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        var actualProjects = new TreeSet<>(List.of(UpstreamCleanupTest.properties(root.resolve("corpus/receipt.properties"))
                .getProperty("project.names").split(",")));
        assertEquals(expectedProjects, actualProjects, "Matrix must cover the actual native compilation inventory");
        validateAssignments(matrix.assignments(), matrix.deltas().keySet(), expectedProjects, profiles);
        var observedDeltas = new TreeSet<String>();
        for (Path result : results(root.resolve("corpus"))) {
            String key = relative(root.resolve("corpus").relativize(result.getParent()));
            List<Change> changes = changes(root, Path.of(matrix.originalCheckout()), matrix.inputs(), key);
            String actual = changes.isEmpty() ? BASELINE : deltaDigest(root, changes);
            assertEquals(matrix.assignments().get(key), actual, "Matrix delta bytes do not match their assignment: " + key);
            if (!changes.isEmpty()) observedDeltas.add(actual);
        }
        assertEquals(matrix.deltas().keySet(), observedDeltas, "Unreferenced or missing native delta");
        for (var delta : matrix.deltas().entrySet()) {
            requireDigest(delta.getKey());
            assertFalse(delta.getValue().isEmpty(), "Empty deltas must map to the native baseline");
            assertEquals(delta.getKey(), deltaDigest(root, delta.getValue()), "Delta payload was modified");
            for (Change change : delta.getValue()) assertEquals(matrix.inputs().get(change.path()), change.before(), "Delta baseline hash changed");
        }
        Map<String, String> contextInputs = new Gson().fromJson(matrix.context().get("prepared.inputs"),
                new TypeToken<Map<String, String>>() { }.getType());
        assertEquals(matrix.inputs(), contextInputs, "Prepared input identity and delta baseline disagree");
        assertEquals(NativeBouncyCastle.hash(root.resolve("product-SHA256SUMS")), matrix.context().get("product.checksums"));
        assertEquals(commit, matrix.context().get("product.commit"));
        assertEquals(NativeBouncyCastle.hash(root.resolve("org.sandbox.qa.cleanup.corpus_1.0.0.jar")), matrix.context().get("helper.binary"));
        verifyNative(root.resolve("baseline"), model, Path.of(matrix.originalCheckout()));
        compare(root.resolve("baseline"), root.resolve("baseline"), verification.resolve("baseline"));
        return new Loaded(root, expected, matrix, model);
    }

    static void validateAssignments(Map<String, String> assignments, Set<String> deltas,
            Set<String> projects, Set<String> profiles) {
        var expected = new TreeSet<String>();
        for (String project : projects) for (String profile : profiles) expected.add(project + "/" + profile);
        assertEquals(expected, assignments.keySet(), "Missing or extra matrix keys");
        var referenced = new TreeSet<String>();
        assignments.values().forEach(value -> { if (!BASELINE.equals(value)) { requireDigest(value); referenced.add(value); } });
        assertEquals(deltas, referenced, "Missing or extra native digest assignments");
    }

    static void validateMatrixHeader(Matrix matrix, String commit) {
        assertEquals(VERSION, matrix.version(), "Unsupported matrix checkpoint schema");
        assertEquals("MATRIX_COMPLETE", matrix.status(), "Only a fully successful matrix may be imported");
        assertEquals(commit, matrix.commit(), "Product and harness must use this exact checkout commit");
        assertEquals(runIdentity(), matrix.run(), "Checkpoint belongs to another execution run");
        assertEquals(expectedProducer("bc-matrix"), matrix.producer(), "Unexpected matrix producer");
    }

    static void validateNativeHeader(NativeResult result, Loaded checkpoint, String commit, String artifact) {
        assertEquals(VERSION, result.version(), "Unsupported native result schema");
        assertEquals("NATIVE_DELTA_COMPLETE", result.status(), "Incomplete native result");
        assertEquals(commit, result.commit(), "Native result uses another product/harness commit");
        assertEquals(runIdentity(), result.run(), "Native result belongs to another run");
        assertEquals(expectedProducer(BouncyCastleDispatch.producer(checkpoint.matrix().deltas().keySet(), result.delta())),
                result.producer(), "Unexpected native result producer");
        assertEquals(checkpoint.digest(), result.checkpoint(), "Native result uses another matrix checkpoint");
        assertTrue(checkpoint.matrix().deltas().containsKey(result.delta()), "Unexpected native delta");
        assertEquals("bc-native-result-" + result.delta(), artifact, "Artifact name does not match its assigned native digest");
    }

    static Map<Path, byte[]> delta(Loaded checkpoint, String id) throws Exception {
        requireDigest(id);
        List<Change> changes = checkpoint.matrix().deltas().get(id);
        assertNotNull(changes, "Digest is not assigned by this successful matrix");
        return payload(checkpoint.root(), changes);
    }

    private static List<Change> changes(Path root, Path checkout, Map<String, String> inputs, String key) throws Exception {
        Path evidence = safe(root.resolve("corpus"), key);
        var changes = new TreeMap<String, Change>();
        for (String line : Files.readAllLines(evidence.resolve("changed-files.txt"))) {
            Path absolute = Path.of(line);
            assertTrue(absolute.isAbsolute() && absolute.normalize().equals(absolute) && absolute.startsWith(checkout), "Invalid changed source path");
            String path = relative(checkout.relativize(absolute));
            assertFalse(path.startsWith(".sandbox-cleanup-projects/"), "Synthetic compiler metadata is not a source delta");
            String location = "corpus/" + key + "/generated/" + path;
            Path generated = safe(root, location);
            String after = Files.exists(generated, LinkOption.NOFOLLOW_LINKS) ? NativeBouncyCastle.hash(generated) : null;
            String before = inputs.get(path);
            assertNotEquals(before, after, "Changed-file receipt contains unchanged bytes: " + path);
            assertNull(changes.put(path, new Change(path, before, after, after == null ? null : location)), "Duplicate changed source");
        }
        return List.copyOf(changes.values());
    }

    private static String deltaDigest(Path root, List<Change> changes) throws Exception {
        return NativeBouncyCastle.deltaDigest(payload(root, changes));
    }

    private static Map<Path, byte[]> payload(Path root, List<Change> changes) throws Exception {
        var delta = new TreeMap<Path, byte[]>();
        for (Change change : changes) {
            Path relative = Path.of(change.path());
            safe(Path.of("/source"), change.path());
            assertFalse(delta.containsKey(relative), "Duplicate delta path");
            byte[] bytes = change.after() == null ? null : Files.readAllBytes(safe(root, change.payload()));
            assertEquals(change.after() == null, change.payload() == null, "Inconsistent deletion payload");
            if (bytes != null) assertEquals(change.after(), NativeBouncyCastle.hash(bytes), "Delta byte hash mismatch");
            assertNotEquals(change.before(), change.after(), "No-op entry in native delta");
            delta.put(relative, bytes);
        }
        return delta;
    }

    static void writeNative(Loaded checkpoint, String id, String commit, Path checkout, Path output,
            Map<String, String> before, Map<String, String> after, Path run) throws Exception {
        assertEquals(checkpoint.matrix().context(), before, "Fresh native context differs from the matrix baseline");
        BouncyCastleContext.assertStableAfterDelta(before, after, checkpoint.matrix().deltas().get(id));
        verifyGeneratedInputs(checkpoint, id, before, after, run);
        Path root = output.resolve("native-result");
        assertFalse(Files.exists(root), "Refuse a stale native result");
        BouncyCastleTemporaryOutputs.release(run);
        Files.createDirectory(root);
        copy(run, root.resolve("run"));
        copy(output.resolve("native/compile-baseline"), root.resolve("prepare"));
        copy(output.resolve("bc-model.json"), root.resolve("fresh-model.json"));
        Files.writeString(root.resolve("context-before.json"), JSON.toJson(new TreeMap<>(before)));
        Files.writeString(root.resolve("context-after.json"), JSON.toJson(new TreeMap<>(after)));
        var result = new NativeResult(VERSION, "NATIVE_DELTA_COMPLETE", commit, runIdentity(), producerIdentity(), checkpoint.digest(), id,
                checkout.toString(), fileManifest(root));
        seal(root, "native.json", result);
    }

    static void aggregate(Loaded checkpoint, Path results, String commit, Path output) throws Exception {
        var accepted = new TreeSet<String>();
        var receipts = new ArrayList<String>();
        if (Files.exists(results)) {
            assertFalse(Files.isSymbolicLink(results), "Symbolic aggregate result directory");
            try (var folders = Files.list(results)) {
                for (Path root : folders.sorted().toList()) {
                    Verified verified = verifyOne(checkpoint, root, commit, output);
                    assertTrue(accepted.add(verified.delta()), "Duplicate native delta result");
                    receipts.add(verified.delta() + "\t" + verified.seal());
                }
            }
        }
        finish(checkpoint, accepted, receipts, output);
    }

    record Verified(String delta, String producer, String seal) { }

    static Verified verifyOne(Loaded checkpoint, Path root, String commit, Path output) throws Exception {
        assertTrue(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS), "Unexpected aggregate input: " + root);
        String seal = Files.readString(root.resolve("native.sha256")).strip();
        requireDigest(seal);
        assertEquals(seal, NativeBouncyCastle.hash(root.resolve("native.json")), "Modified native result manifest");
        NativeResult result = JSON.fromJson(Files.readString(root.resolve("native.json")), NativeResult.class);
        validateNativeHeader(result, checkpoint, commit, root.getFileName().toString());
        verifyFiles(root, result.files(), Set.of("native.json", "native.sha256"));
        Map<String, String> before = readMap(root.resolve("context-before.json"));
        Map<String, String> after = readMap(root.resolve("context-after.json"));
        assertEquals(checkpoint.matrix().context(), before, "Native context was not identical to the matrix");
        BouncyCastleContext.assertStableAfterDelta(before, after, checkpoint.matrix().deltas().get(result.delta()));
        Path actualCheckout = Path.of(result.checkout());
        Path run = root.resolve("run");
        verifyNative(run, checkpoint.model(), actualCheckout);
        verifyCompile(root.resolve("prepare"), checkpoint.model(), actualCheckout);
        NativeBouncyCastle.assertNoNewWarnings(checkpoint.baseline().resolve("gradle.log"), root.resolve("prepare/gradle.log"),
                Path.of(checkpoint.matrix().originalCheckout()), actualCheckout);
        compare(checkpoint.baseline(), run, output.resolve("comparisons/" + result.delta()));
        NativeBouncyCastle.assertNoNewWarnings(checkpoint.baseline().resolve("gradle.log"), run.resolve("gradle.log"),
                Path.of(checkpoint.matrix().originalCheckout()), actualCheckout);
        verifyGeneratedInputs(checkpoint, result.delta(), before, after, run);
        return new Verified(result.delta(), result.producer(), seal);
    }

    private static void verifyGeneratedInputs(Loaded checkpoint, String id, Map<String, String> before,
            Map<String, String> after, Path run) throws Exception {
        var baseline = new TreeMap<Path, String>();
        checkpoint.matrix().inputs().forEach((path, hash) -> baseline.put(Path.of(path), hash));
        var plan = BouncyCastleGeneratedSources.plan(baseline, delta(checkpoint, id));
        var expectedInputs = new TreeMap<String, String>();
        plan.expectedInputs(baseline).forEach((path, hash) -> expectedInputs.put(BouncyCastleGeneratedSources.portable(path), hash));
        assertEquals(expectedInputs, readMap(run.resolve("inputs-after-native.json")),
                "Native inputs differ from the exact delta and its pinned generated consequences");
        plan.verifyReceipt(run);
        for (Path path : plan.effective().keySet()) {
            String task = BouncyCastleGeneratedSources.generator(path);
            if (task == null) continue;
            String context = task.equals(":jmail:copyTask") ? "compile/bc-jmail-main/files" : "compile/bc-mls-main/files";
            String expected = "@checkout/" + BouncyCastleGeneratedSources.portable(path);
            for (var inventory : List.of(before, after)) {
                assertNotNull(inventory.get(context), "Missing generator compiler context");
                assertTrue(List.of(JSON.fromJson(inventory.get(context), String[].class)).contains(expected),
                        "Generated source not selected by its native compiler: " + path);
            }
        }
    }

    static void finish(Loaded checkpoint, Set<String> accepted, List<String> receipts, Path output) throws Exception {
        assertEquals(checkpoint.matrix().deltas().keySet(), accepted, "Incomplete native delta coverage");
        var mappings = new ArrayList<String>();
        checkpoint.matrix().assignments().forEach((key, digest) -> mappings.add(key + "\t" + digest));
        Files.write(output.resolve("native-qualification.tsv"), mappings);
        Files.write(output.resolve("accepted-native-results.tsv"), receipts);
        Files.writeString(output.resolve("checkpoint-sha256.txt"), checkpoint.digest() + "\n");
        Files.writeString(output.resolve("qualification-status.txt"), "PASS\n");
    }

    static void verifyNative(Path evidence, BouncyCastleModel model, Path checkout) throws Exception {
        NativeBouncyCastle.assertExecutedTests(evidence);
        verifyCompile(evidence, model, checkout);
    }

    private static void verifyCompile(Path evidence, BouncyCastleModel model, Path checkout) throws Exception {
        assertEquals("0", Files.readString(evidence.resolve("exit-code.txt")).strip());
        Set<String> jars = Set.of("core", "util", "pg", "pkix", "prov", "tls", "test", "mls", "mail", "jmail")
                .stream().map(module -> ":" + module + ":jar").collect(java.util.stream.Collectors.toSet());
        NativeBouncyCastle.assertNativeCompilerTasks(evidence.resolve("tasks.json"), model, jars);
        NativeBouncyCastle.assertCompilerDiagnostics(evidence.resolve("gradle.log"), model, checkout);
    }

    private static void compare(Path baseline, Path actual, Path output) throws Exception {
        Files.createDirectories(output);
        for (String task : NativeBouncyCastle.TESTS) {
            String name = task.substring(1).replace(':', '-');
            NativeTestInventory.compare(baseline.resolve("tests/" + name), actual.resolve("tests/" + name), output.resolve(name + ".json"));
        }
    }

    static Map<String, String> readMap(Path file) throws Exception {
        return JSON.fromJson(Files.readString(file), new TypeToken<TreeMap<String, String>>() { }.getType());
    }

    static Map<String, String> fileManifest(Path root) throws Exception {
        var files = new TreeMap<String, String>();
        try (var walk = Files.walk(root)) {
            for (Path path : walk.sorted().toList()) {
                var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                assertFalse(attributes.isSymbolicLink(), "Symbolic checkpoint member: " + path);
                if (attributes.isDirectory()) continue;
                assertTrue(attributes.isRegularFile(), "Unexpected checkpoint member: " + path);
                files.put(relative(root.relativize(path)), NativeBouncyCastle.hash(path));
            }
        }
        return files;
    }

    static void verifyFiles(Path root, Map<String, String> expected, Set<String> envelope) throws Exception {
        expected.forEach((path, hash) -> { safe(root, path); requireDigest(hash); });
        assertTrue(java.util.Collections.disjoint(expected.keySet(), envelope), "Envelope must not occur in its payload manifest");
        var actual = new TreeMap<>(fileManifest(root));
        envelope.forEach(actual::remove);
        assertEquals(expected, actual, "Checkpoint payload is missing, additional or modified");
    }

    static String seal(Path root, String name, Object value) throws Exception {
        Files.writeString(root.resolve(name), JSON.toJson(value) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        String digest = NativeBouncyCastle.hash(root.resolve(name));
        Files.writeString(root.resolve(name.replace(".json", ".sha256")), digest + "\n", StandardOpenOption.CREATE_NEW);
        return digest;
    }

    private static List<Path> results(Path corpus) throws Exception {
        try (var files = Files.walk(corpus)) {
            return files.filter(path -> path.getFileName().toString().equals("result.txt")
                    && corpus.relativize(path).getNameCount() == 3).sorted().toList();
        }
    }

    static Path safe(Path root, String name) {
        assertNotNull(name, "Missing portable path");
        Path path = Path.of(name);
        assertFalse(name.isBlank() || name.equals(".") || name.contains("\\") || path.isAbsolute() || !path.normalize().equals(path)
                || path.startsWith(".."), "Invalid portable path: " + name);
        Path result = root.resolve(path).normalize();
        assertTrue(result.startsWith(root.normalize()), "Portable path escapes its root");
        return result;
    }

    private static String relative(Path path) {
        String result = path.toString().replace('\\', '/');
        safe(Path.of("/portable"), result);
        return result;
    }

    private static void requireDigest(String digest) {
        assertNotNull(digest, "Missing SHA-256 identity");
        assertTrue(digest.matches("[0-9a-f]{64}"), "Invalid SHA-256 identity");
    }

    private static String runIdentity() { return System.getenv().getOrDefault("GITHUB_RUN_ID", "local"); }

    private static String producerIdentity() { return System.getenv().getOrDefault("GITHUB_JOB", "local"); }

    private static String expectedProducer(String job) { return System.getenv().containsKey("GITHUB_RUN_ID") ? job : "local"; }

    private static Path optionalPath(String name) {
        String value = System.getProperty("sandbox.cleanup." + name);
        return value == null ? null : Path.of(value);
    }

    private static void copy(Path source, Path target) throws Exception {
        var attributes = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        assertFalse(attributes.isSymbolicLink(), "Do not export symbolic evidence");
        if (attributes.isDirectory()) {
            Files.createDirectories(target);
            try (var children = Files.list(source)) {
                for (Path child : children.sorted().toList()) copy(child, target.resolve(child.getFileName()));
            }
        } else {
            assertTrue(attributes.isRegularFile(), "Unexpected evidence file");
            Files.createDirectories(target.getParent());
            Files.copy(source, target);
        }
    }
}
