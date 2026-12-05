/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import com.google.gson.Gson;
import org.sandbox.qa.cleanup.BouncyCastleCheckpoint.Loaded;

/** Keep every delta in one hosted matrix window; accept only replayed immutable archives. */
final class BouncyCastleDispatch {
    static final int PAIRS = 38 * 31, PAGE = 256, WINDOWS = (PAIRS + PAGE - 1) / PAGE;
    private static final Gson JSON = new Gson();
    private static final Pattern RAW = Pattern.compile("bc-native-result-([a-f0-9]{64})-attempt-([1-9][0-9]*)");
    private static final String RECEIPT = "bc-native-receipt-";
    private BouncyCastleDispatch() { }

    static List<String> ordered(Collection<String> input) {
        var sorted = new TreeSet<>(input);
        assertEquals(input.size(), sorted.size(), "Duplicate native digest");
        assertTrue(sorted.size() <= PAIRS, "More native digests than complete matrix pairs");
        for (String digest : sorted) assertTrue(digest.matches("[a-f0-9]{64}"), "Invalid delta digest");
        return List.copyOf(sorted);
    }

    static String outputs(Set<String> digests) {
        List<String> sorted = ordered(digests);
        int count = (sorted.size() + PAGE - 1) / PAGE;
        var result = new StringBuilder("window_count=" + count + "\n");
        for (int i = 0; i < WINDOWS; i++) {
            var window = sorted.subList(Math.min(i * PAGE, sorted.size()), Math.min((i + 1) * PAGE, sorted.size()));
            result.append("deltas_").append(i + 1).append('=')
                    .append(JSON.toJson(Map.of("digest", window))).append('\n');
        }
        return result.toString();
    }

    static String producer(Collection<String> digests, String delta) {
        int index = java.util.Collections.binarySearch(ordered(digests), delta);
        assertTrue(index >= 0, "Unknown native digest: " + delta);
        return producer(index);
    }

    private static String producer(int index) {
        int window = index / PAGE + 1;
        return window == 1 ? "bc-native" : "bc-native-" + window;
    }

    static void requireWindowResults(int deltaCount, String states) {
        assertTrue(deltaCount >= 0 && deltaCount <= PAIRS);
        var actual = List.of(states.split(",", -1));
        assertEquals(WINDOWS, actual.size(), "Missing native window status");
        for (int i = 0; i < WINDOWS; i++)
            assertEquals(i * PAGE < deltaCount ? "success" : "skipped", actual.get(i), "Native window " + (i + 1));
    }

    record Receipt(int version, String status, String run, String commit, String checkpoint, String delta,
            String producer, String nativeSeal, long rawId, String rawSha, int attempt) { }
    record Artifact(long id, String name, String digest, Boolean expired, WorkflowRun workflow_run) { }
    record WorkflowRun(long id, String head_sha) { }
    record ArtifactPage(int total_count, List<Artifact> artifacts) { }

    static String rawName(String delta, int attempt) {
        assertTrue(attempt > 0, "Expected a positive producing attempt");
        return "bc-native-result-" + delta + "-attempt-" + attempt;
    }

    static void replay(Loaded checkpoint, Path downloaded, String commit, Path output, String delta,
            long rawId, String rawSha, int attempt) throws Exception {
        // These are supplied by the Actions runner; the workflow cannot select a different job or attempt.
        replay(checkpoint, downloaded, commit, output, delta, rawId, rawSha, attempt,
                System.getenv().getOrDefault("GITHUB_JOB", "local"),
                Integer.parseInt(System.getenv().getOrDefault("GITHUB_RUN_ATTEMPT", "1")));
    }

    static void replay(Loaded checkpoint, Path downloaded, String commit, Path output, String delta,
            long rawId, String rawSha, int attempt, String actualJob, int actualAttempt) throws Exception {
        assertTrue(rawId > 0 && rawSha.matches("[a-f0-9]{64}"), "Invalid archive identity from upload");
        assertEquals(actualAttempt, attempt, "Replay attempted to attest a different execution attempt");
        assertTrue(attempt > 0);
        assertEquals("bc-native-result-" + delta, downloaded.getFileName().toString());
        var checked = BouncyCastleCheckpoint.verifyOne(checkpoint, downloaded, commit, output);
        assertEquals(delta, checked.delta());
        assertEquals(checked.producer(), actualJob, "Replay did not execute in the assigned native job");
        var receipt = new Receipt(1, "NATIVE_ARCHIVE_REPLAYED", checkpoint.matrix().run(), commit, checkpoint.digest(),
                delta, actualJob, checked.seal(), rawId, rawSha, attempt);
        Path folder = Files.createDirectory(output.resolve("verified-receipt"));
        BouncyCastleCheckpoint.seal(folder, "receipt.json", receipt);
    }

