/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BouncyCastleStorageTest {
    private record Fixture(Path directory, String commit, String tree, long files, long bytes,
            Map<Path, String> fingerprints) { }

    @Test
    @EnabledOnOs(OS.LINUX)
    void transfersOnlyGradleDependenciesAndTheExecutableWrapper(@TempDir Path temporary) throws Exception {
        Path source = Files.createDirectory(temporary.resolve("producer"));
        Path copied = temporary.resolve("consumer");
        Path jar = Path.of("caches/modules-2/files-2.1/example.jar");
        Path metadata = Path.of("caches/modules-2/metadata-2.107/descriptors.bin");
        Path wrapper = Path.of("wrapper/dists/pinned/bin/gradle");
        List<Path> included = List.of(jar, metadata, wrapper);
        List<Path> excluded = List.of(Path.of("init.gradle"), Path.of("gradle.properties"),
                Path.of("caches/build-cache-1/output"), Path.of("caches/modules-2/modules-2.lock"),
                Path.of("caches/modules-2/gc.properties"), Path.of("wrapper/dists/pinned/dist.zip.lck"));
        for (var paths : List.of(included, excluded)) {
            for (Path path : paths) {
                Files.createDirectories(source.resolve(path).getParent());
                Files.writeString(source.resolve(path), path.toString());
            }
        }
        assertTrue(source.resolve(wrapper).toFile().setExecutable(true));
        Path archive = temporary.resolve("transfer.tar");
        assertEquals(0, transferGradle("pack", source, archive));
        // Refuse to overlay a populated home, preserving the archive for a retry.
        assertNotEquals(0, transferGradle("restore", source, archive));
        assertTrue(Files.exists(archive));
        assertEquals(0, transferGradle("restore", copied, archive));
        for (Path path : included) assertArrayEquals(Files.readAllBytes(source.resolve(path)), Files.readAllBytes(copied.resolve(path)));
        for (Path path : excluded) assertFalse(Files.exists(copied.resolve(path)), path.toString());
        assertTrue(Files.isExecutable(copied.resolve(wrapper)));
        assertFalse(Files.exists(archive));
    }

    private static int transferGradle(String operation, Path home, Path archive) throws Exception {
        Path script = Path.of(System.getProperty("sandbox.cleanup.repo"), "qa", "upstream-cleanups", "transfer-bc-gradle-inputs.sh");
        return new ProcessBuilder("bash", script.toString(), operation, home.toString(), archive.toString()).inheritIO().start().waitFor();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void borrowsAllPinnedBytesInPlaceWithOrWithoutGitMetadata(boolean exported, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path data = fixture.directory();
        if (exported) {
            data = temporary.resolve("exported");
            UpstreamCleanupTest.copyTree(fixture.directory(), data);
        }
        Path vector = data.resolve("nested vectors/binary.rsp");
        Object fileKey = Files.readAttributes(vector, BasicFileAttributes.class).fileKey();
        var snapshot = BouncyCastleVectors.inspect(data);
        assertEquals(fixture.tree(), snapshot.tree(), "Reconstruction must match an independently created JGit tree");
        assertEquals(fixture.files(), snapshot.files());
        assertEquals(fixture.bytes(), snapshot.bytes());
        assertEquals(fixture.fingerprints(), snapshot.fingerprints());
        Path output = output(temporary);
        try (var borrowed = borrow(fixture, data, output)) {
            assertEquals(data.toRealPath(), borrowed.directory());
            assertEquals(fixture.commit(), borrowed.headCommit());
            assertEquals(fixture.fingerprints(), borrowed.fingerprints());
            assertTrue(Files.isSameFile(vector, borrowed.directory().resolve("nested vectors/binary.rsp")));
            assertFalse(Files.exists(output.resolve("bc-test-data")), "Borrowing must not create another working tree");
            assertFalse(Files.exists(output.resolve("bc-test-data-git")), "Borrowing must not fetch another object store");
        }
        assertEquals(fileKey, Files.readAttributes(vector, BasicFileAttributes.class).fileKey());
        assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(data));
        assertEquals(!exported, Files.isDirectory(data.resolve(".git")), "Closing must preserve borrowed Git metadata");
        for (String name : List.of("test-data-identity.txt", "test-data-sha256.tsv", "test-data-storage.properties"))
            assertTrue(Files.isRegularFile(output.resolve(name)), "Retain provenance outside the borrowed tree: " + name);
        assertTrue(Files.readString(output.resolve("test-data-identity.txt")).contains(fixture.commit()));
        assertTrue(Files.readString(output.resolve("test-data-sha256.tsv")).contains("nested vectors/binary.rsp"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"executable.rsp", "vectors.rsp"})
    void rejectsExecutableModeChangesAfterSuccessfulBorrow(String filename, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path vector = fixture.directory().resolve(filename);
        var originalPermissions = Files.getPosixFilePermissions(vector);
        boolean executable = Files.isExecutable(vector);
        assertEquals(filename.equals("executable.rsp"), executable);
        try (var data = borrow(fixture, fixture.directory(), output(temporary))) {
            assertEquals(fixture.tree(), data.verifyCurrent("before execution").tree());
            try {
                assertTrue(vector.toFile().setExecutable(!executable, false));
                assertNotEquals(executable, Files.isExecutable(vector));
                assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(fixture.directory()),
                        "This mutation preserves every path and byte");
                assertThrows(AssertionError.class, () -> data.verifyCurrent("before acceptance"));
            } finally {
                Files.setPosixFilePermissions(vector, originalPermissions);
            }
            var restored = data.verifyCurrent("after restoring permissions");
            assertEquals(fixture.tree(), restored.tree());
            assertEquals(fixture.fingerprints(), restored.fingerprints());
        }
    }

    @Test
    void matrixRecaptureRequiresTheActualPinnedVectorTree(@TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path output = output(temporary);
        Path checkout = Files.createDirectory(temporary.resolve("sources"));
        var nativeBuild = new NativeBouncyCastle(checkout, output, temporary);
        try (var data = borrow(fixture, fixture.directory(), output)) {
            assertTrue(fixture.directory().resolve("executable.rsp").toFile().setExecutable(false, false));
            String changedTree = BouncyCastleVectors.inspect(fixture.directory()).tree();
            assertNotEquals(fixture.tree(), changedTree);
            // The changed vector tree must fail before any compiler-model or checkpoint evidence is consumed.
            var failure = assertThrows(org.opentest4j.AssertionFailedError.class,
                    () -> BouncyCastleContext.capture(checkout, output, data, nativeBuild));
            assertEquals(fixture.tree(), failure.getExpected().getValue());
            assertEquals(changedTree, failure.getActual().getValue());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"modified", "missing", "extra", "empty-directory", "mode", "renamed"})
    void rejectsModifiedInventoriesEvenWhenAnEditableReceiptIsRecomputed(String mutation, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path vector = fixture.directory().resolve("vectors.rsp");
        byte[] original = Files.readAllBytes(vector);
        switch (mutation) {
            case "modified" -> { byte[] changed = original.clone(); changed[0] ^= 1; Files.write(vector, changed); }
            case "missing" -> Files.delete(vector);
            case "extra" -> Files.writeString(fixture.directory().resolve("extra.rsp"), "extra\n");
            case "empty-directory" -> Files.createDirectory(fixture.directory().resolve("unexpected"));
            case "mode" -> assertTrue(vector.toFile().setExecutable(true, false));
            case "renamed" -> Files.move(vector, fixture.directory().resolve("renamed.rsp"));
            default -> throw new AssertionError(mutation);
        }
        // A self-consistent editable receipt cannot replace the trusted commit/tree identity.
        var changed = NativeBouncyCastle.vectorFingerprints(fixture.directory());
        Files.writeString(temporary.resolve("test-data-identity.txt"), fixture.commit() + "\n" + fixture.tree() + "\n");
        Files.write(temporary.resolve("test-data-sha256.tsv"), changed.entrySet().stream()
                .map(entry -> entry.getKey() + "\t" + entry.getValue()).toList(), StandardCharsets.UTF_8);
        assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
        assertTrue(Files.isDirectory(fixture.directory().resolve(".git")), "Rejected reuse must not delete the source");
        assertEquals(changed, NativeBouncyCastle.vectorFingerprints(fixture.directory()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tree", "files", "bytes"})
    void rejectsWrongTrustedIdentityAndReleasesTheLease(String invalid, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        assertRejected(() -> BouncyCastleVectors.borrow(fixture.directory(), output(temporary), fixture.directory().toUri(),
                "refs/heads/main", fixture.commit(), invalid.equals("tree") ? "0".repeat(40) : fixture.tree(),
                fixture.files() + (invalid.equals("files") ? 1 : 0), fixture.bytes() + (invalid.equals("bytes") ? 1 : 0)));
        try (var borrowed = borrow(fixture, fixture.directory(), output(temporary))) {
            assertEquals(fixture.fingerprints(), borrowed.fingerprints(), "Failed validation must release its lock");
        }
    }

    @Test
    void rejectsConcurrentUseWithoutReleasingAnotherBorrowersLease(@TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        try (var first = borrow(fixture, fixture.directory(), output(temporary))) {
            assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
            assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
            assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(first.directory()));
        }
        try (var next = borrow(fixture, fixture.directory(), output(temporary))) {
            assertEquals(fixture.directory(), next.directory());
        }
        Path lock = fixture.directory().resolveSibling(fixture.directory().getFileName() + ".sandbox-bc.lock");
        assertTrue(Files.isRegularFile(lock), "Keep the lock inode stable across acquisitions");
        assertEquals(0, Files.size(lock));
    }

    @Test
    void rejectedSameJvmBorrowKeepsTheLeaseAgainstOtherProcesses(@TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path lock = fixture.directory().resolveSibling(fixture.directory().getFileName() + ".sandbox-bc.lock");
        var first = borrow(fixture, fixture.directory(), output(temporary));
        try (first) {
            assertProcessLock(lock, false);
            assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
            // Same-JVM overlap checks can hide a POSIX lock released by closing a second descriptor.
            assertProcessLock(lock, false);
            assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(first.directory()));
        }
        assertProcessLock(lock, true);
        try (var next = borrow(fixture, fixture.directory(), output(temporary))) {
            first.close();
            assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
            assertProcessLock(lock, false);
            assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(next.directory()));
        }
        assertProcessLock(lock, true);
    }

    private static void assertProcessLock(Path lock, boolean available) throws Exception {
        String classpath = Path.of(BouncyCastleStorageTest.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toString();
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", classpath, LockProbe.class.getName(), lock.toString()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS), "Independent lock probe timed out");
            assertEquals(available ? 3 : 0, process.exitValue(),
                    "Independent JVM lock result: " + new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }

    public static final class LockProbe {
        private LockProbe() { }

        public static void main(String[] args) throws IOException {
            boolean available;
            try (var channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.READ, StandardOpenOption.WRITE);
                    var lock = channel.tryLock()) {
                available = lock != null;
            }
            System.out.println(available ? "ACQUIRED" : "BUSY");
            if (available) System.exit(3);
        }
    }

    @Test
    void evidenceWriteFailurePreservesExistingEvidenceAndReleasesBorrowedData(@TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path output = output(temporary);
        Path previous = Files.writeString(output.resolve("test-data-identity.txt"), "previous evidence\n");
        assertRejected(() -> borrow(fixture, fixture.directory(), output));
        assertEquals("previous evidence\n", Files.readString(previous));
        assertEquals(fixture.fingerprints(), NativeBouncyCastle.vectorFingerprints(fixture.directory()));
        try (var next = borrow(fixture, fixture.directory(), output(temporary))) {
            assertEquals(fixture.fingerprints(), next.fingerprints());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"root", "ancestor", "file", "directory", "lock"})
    void refusesSymlinksWithoutTouchingTheirTargets(String kind, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path external = Files.writeString(temporary.resolve("external.rsp"), "original vector\n");
        String externalHash = NativeBouncyCastle.hash(external);
        Path data = fixture.directory();
        switch (kind) {
            case "root" -> data = Files.createSymbolicLink(temporary.resolve("alias"), data);
            case "ancestor" -> {
                Path alias = Files.createSymbolicLink(temporary.resolve("parent-alias"), temporary);
                data = alias.resolve(data.getFileName());
            }
            case "file" -> {
                Files.delete(data.resolve("vectors.rsp"));
                Files.createSymbolicLink(data.resolve("vectors.rsp"), external);
            }
            case "directory" -> {
                Path original = Files.move(data.resolve("foo"), temporary.resolve("original-foo"));
                Files.createSymbolicLink(data.resolve("foo"), original);
            }
            case "lock" -> Files.createSymbolicLink(data.resolveSibling(data.getFileName() + ".sandbox-bc.lock"), external);
            default -> throw new AssertionError(kind);
        }
        Path attempted = data;
        assertRejected(() -> borrow(fixture, attempted, output(temporary)));
        assertEquals(externalHash, NativeBouncyCastle.hash(external));
        assertTrue(Files.isDirectory(fixture.directory().resolve(".git")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsNonregularVectorAndLockEntriesBeforeOpeningTheirBytes(boolean lock, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path fifo = lock ? fixture.directory().resolveSibling(fixture.directory().getFileName() + ".sandbox-bc.lock")
                : fixture.directory().resolve("fifo");
        Process create = new ProcessBuilder("mkfifo", fifo.toString()).redirectErrorStream(true).start();
        try {
            assertTrue(create.waitFor(10, java.util.concurrent.TimeUnit.SECONDS), "FIFO fixture creation timed out");
            assertEquals(0, create.exitValue(), new String(create.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally { if (create.isAlive()) create.destroyForcibly(); }
        assertTrue(Files.readAttributes(fifo, BasicFileAttributes.class).isOther(), "Fixture must be a real nonregular input");
        assertRejected(() -> borrow(fixture, fixture.directory(), output(temporary)));
        assertTrue(Files.isRegularFile(fixture.directory().resolve("vectors.rsp")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"inside", "outside", "same"})
    void dataAndEvidenceMustHaveDisjointLifetimes(String overlap, @TempDir Path temporary) throws Exception {
        Fixture fixture = fixture(temporary);
        Path output = switch (overlap) {
            case "inside" -> Files.createDirectory(fixture.directory().resolve("evidence"));
            case "outside" -> temporary;
            case "same" -> fixture.directory();
            default -> throw new AssertionError(overlap);
        };
        assertRejected(() -> borrow(fixture, fixture.directory(), output));
        assertFalse(Files.exists(output.resolve("test-data-identity.txt")), "Reject overlap before writing into data");
        assertTrue(Files.isDirectory(fixture.directory().resolve(".git")));
    }

    private static NativeBouncyCastle.VectorData borrow(Fixture fixture, Path data, Path output) throws Exception {
        return BouncyCastleVectors.borrow(data, output, fixture.directory().toUri(), "refs/heads/main", fixture.commit(),
                fixture.tree(), fixture.files(), fixture.bytes());
    }

    private static void assertRejected(Executable action) {
        Throwable failure = assertThrows(Throwable.class, action);
        assertTrue(failure instanceof AssertionError || failure instanceof IOException,
                () -> "Expected an explicit integrity or I/O rejection, not an incidental failure: " + failure);
    }

    private static Path output(Path temporary) throws IOException {
        return Files.createTempDirectory(temporary, "evidence-");
    }

    private static Fixture fixture(Path temporary) throws Exception {
        Path directory = Files.createDirectory(temporary.resolve("vectors"));
        Files.createDirectory(directory.resolve("nested vectors"));
        Files.createDirectory(directory.resolve("foo"));
        Files.write(directory.resolve("nested vectors/binary.rsp"), new byte[] {0, 13, 10, (byte) 255});
        Files.writeString(directory.resolve(".vector-config"), "exact\r\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("foo/child.rsp"), "child\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("foo.bar"), "before directory\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("vectors.rsp"), "original vector\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("executable.rsp"), "mode\n", StandardCharsets.UTF_8);
        assertTrue(directory.resolve("executable.rsp").toFile().setExecutable(true, false));
        // UTF-16 lexical order differs from Git's unsigned UTF-8 byte order for these two names.
        Files.writeString(directory.resolve("\uE000.rsp"), "private use\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("\uD800\uDC00.rsp"), "supplementary\n", StandardCharsets.UTF_8);
        long bytes;
        try (var paths = Files.walk(directory)) {
            bytes = paths.filter(Files::isRegularFile).mapToLong(path -> {
                try { return Files.size(path); } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
            }).sum();
        }
        try (var git = Git.init().setInitialBranch("main").setDirectory(directory.toFile()).call()) {
            git.getRepository().getConfig().setBoolean("core", null, "autocrlf", false);
            git.getRepository().getConfig().save();
            git.add().addFilepattern(".").call();
            var commit = git.commit().setMessage("Complete pinned vector fixture")
                    .setAuthor("Fixture", "fixture@example.invalid").setCommitter("Fixture", "fixture@example.invalid").call();
            return new Fixture(directory, commit.name(), commit.getTree().name(), 8, bytes,
                    NativeBouncyCastle.vectorFingerprints(directory));
        }
    }
}
