/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BouncyCastleTemporaryOutputsTest {
    @Test
    void releasesEveryTasksBinaryResultsButRetainsAllQualificationInputsAndEvidence(@TempDir Path root) throws Exception {
        Path evidence = Files.createDirectory(root.toRealPath().resolve("evidence"));
        var retained = new TreeMap<Path, byte[]>();
        for (String name : List.of("classes/Compiled.class", "lib/native.jar", "generated/Generated.java",
                "home/user-file", "gradle.log", "tasks.json", "test-data-identity.txt", "tests/core-test/TEST-suite.xml")) {
            Path file = evidence.resolve(name);
            Files.createDirectories(file.getParent());
            byte[] bytes = ("retain " + name).getBytes(StandardCharsets.UTF_8);
            Files.write(file, bytes);
            retained.put(file, bytes);
        }
        long bytes = 0;
        for (String task : NativeBouncyCastle.TESTS) {
            Path directory = Files.createDirectories(evidence.resolve("temporary-test-output/" + task.substring(1).replace(':', '-')));
            for (String name : List.of("output.bin", "output.bin.idx", "results.bin")) {
                byte[] contents = (task + ":" + name).getBytes(StandardCharsets.UTF_8);
                Files.write(directory.resolve(name), contents);
                bytes += contents.length;
            }
        }
        BouncyCastleTemporaryOutputs.release(evidence);
        assertFalse(Files.exists(evidence.resolve("temporary-test-output")));
        var receipt = UpstreamCleanupTest.properties(evidence.resolve("temporary-storage.properties"));
        assertEquals("33", receipt.getProperty("released.files"));
        assertEquals(Long.toString(bytes), receipt.getProperty("released.bytes"));
        for (var entry : retained.entrySet()) assertArrayEquals(entry.getValue(), Files.readAllBytes(entry.getKey()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown-test/results.bin", "core-test/keep.java", "core-test/nested/results.bin", "output.bin"})
    void refusesUnexpectedInventoryBeforeDeletingAnyPermittedFile(String unexpected, @TempDir Path root) throws Exception {
        Path evidence = Files.createDirectory(root.toRealPath().resolve("evidence"));
        Path kept = owned(evidence);
        Path file = evidence.resolve("temporary-test-output").resolve(unexpected);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "not disposable");
        assertThrows(IOException.class, () -> BouncyCastleTemporaryOutputs.release(evidence));
        assertEquals("binary result", Files.readString(kept));
        assertEquals("not disposable", Files.readString(file));
        assertFalse(Files.exists(evidence.resolve("temporary-storage.properties")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"root", "parent", "task", "file", "dangling", "receipt"})
    void refusesSymbolicRootsParentsAndEntriesBeforeDeletingAnything(String kind, @TempDir Path root) throws Exception {
        Path physical = root.toRealPath();
        Path evidence = Files.createDirectory(physical.resolve("evidence"));
        Path kept = owned(evidence);
        Path outside = Files.createDirectory(physical.resolve("outside"));
        Path sentinel = Files.writeString(outside.resolve("results.bin"), "not owned");
        Path requested = evidence;
        switch (kind) {
            case "root" -> {
                Files.move(evidence.resolve("temporary-test-output"), outside.resolve("preserved"));
                kept = outside.resolve("preserved/core-test/results.bin");
                Files.createSymbolicLink(evidence.resolve("temporary-test-output"), outside.resolve("preserved"));
            }
            case "parent" -> {
                Files.createSymbolicLink(physical.resolve("link"), physical);
                requested = physical.resolve("link/evidence");
            }
            case "task" -> Files.createSymbolicLink(evidence.resolve("temporary-test-output/tls-test"), outside);
            case "file" -> Files.createSymbolicLink(evidence.resolve("temporary-test-output/core-test/output.bin"), sentinel);
            case "dangling" -> Files.createSymbolicLink(evidence.resolve("temporary-test-output/core-test/output.bin"), outside.resolve("missing"));
            case "receipt" -> Files.createSymbolicLink(evidence.resolve("temporary-storage.properties"), sentinel);
            default -> throw new AssertionError(kind);
        }
        Path requestedEvidence = requested;
        assertThrows(IOException.class, () -> BouncyCastleTemporaryOutputs.release(requestedEvidence));
        assertEquals("binary result", Files.readString(kept));
        assertEquals("not owned", Files.readString(sentinel));
    }

    @Test
    void rejectsFilesystemRootTraversalAndExistingReceipts(@TempDir Path root) throws Exception {
        Path evidence = Files.createDirectory(root.toRealPath().resolve("evidence"));
        Path kept = owned(evidence);
        assertThrows(IOException.class, () -> BouncyCastleTemporaryOutputs.release(evidence.getRoot()));
        assertThrows(IOException.class, () -> BouncyCastleTemporaryOutputs.release(evidence.resolve("../evidence")));
        Path receipt = Files.writeString(evidence.resolve("temporary-storage.properties"), "older receipt");
        assertThrows(IOException.class, () -> BouncyCastleTemporaryOutputs.release(evidence));
        assertEquals("older receipt", Files.readString(receipt));
        assertEquals("binary result", Files.readString(kept));
    }

    @ParameterizedTest
    @ValueSource(strings = {"before", "after", "stale-result"})
    void rejectedPortableContextsRetainTemporaryEvidence(String rejected, @TempDir Path root) throws Exception {
        Path output = Files.createDirectory(root.resolve("evidence"));
        Path run = Files.createDirectory(output.resolve("run"));
        Path kept = owned(run);
        var context = Map.of("jdk", "verified bytes");
        var different = Map.of("jdk", "changed bytes");
        var matrix = new BouncyCastleCheckpoint.Matrix(1, "MATRIX_COMPLETE", "commit", "local", "local", "/original",
                context, Map.of(), Map.of(), Map.of("delta", List.of()), Map.of());
        var checkpoint = new BouncyCastleCheckpoint.Loaded(root, "checkpoint", matrix,
                new BouncyCastleModel(List.of(), List.of()));
        if (rejected.equals("stale-result")) Files.createDirectory(output.resolve("native-result"));
        assertThrows(AssertionError.class, () -> BouncyCastleCheckpoint.writeNative(checkpoint, "delta", "commit", root,
                output, rejected.equals("before") ? different : context,
                rejected.equals("after") ? different : context, run));
        assertEquals("binary result", Files.readString(kept));
        assertFalse(Files.exists(run.resolve("temporary-storage.properties")));
    }

    private static Path owned(Path evidence) throws IOException {
        Path task = Files.createDirectories(evidence.resolve("temporary-test-output/core-test"));
        return Files.writeString(task.resolve("results.bin"), "binary result");
    }
}
