/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/** The pinned native generators must execute before applying explicit generated-source edits. */
final class BouncyCastleGeneratedSources {
    private static final Path MAIL = Path.of("mail/src/main/java");
    private static final Path JMAIL = Path.of("jmail/src/main/java");
    private static final Path COPIED = Path.of("jmail/build/src/main/java");
    private static final Path PROTO = Path.of("mls/build/generated/source/proto/main");

    record Overlay(Path path, String task, String before, String after, byte[] bytes) {
        String receipt() { return task + "\t" + portable(path) + "\t" + before + "\t" + after; }
    }

    record Plan(Map<Path, byte[]> effective, Map<Path, Overlay> overlays) {
        Map<Path, String> expectedInputs(Map<Path, String> baseline) throws Exception {
            var expected = new TreeMap<>(baseline);
            for (var entry : effective.entrySet()) {
                if (entry.getValue() == null) expected.remove(entry.getKey());
                else expected.put(entry.getKey(), NativeBouncyCastle.hash(entry.getValue()));
            }
            return expected;
        }

        Path writeOverlay(Path evidence) throws Exception {
            if (overlays.isEmpty()) return null;
            Path root = Files.createDirectory(evidence.resolve("generated-overlay"));
            Path manifest = root.resolve("manifest.tsv");
            for (var overlay : overlays.values()) {
                Path file = root.resolve("payload").resolve(overlay.path());
                Files.createDirectories(file.getParent());
                Files.write(file, overlay.bytes());
            }
            Files.write(manifest, receipts());
            return manifest;
        }

        List<String> receipts() { return overlays.values().stream().map(Overlay::receipt).sorted().toList(); }

        void verifyReceipt(Path evidence) throws Exception {
            Path receipt = evidence.resolve("generated-overlay-applied.tsv");
            if (overlays.isEmpty()) {
                require(!Files.exists(receipt), "Unexpected generator overlay receipt");
            } else {
                require(receipts().equals(Files.readAllLines(receipt).stream().sorted().toList()),
                        "Generator overlay receipt differs from sealed payloads");
            }
        }
    }

    private BouncyCastleGeneratedSources() { }

    static String generator(Path path) {
        if (!path.toString().endsWith(".java")) return null;
        if (path.startsWith(COPIED)) return ":jmail:copyTask";
        if (path.startsWith(PROTO.resolve("java")) || path.startsWith(PROTO.resolve("grpc"))) return ":mls:generateProto";
        return null;
    }

    static String portable(Path path) { return path.toString().replace('\\', '/'); }

    static Plan plan(Map<Path, String> baseline, Map<Path, byte[]> delta) throws Exception {
        var effective = new TreeMap<>(delta);
        var copied = new TreeMap<Path, byte[]>();
        var overlays = new TreeMap<Path, Overlay>();
        for (var entry : delta.entrySet()) {
            Path path = entry.getKey();
            require(!path.isAbsolute() && path.normalize().equals(path) && !path.startsWith("..")
                    && !portable(path).contains("\t") && !portable(path).contains("\n") && !portable(path).contains("\r"),
                    "Unsafe native delta path: " + path);
            if (!path.toString().endsWith(".java")) continue;
            if (path.startsWith(MAIL) || path.startsWith(JMAIL)) {
                Path relative = (path.startsWith(MAIL) ? MAIL : JMAIL).relativize(path);
                Path direct = JMAIL.resolve(relative);
                Path target = COPIED.resolve(relative);
                // The second Copy.from tree wins for duplicate paths. Topology changes need a new
                // pinned generator contract; they must never be treated as an ordinary byte edit.
                require(baseline.containsKey(path) && entry.getValue() != null && baseline.containsKey(target),
                        "Unsupported generated-source topology change: " + path);
                if (path.startsWith(MAIL) && baseline.containsKey(direct)) continue;
                copied.put(target, translate(entry.getValue()));
            }
        }
        effective.putAll(copied);
        for (var entry : delta.entrySet()) {
            Path path = entry.getKey();
            String task = generator(path);
            if (task == null) continue;
            require(baseline.containsKey(path) && entry.getValue() != null, "Unsupported generated-source topology change: " + path);
            String before = copied.containsKey(path) ? NativeBouncyCastle.hash(copied.get(path)) : baseline.get(path);
            String after = NativeBouncyCastle.hash(entry.getValue());
            overlays.put(path, new Overlay(path, task, before, after, entry.getValue()));
            effective.put(path, entry.getValue());
        }
        return new Plan(Collections.unmodifiableMap(effective), Collections.unmodifiableMap(overlays));
    }

    static byte[] translate(byte[] source) throws Exception {
        // Gradle LineFilter emits the host separator for every CR, LF or CRLF it reads.
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(source)).toString()
                .replace("\r\n", "\n").replace('\r', '\n').replace("\n", System.lineSeparator())
                .replace("javax.mail", "jakarta.mail").replace("javax.activation", "jakarta.activation")
                .getBytes(StandardCharsets.UTF_8);
    }

    static Map<Path, byte[]> saveOriginals(Path checkout, Map<Path, String> baseline, Map<Path, byte[]> delta, Plan plan)
            throws Exception {
        var originals = new TreeMap<Path, byte[]>();
        var paths = new TreeSet<>(plan.effective().keySet());
        // A failed native compile can stop after clean but before either generator runs.
        baseline.keySet().stream().filter(path -> generator(path) != null).forEach(paths::add);
        for (Path path : paths) {
            Path file = checkout.resolve(path).normalize();
            require(file.startsWith(checkout) && !path.isAbsolute(), "Delta escapes native checkout: " + path);
            byte[] bytes = Files.exists(file) ? Files.readAllBytes(file) : null;
            require(Objects.equals(baseline.get(path), bytes == null ? null : NativeBouncyCastle.hash(bytes)),
                    "Original bytes differ from prepared baseline: " + path);
            if (delta.containsKey(path)) require(!Arrays.equals(bytes, delta.get(path)), "Native delta contains unchanged bytes: " + path);
            originals.put(file, bytes);
        }
        return originals;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }
}
