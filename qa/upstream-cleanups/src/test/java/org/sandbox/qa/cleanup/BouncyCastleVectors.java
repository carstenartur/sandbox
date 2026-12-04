/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.util.FS;

/** Reuse authenticates actual bytes against a trusted Git tree, never a cache's own manifest. */
final class BouncyCastleVectors {
    record Snapshot(String tree, Map<Path, String> fingerprints, long files, long bytes) { }
    private record Entry(Path path, byte[] name, byte[] order, BasicFileAttributes attributes) { }
    private static final Set<Path> ACTIVE_LEASES = ConcurrentHashMap.newKeySet();

    static final class Lease implements AutoCloseable {
        private final Path path;
        private final FileChannel channel;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(Path path, FileChannel channel) { this.path = path; this.channel = channel; }

        @Override public void close() throws IOException {
            if (closed.compareAndSet(false, true)) {
                channel.close();
                ACTIVE_LEASES.remove(path);
            }
        }
    }

    private BouncyCastleVectors() { }

    static NativeBouncyCastle.VectorData borrow(Path directory, Path output, URI remote, String ref,
            String commit, String expectedTree, long expectedFiles, long expectedBytes) throws Exception {
        directory = checkedDirectory(directory);
        output = checkedDirectory(output);
        assertFalse(directory.startsWith(output) || output.startsWith(directory),
                "Reusable vectors and disposable evidence must be disjoint");
        Lease lease = acquire(directory);
        try {
            Snapshot snapshot = inspect(directory);
            assertEquals(expectedTree, snapshot.tree(), "Reusable vectors differ from the pinned Git tree");
            assertInventory(snapshot, expectedFiles, expectedBytes);
            writeReceipt(output, remote, ref, commit, snapshot, "BORROWED_PINNED_TREE", directory);
            return new NativeBouncyCastle.VectorData(directory, commit, snapshot.fingerprints(), false, lease);
        } catch (Exception | Error failure) {
            try { lease.close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static Lease acquire(Path directory) throws IOException {
        // Keep the lock inode after release: unlinking it would let another process lock a different inode.
        Path lock = directory.resolveSibling(directory.getFileName() + ".sandbox-bc.lock");
        // On POSIX, closing even a second channel can release this JVM's first channel's kernel lock.
        // Reject same-JVM contenders BEFORE opening another descriptor for this lock file.
        if (!ACTIVE_LEASES.add(lock)) throw new IOException("Reusable vectors are already in use: " + directory);
        FileChannel channel = null;
        try {
            if (Files.exists(lock, LinkOption.NOFOLLOW_LINKS))
                assertTrue(Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS), "Unexpected vector lock entry: " + lock);
            // READ + WRITE also avoids a blocking write-only open if a FIFO replaces the path during the check.
            channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS);
            assertTrue(Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS), "Unexpected vector lock entry: " + lock);
            try {
                if (channel.tryLock() == null) throw new IOException("Reusable vectors are already in use: " + directory);
            } catch (OverlappingFileLockException busy) {
                throw new IOException("Reusable vectors are already in use: " + directory, busy);
            }
            return new Lease(lock, channel);
        } catch (Exception | Error failure) {
            if (channel != null) try { channel.close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            ACTIVE_LEASES.remove(lock);
            throw failure;
        }
    }

    static Snapshot inspect(Path directory) throws Exception {
        Path root = checkedDirectory(directory);
        var hashes = new TreeMap<Path, String>();
        long[] totals = new long[2];
        try (var formatter = new ObjectInserter.Formatter()) {
            ObjectId tree = tree(root, root, hashes, totals, formatter);
            return new Snapshot(tree.name(), Map.copyOf(hashes), totals[0], totals[1]);
        }
    }

    private static ObjectId tree(Path root, Path directory, Map<Path, String> hashes, long[] totals,
            ObjectInserter.Formatter formatter) throws Exception {
        var entries = new ArrayList<Entry>();
        try (var children = Files.list(directory)) {
            for (Path path : children.toList()) {
                String name = path.getFileName().toString();
                if (directory.equals(root) && name.equals(".git")) continue;
                var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                assertTrue(attributes.isDirectory() || attributes.isRegularFile(), "Unexpected vector entry: " + path);
                byte[] encoded = name.getBytes(StandardCharsets.UTF_8);
                entries.add(new Entry(path, encoded, (name + (attributes.isDirectory() ? "/" : ""))
                        .getBytes(StandardCharsets.UTF_8), attributes));
            }
        }
        // Git compares unsigned UTF-8 bytes and treats a directory name as ending in '/'.
        entries.sort((left, right) -> Arrays.compareUnsigned(left.order(), right.order()));
        var tree = new TreeFormatter();
        for (Entry entry : entries) {
            Path relative = root.relativize(entry.path());
            FileMode mode;
            ObjectId id;
            if (entry.attributes().isDirectory()) {
                hashes.put(relative, "DIRECTORY");
                mode = FileMode.TREE;
                id = tree(root, entry.path(), hashes, totals, formatter);
            } else {
                var digest = MessageDigest.getInstance("SHA-256");
                try (var input = new DigestInputStream(Files.newInputStream(entry.path(), LinkOption.NOFOLLOW_LINKS), digest)) {
                    id = formatter.idFor(Constants.OBJ_BLOB, entry.attributes().size(), input);
                    assertEquals(-1, input.read(), "Vector grew while hashing: " + entry.path());
                }
                hashes.put(relative, HexFormat.of().formatHex(digest.digest()));
                mode = FS.DETECTED.canExecute(entry.path().toFile()) ? FileMode.EXECUTABLE_FILE : FileMode.REGULAR_FILE;
                totals[0]++;
                totals[1] = Math.addExact(totals[1], entry.attributes().size());
            }
            tree.append(entry.name(), 0, entry.name().length, mode, id);
        }
        return formatter.idFor(Constants.OBJ_TREE, tree.toByteArray());
    }

    static Path checkedDirectory(Path directory) throws IOException {
        Path absolute = directory.toAbsolutePath().normalize();
        for (Path part = absolute; part != null; part = part.getParent())
            assertFalse(Files.isSymbolicLink(part), "Symbolic vector/evidence path: " + part);
        assertTrue(Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS), "Missing vector/evidence directory: " + absolute);
        return absolute;
    }

    static void assertInventory(Snapshot snapshot, long expectedFiles, long expectedBytes) {
        assertEquals(expectedFiles, snapshot.files(), "Incomplete pinned vector file inventory");
        assertEquals(expectedBytes, snapshot.bytes(), "Incomplete pinned vector byte inventory");
    }

    static void writeReceipt(Path output, URI remote, String ref, String commit, Snapshot snapshot,
            String mode, Path directory) throws IOException {
        Files.writeString(output.resolve("test-data-identity.txt"), remote + "\n" + ref + "\n" + commit
                + "\ntree=" + snapshot.tree() + "\n", StandardOpenOption.CREATE_NEW);
        Files.write(output.resolve("test-data-sha256.tsv"), new TreeMap<>(snapshot.fingerprints()).entrySet().stream()
                .map(entry -> entry.getKey() + "\t" + entry.getValue()).toList(), StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("test-data-storage.properties"), "mode=" + mode + "\ntree=" + snapshot.tree()
                + "\nfiles=" + snapshot.files() + "\nbytes=" + snapshot.bytes() + "\ndirectory=" + directory + "\n",
                StandardOpenOption.CREATE_NEW);
    }
}