    static Map<String, Artifact> inventory(Path pages, String run, String commit) throws Exception {
        ArtifactPage[] all;
        try (var reader = Files.newBufferedReader(pages)) { all = JSON.fromJson(reader, ArtifactPage[].class); }
        assertNotNull(all);
        assertTrue(all.length > 0, "Missing paginated workflow artifact inventory");
        var named = new TreeMap<String, Artifact>();
        var ids = new TreeSet<Long>();
        int total = all[0].total_count();
        for (ArtifactPage page : all) {
            assertEquals(total, page.total_count(), "Workflow artifact inventory changed during pagination");
            assertNotNull(page.artifacts());
            for (Artifact item : page.artifacts()) {
                assertTrue(item.id() > 0 && ids.add(item.id()), "Duplicate artifact across API pages");
                if (!item.name().startsWith("bc-native-result-") && !item.name().startsWith(RECEIPT)) continue;
                assertEquals(Boolean.FALSE, item.expired(), "Missing or expired native artifact");
                assertNotNull(item.workflow_run());
                assertEquals(run, Long.toString(item.workflow_run().id()), "Artifact belongs to another workflow");
                assertEquals(commit, item.workflow_run().head_sha(), "Artifact belongs to another checkout");
                assertTrue(item.digest().matches("sha256:[a-f0-9]{64}"), "Missing GitHub archive digest");
                assertNull(named.put(item.name(), item), "Duplicate native artifact name");
            }
        }
        assertEquals(total, ids.size(), "Incomplete workflow artifact pagination");
        return named;
    }

    static void aggregate(Loaded checkpoint, Path results, Path inventory, String commit, String states, Path output) throws Exception {
        Set<String> expected = checkpoint.matrix().deltas().keySet();
        requireWindowResults(expected.size(), states);
        var named = inventory(inventory, checkpoint.matrix().run(), commit);
        var owners = new TreeMap<String, String>();
        var sorted = ordered(expected);
        for (int i = 0; i < sorted.size(); i++) owners.put(sorted.get(i), producer(i));
        var accepted = new TreeMap<String, Receipt>();
        if (Files.exists(results, LinkOption.NOFOLLOW_LINKS)) {
            assertTrue(Files.isDirectory(results, LinkOption.NOFOLLOW_LINKS));
            try (var children = Files.list(results)) {
                for (Path folder : children.sorted().toList()) {
                    assertTrue(Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS));
                    var manifest = BouncyCastleCheckpoint.fileManifest(folder);
                    assertEquals(Set.of("receipt.json", "receipt.sha256"), manifest.keySet());
                    assertEquals(manifest.get("receipt.json"), Files.readString(folder.resolve("receipt.sha256")).strip());
                    Receipt receipt = JSON.fromJson(Files.readString(folder.resolve("receipt.json")), Receipt.class);
                    String name = RECEIPT + receipt.delta() + "-attempt-" + receipt.attempt();
                    assertEquals(name, folder.getFileName().toString());
                    assertNotNull(named.remove(name), "Receipt archive is absent from this execution");
                    verifyReceipt(receipt, owners, checkpoint.matrix().run(), commit, checkpoint.digest(), named);
                    // Re-running an earlier job also re-runs its successful dependants. Bind every
                    // immutable receipt to its own archive; only the newest one qualifies that delta.
                    accepted.merge(receipt.delta(), receipt, (previous, current) ->
                            previous.attempt() > current.attempt() ? previous : current);
                }
            }
        }
        assertEquals(expected, accepted.keySet(), "Incomplete independently replayed native archive set");
        // Only an earlier, unaccepted raw attempt for an otherwise accepted delta may remain.
        // A retry after an interrupted upload/replay must not overwrite that immutable evidence.
        for (String other : named.keySet()) {
            var raw = RAW.matcher(other);
            assertTrue(raw.matches(), "Unexpected native artifact: " + other);
            Receipt chosen = accepted.get(raw.group(1));
            assertNotNull(chosen, "Unassigned raw archive");
            assertTrue(Integer.parseInt(raw.group(2)) < chosen.attempt(), "Conflicting native raw attempt");
        }
        var seals = new ArrayList<String>();
        var sources = new ArrayList<String>();
        accepted.forEach((delta, r) -> {
            seals.add(delta + "\t" + r.nativeSeal());
            sources.add(delta + "\t" + r.rawId() + "\t" + r.rawSha() + "\t" + r.attempt());
        });
        Files.write(output.resolve("accepted-archive-identities.tsv"), sources);
        BouncyCastleCheckpoint.finish(checkpoint, accepted.keySet(), seals, output);
    }

    static void verifyReceipt(Receipt r, Map<String, String> owners, String run, String commit, String checkpoint,
            Map<String, Artifact> named) {
        assertEquals(1, r.version());
        assertEquals("NATIVE_ARCHIVE_REPLAYED", r.status());
        assertEquals(run, r.run());
        assertEquals(commit, r.commit());
        assertEquals(checkpoint, r.checkpoint());
        assertTrue(owners.containsKey(r.delta()), "Unassigned replayed delta");
        assertEquals(owners.get(r.delta()), r.producer(), "Wrong native assignment owner");
        assertTrue(r.nativeSeal().matches("[a-f0-9]{64}"));
        Artifact raw = named.remove(rawName(r.delta(), r.attempt()));
        assertNotNull(raw, "Referenced raw archive missing");
        assertEquals(r.rawId(), raw.id());
        assertEquals("sha256:" + r.rawSha(), raw.digest());
    }
}
