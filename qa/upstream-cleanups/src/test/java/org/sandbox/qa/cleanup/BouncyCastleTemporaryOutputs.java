/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;

/** Releases only private Gradle test serialization after the caller validates the complete run. */
final class BouncyCastleTemporaryOutputs {
    private static final String DIRECTORY = "temporary-test-output";
    private static final Set<String> TASKS = NativeBouncyCastle.TESTS.stream()
            .map(task -> task.substring(1).replace(':', '-')).collect(Collectors.toUnmodifiableSet());
    private static final Set<String> FILES = Set.of("output.bin", "output.bin.idx", "results.bin");

    private BouncyCastleTemporaryOutputs() { }

    static void release(Path evidence) throws IOException {
        if (!evidence.isAbsolute() || !evidence.equals(evidence.normalize()) || evidence.getParent() == null)
            throw new IOException("Expected a normalized private evidence directory: " + evidence);
        noSymbolicDirectories(evidence);
        Path root = evidence.resolve(DIRECTORY);
        noSymbolicDirectories(root);
        Path receipt = evidence.resolve("temporary-storage.properties");
        if (Files.exists(receipt, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Refuse an existing temporary storage receipt: " + receipt);
        var owned = new ArrayList<Path>();
        long bytes = 0, count = 0;
        // Validate the entire inventory before deleting even the first permitted entry.
        try (var walk = Files.walk(root)) {
            for (Path path : walk.sorted().toList()) {
                var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isSymbolicLink()) throw new IOException("Symbolic temporary output: " + path);
                if (!path.equals(root)) {
                    Path relative = root.relativize(path);
                    if (!TASKS.contains(relative.getName(0).toString()))
                        throw new IOException("Unexpected temporary test task: " + path);
                    if (attributes.isDirectory()) {
                        if (relative.getNameCount() != 1)
                            throw new IOException("Unexpected temporary subdirectory: " + path);
                    } else {
                        if (!attributes.isRegularFile() || relative.getNameCount() != 2
                                || !FILES.contains(relative.getFileName().toString()))
                            throw new IOException("Unexpected temporary test output: " + path);
                        bytes = Math.addExact(bytes, attributes.size());
                        count++;
                    }
                }
                owned.add(path);
            }
        }
        for (Path path : owned.stream().sorted(Comparator.comparingInt(Path::getNameCount).reversed()).toList()) {
            noSymbolicDirectories(path.getParent());
            if (Files.isSymbolicLink(path)) throw new IOException("Temporary output changed to a symbolic link: " + path);
            Files.delete(path);
        }
        Files.writeString(receipt, "released.files=" + count + "\nreleased.bytes=" + bytes
                + "\nbytes.measurement=logical-file-lengths\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    private static void noSymbolicDirectories(Path path) throws IOException {
        Path current = path.getRoot();
        for (Path part : path) {
            current = current.resolve(part);
            var attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isDirectory() || attributes.isSymbolicLink())
                throw new IOException("Missing or symbolic temporary output ancestor: " + current);
        }
    }
}
