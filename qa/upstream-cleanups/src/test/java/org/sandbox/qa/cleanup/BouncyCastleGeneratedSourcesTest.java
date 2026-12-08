/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BouncyCastleGeneratedSourcesTest {
    private static final Path MAIL = Path.of("mail/src/main/java/A.java");
    private static final Path JMAIL = Path.of("jmail/src/main/java/A.java");
    private static final Path COPIED = Path.of("jmail/build/src/main/java/A.java");
    private static final Path PROTO = Path.of("mls/build/generated/source/proto/main/java/B.java");
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    @Test
    void exactDerivedBytesAndExplicitOverlayAreSeparate() throws Exception {
        byte[] source = bytes("javax.mail javax.activation\r\n// é\n");
        String newline = System.lineSeparator();
        byte[] generated = bytes("jakarta.mail jakarta.activation" + newline + "// é" + newline);
        byte[] modified = bytes("javax.mail javax.activation\r\n// changed é\n");
        byte[] explicit = bytes("explicit");
        var baseline = Map.of(MAIL, NativeBouncyCastle.hash(source), COPIED, NativeBouncyCastle.hash(generated));
        var plan = BouncyCastleGeneratedSources.plan(baseline, Map.of(MAIL, modified));
        assertArrayEquals(bytes("jakarta.mail jakarta.activation" + newline + "// changed é" + newline), plan.effective().get(COPIED));
        assertTrue(plan.overlays().isEmpty());
        var combined = BouncyCastleGeneratedSources.plan(baseline, Map.of(MAIL, modified, COPIED, explicit));
        assertEquals(NativeBouncyCastle.hash(plan.effective().get(COPIED)), combined.overlays().get(COPIED).before());
        assertArrayEquals(explicit, combined.effective().get(COPIED));
        assertEquals(NativeBouncyCastle.hash(explicit), combined.expectedInputs(baseline).get(COPIED));
    }

    @Test
    void copyFilterNormalizesExistingTerminatorsAndPreservesAnUnterminatedFinalLine() throws Exception {
        String newline = System.lineSeparator();
        assertArrayEquals(bytes("jakarta.mail" + newline + newline + "é" + newline + "jakarta.activation"),
                BouncyCastleGeneratedSources.translate(bytes("javax.mail\r\n\ré\njavax.activation")));
        assertArrayEquals(bytes(newline), BouncyCastleGeneratedSources.translate(bytes("\r")));
        assertArrayEquals(bytes(""), BouncyCastleGeneratedSources.translate(bytes("")));
    }

    @Test
    void laterCopyTreeWinsWithoutIgnoringItsBytes() throws Exception {
        byte[] old = bytes("old"), changed = bytes("changed");
        var baseline = Map.of(MAIL, NativeBouncyCastle.hash(old), JMAIL, NativeBouncyCastle.hash(old),
                COPIED, NativeBouncyCastle.hash(old));
        assertFalse(BouncyCastleGeneratedSources.plan(baseline, Map.of(MAIL, changed)).effective().containsKey(COPIED));
        assertArrayEquals(changed, BouncyCastleGeneratedSources.plan(baseline, Map.of(JMAIL, changed)).effective().get(COPIED));
    }

    @Test
    void bothGeneratorsRequireExactReceiptAndRestoreSnapshot(@TempDir Path root) throws Exception {
        byte[] old = bytes("old"), replacement = bytes("new");
        var baseline = new TreeMap<Path, String>();
        for (Path path : new Path[] {COPIED, PROTO}) {
            Path file = root.resolve(path);
            Files.createDirectories(file.getParent());
            Files.write(file, old);
            baseline.put(path, NativeBouncyCastle.hash(old));
        }
        var delta = Map.of(PROTO, replacement);
        var plan = BouncyCastleGeneratedSources.plan(baseline, delta);
        assertEquals(":mls:generateProto", plan.overlays().get(PROTO).task());
        var originals = BouncyCastleGeneratedSources.saveOriginals(root, baseline, delta, plan);
        assertArrayEquals(old, originals.get(root.resolve(COPIED)), "Save even unchanged generator outputs before clean");
        assertArrayEquals(old, originals.get(root.resolve(PROTO)));
        Path evidence = Files.createDirectory(root.resolve("evidence"));
        plan.writeOverlay(evidence);
        Path receipt = evidence.resolve("generated-overlay-applied.tsv");
        assertThrows(java.io.IOException.class, () -> plan.verifyReceipt(evidence));
        Files.write(receipt, plan.receipts());
        plan.verifyReceipt(evidence);
        Files.writeString(receipt, "tampered\n");
        assertThrows(IllegalStateException.class, () -> plan.verifyReceipt(evidence));
        assertEquals(":jmail:copyTask", BouncyCastleGeneratedSources.plan(baseline, Map.of(COPIED, replacement))
                .overlays().get(COPIED).task());
    }

    @Test
    void topologyAndUnsafePathsAreNotSilentlyAccepted() throws Exception {
        var baseline = Map.of(PROTO, NativeBouncyCastle.hash(bytes("old")));
        var deletion = new TreeMap<Path, byte[]>();
        deletion.put(PROTO, null);
        assertThrows(IllegalStateException.class, () -> BouncyCastleGeneratedSources.plan(baseline, deletion));
        assertThrows(IllegalStateException.class, () -> BouncyCastleGeneratedSources.plan(Map.of(), Map.of(COPIED, bytes("new"))));
        assertThrows(IllegalStateException.class, () -> BouncyCastleGeneratedSources.plan(baseline, Map.of(Path.of("../escape.java"), bytes("new"))));
    }
}
