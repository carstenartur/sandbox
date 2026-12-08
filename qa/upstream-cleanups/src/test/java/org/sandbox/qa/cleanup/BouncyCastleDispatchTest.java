/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.qa.cleanup.BouncyCastleDispatch.Artifact;
import org.sandbox.qa.cleanup.BouncyCastleDispatch.ArtifactPage;
import org.sandbox.qa.cleanup.BouncyCastleDispatch.Receipt;
import org.sandbox.qa.cleanup.BouncyCastleDispatch.WorkflowRun;

class BouncyCastleDispatchTest {
    private static final Gson JSON = new Gson();
    private static final String COMMIT = "a".repeat(40), CHECKPOINT = "b".repeat(64), DELTA = "c".repeat(64);
    private static final String RAW = "d".repeat(64), SEAL = "e".repeat(64);
    private static final WorkflowRun RUN = new WorkflowRun(123, COMMIT);

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 255, 256, 257, 512, 513, 768, 769, 1024, 1025, 1178})
    void hostedMatricesCoverEveryDigestExactlyOnceAndKeepEachOwner(int size) throws Exception {
        var digests = new HashSet<String>();
        for (int i = 0; i < size; i++) digests.add(NativeBouncyCastle.hash(("delta-" + i).getBytes(StandardCharsets.UTF_8)));
        var sorted = new TreeSet<>(digests);
        List<String> lines = BouncyCastleDispatch.outputs(digests).lines().toList();
        assertEquals(6, lines.size());
        assertEquals("window_count=" + ((size + 255) / 256), lines.getFirst());
        var actual = new ArrayList<String>();
        var states = new ArrayList<String>();
        for (int i = 1; i <= 5; i++) {
            assertTrue(lines.get(i).startsWith("deltas_" + i + "="));
            var members = JSON.fromJson(lines.get(i).split("=", 2)[1], JsonObject.class).getAsJsonArray("digest");
            assertEquals(Math.max(0, Math.min(256, size - (i - 1) * 256)), members.size());
            states.add(members.isEmpty() ? "skipped" : "success");
            if (!members.isEmpty()) {
                String owner = i == 1 ? "bc-native" : "bc-native-" + i;
                assertEquals(owner, BouncyCastleDispatch.producer(digests, members.get(0).getAsString()));
                assertEquals(owner, BouncyCastleDispatch.producer(digests, members.get(members.size() - 1).getAsString()));
            }
            members.forEach(member -> actual.add(member.getAsString()));
        }
        assertEquals(List.copyOf(sorted), actual);
        BouncyCastleDispatch.requireWindowResults(size, String.join(",", states));
    }

    @Test
    void rejectsDuplicateOrForeignDigestsAndFailedOrMisreportedWindows() {
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.ordered(List.of(DELTA, DELTA)));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.producer(Set.of(DELTA), CHECKPOINT));
        var excess = new TreeSet<String>();
        for (int i = 0; i < 1179; i++) excess.add("%064x".formatted(i));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.outputs(excess));
        for (String state : List.of("failure", "cancelled", "skipped"))
            assertThrows(AssertionError.class, () -> BouncyCastleDispatch.requireWindowResults(257,
                    state + ",success,skipped,skipped,skipped"));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.requireWindowResults(257, "success,success"));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.requireWindowResults(0, "success,skipped,skipped,skipped,skipped"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"version", "status", "run", "commit", "checkpoint", "delta", "producer", "nativeSeal",
            "rawId", "rawSha", "attempt"})
    void archiveReceiptMustMatchExecutionOwnerAndUploadedBytes(String field) {
        var json = JSON.toJsonTree(receipt()).getAsJsonObject();
        switch (field) {
            case "version", "attempt", "rawId" -> json.addProperty(field, 42);
            case "rawSha", "delta", "checkpoint" -> json.addProperty(field, "f".repeat(64));
            case "producer" -> json.addProperty(field, "bc-native-2");
            default -> json.addProperty(field, "foreign");
        }
        Receipt invalid = JSON.fromJson(json, Receipt.class);
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.verifyReceipt(invalid, Map.of(DELTA, "bc-native"),
                "123", COMMIT, CHECKPOINT, map(raw(2))));
    }

    @Test
    void globallyAcceptsOnlyReplayedImmutableArchivesAndEarlierInterruptedAttempts(@TempDir Path tmp) throws Exception {
        var matrix = new BouncyCastleCheckpoint.Matrix(1, "MATRIX_COMPLETE", COMMIT, "123", "bc-matrix", "/source",
                Map.of(), Map.of(), Map.of("core/profile", DELTA), Map.of(DELTA, List.of()), Map.of());
        var loaded = new BouncyCastleCheckpoint.Loaded(tmp, CHECKPOINT, matrix, null);
        Path folder = Files.createDirectory(tmp.resolve("receipts"));
        Path receipt = Files.createDirectory(folder.resolve("bc-native-receipt-" + DELTA + "-attempt-2"));
        BouncyCastleCheckpoint.seal(receipt, "receipt.json", receipt());
        Path out = Files.createDirectory(tmp.resolve("output"));
        Path inventory = tmp.resolve("inventory.json");
        var receiptArtifact = new Artifact(7, receipt.getFileName().toString(), "sha256:" + SEAL, false, RUN);
        Files.writeString(inventory, JSON.toJson(List.of(new ArtifactPage(3, List.of(raw(1), receiptArtifact)),
                new ArtifactPage(3, List.of(raw(2))))));
        String states = "success,skipped,skipped,skipped,skipped";
        BouncyCastleDispatch.aggregate(loaded, folder, inventory, COMMIT, states, out);
        assertEquals("PASS", Files.readString(out.resolve("qualification-status.txt")).strip());
        assertEquals(DELTA + "\t2\t" + RAW + "\t2", Files.readString(out.resolve("accepted-archive-identities.tsv")).strip());
        Files.delete(out.resolve("qualification-status.txt"));
        // A previously successful dependent matrix is re-run: both old immutable receipts remain
        // valid, but only the newest execution may supply the final delta mapping.
        Path prior = Files.createDirectory(folder.resolve("bc-native-receipt-" + DELTA + "-attempt-1"));
        var old = new Receipt(1, "NATIVE_ARCHIVE_REPLAYED", "123", COMMIT, CHECKPOINT, DELTA, "bc-native", SEAL, 1, RAW, 1);
        BouncyCastleCheckpoint.seal(prior, "receipt.json", old);
        var oldArtifact = new Artifact(8, prior.getFileName().toString(), "sha256:" + SEAL, false, RUN);
        Files.writeString(inventory, JSON.toJson(List.of(new ArtifactPage(4, List.of(raw(1), oldArtifact, raw(2), receiptArtifact)))));
        BouncyCastleDispatch.aggregate(loaded, folder, inventory, COMMIT, states, out);
        assertEquals(List.of(DELTA + "\t2\t" + RAW + "\t2"), Files.readAllLines(out.resolve("accepted-archive-identities.tsv")));
        Files.delete(out.resolve("qualification-status.txt"));
        Files.writeString(inventory, JSON.toJson(List.of(new ArtifactPage(5, List.of(raw(1), oldArtifact, raw(2), receiptArtifact, raw(3))))));
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.aggregate(loaded, folder, inventory, COMMIT, states, out));
        assertFalse(Files.exists(out.resolve("qualification-status.txt")));
        for (String name : List.of("receipt.json", "receipt.sha256")) Files.delete(prior.resolve(name));
        Files.delete(prior);
        for (var bad : List.of(List.of(receiptArtifact), List.of(raw(2)), List.of(raw(2), raw(3), receiptArtifact),
                List.of(raw(2), raw(2), receiptArtifact))) {
            Files.writeString(inventory, JSON.toJson(List.of(new ArtifactPage(bad.size(), bad))));
            assertThrows(AssertionError.class, () -> BouncyCastleDispatch.aggregate(loaded, folder, inventory, COMMIT, states, out));
            assertFalse(Files.exists(out.resolve("qualification-status.txt")));
        }
        Files.writeString(inventory, JSON.toJson(List.of(new ArtifactPage(2, List.of(raw(2), receiptArtifact)))));
        Files.writeString(receipt.resolve("receipt.json"), "altered");
        assertThrows(AssertionError.class, () -> BouncyCastleDispatch.aggregate(loaded, folder, inventory, COMMIT, states, out));
        assertFalse(Files.exists(out.resolve("qualification-status.txt")));
    }

    @Test
    void noDeltasStillWritesEveryBaselineAssignmentAndRequiresFiveSkippedWindows(@TempDir Path tmp) throws Exception {
        var matrix = new BouncyCastleCheckpoint.Matrix(1, "MATRIX_COMPLETE", COMMIT, "123", "bc-matrix", "/source",
                Map.of(), Map.of(), Map.of("core/profile", "BASELINE"), Map.of(), Map.of());
        var loaded = new BouncyCastleCheckpoint.Loaded(tmp, CHECKPOINT, matrix, null);
        Path inventory = Files.writeString(tmp.resolve("inventory.json"), JSON.toJson(List.of(new ArtifactPage(0, List.of()))));
        BouncyCastleDispatch.aggregate(loaded, tmp.resolve("absent"), inventory, COMMIT,
                "skipped,skipped,skipped,skipped,skipped", tmp);
        assertEquals("core/profile\tBASELINE", Files.readString(tmp.resolve("native-qualification.tsv")).strip());
    }

    @Test
    void inventoryRejectsTruncatedPaginationExpiredOrForeignArchives(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("inventory.json");
        for (var pages : List.of(List.of(new ArtifactPage(2, List.of(raw(2)))),
                List.of(new ArtifactPage(2, List.of(raw(2))), new ArtifactPage(1, List.of(raw(1)))),
                List.of(new ArtifactPage(1, List.of(new Artifact(2, raw(2).name(), raw(2).digest(), true, RUN)))),
                List.of(new ArtifactPage(1, List.of(new Artifact(2, raw(2).name(), raw(2).digest(), false, new WorkflowRun(99, COMMIT))))),
                List.of(new ArtifactPage(1, List.of(new Artifact(2, raw(2).name(), raw(2).digest(), false, new WorkflowRun(123, "other"))))))) {
            Files.writeString(file, JSON.toJson(pages));
            assertThrows(AssertionError.class, () -> BouncyCastleDispatch.inventory(file, "123", COMMIT));
        }
    }

    private static Receipt receipt() {
        return new Receipt(1, "NATIVE_ARCHIVE_REPLAYED", "123", COMMIT, CHECKPOINT, DELTA, "bc-native", SEAL, 2, RAW, 2);
    }
    private static Artifact raw(int attempt) {
        return new Artifact(attempt, BouncyCastleDispatch.rawName(DELTA, attempt), "sha256:" + RAW, false, RUN);
    }
    private static Map<String, Artifact> map(Artifact item) {
        return new TreeMap<>(Map.of(item.name(), item));
    }
}
