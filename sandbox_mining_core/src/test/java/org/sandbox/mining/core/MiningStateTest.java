/*******************************************************************************
 * Copyright (c) 2025 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Carsten Hammer
 *******************************************************************************/
package org.sandbox.mining.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.mining.core.config.MiningState;
import org.sandbox.mining.core.config.MiningState.DeferredCommit;
import org.sandbox.mining.core.config.MiningState.RepoState;

/**
 * Tests for {@link MiningState}.
 */
class MiningStateTest {

@TempDir
Path tempDir;

@Test
void queueAndCategoryViewsReflectStateUpdatesAndProtectTheirStructure() {
	MiningState mining = new MiningState();
	var repositories = mining.getRepositories();
	RepoState state = mining.getRepoState("repo");
	var deferred = state.getDeferredCommits();
	var skipped = state.getPermanentlySkipped();
	var counts = state.getCategoryHitCounts();

	state.addDeferredCommit(new DeferredCommit("abc", "message", 5, "deferred", null, 0, 1));
	assertEquals(1, deferred.size());
	assertThrows(UnsupportedOperationException.class, deferred::clear);
	state.moveToPermanentlySkipped("abc");
	assertTrue(deferred.isEmpty());
	assertEquals(List.of("abc"), skipped);
	assertThrows(UnsupportedOperationException.class, skipped::clear);
	state.incrementCategoryHitCount("Collections");
	assertEquals(Map.of("Collections", 1), counts);
	assertThrows(UnsupportedOperationException.class, counts::clear);
	assertEquals(state, repositories.get("repo"));
	assertThrows(UnsupportedOperationException.class, repositories::clear);
}

@Test
void stateOwnsCollectionsPassedToQueueAndCategorySetters() {
	RepoState state = new RepoState();
	var deferred = new ArrayList<DeferredCommit>();
	var skipped = new ArrayList<String>();
	var counts = new LinkedHashMap<String, Integer>();
	state.setDeferredCommits(deferred);
	state.setPermanentlySkipped(skipped);
	state.setCategoryHitCounts(counts);
	deferred.add(new DeferredCommit());
	skipped.add("extra");
	counts.put("extra", 7);
	assertTrue(state.getDeferredCommits().isEmpty());
	assertTrue(state.getPermanentlySkipped().isEmpty());
	assertTrue(state.getCategoryHitCounts().isEmpty());
}

@Test
void mutableEpochAndCategoryListsAreCopiedBeforeUse() {
	RepoState state = new RepoState();
	var epochs = new ArrayList<>(List.of("first"));
	var categories = new ArrayList<>(List.of("Collections"));
	state.setCompletedEpochs(epochs);
	state.setExhaustedCategories(categories);

	epochs.clear();
	categories.clear();
	state.getCompletedEpochs().add("next");
	state.getExhaustedCategories().add("Performance");
	assertEquals(List.of("first", "next"), state.getCompletedEpochs());
	assertEquals(List.of("Collections", "Performance"), state.getExhaustedCategories());
	assertTrue(epochs.isEmpty());
	assertTrue(categories.isEmpty());
}

@Test
void immutableCompletedEpochsStillAllowTrackingProgress() {
	RepoState state = new RepoState();
	state.setCompletedEpochs(List.of("first"));
	state.getCompletedEpochs().add("next");
	assertEquals(List.of("first", "next"), state.getCompletedEpochs());
}

@Test
void nullCompletedEpochsStillAllowTrackingProgress() {
	RepoState state = new RepoState();
	state.setCompletedEpochs(null);
	state.getCompletedEpochs().add("new");
	assertEquals(List.of("new"), state.getCompletedEpochs());
}

@Test
void immutableExhaustedCategoriesStillAllowTrackingProgress() {
	RepoState state = new RepoState();
	state.setExhaustedCategories(List.of("Collections"));
	state.getExhaustedCategories().add("Performance");
	assertEquals(List.of("Collections", "Performance"), state.getExhaustedCategories());
}

@Test
void nullExhaustedCategoriesStillAllowTrackingProgress() {
	RepoState state = new RepoState();
	state.setExhaustedCategories(null);
	state.getExhaustedCategories().add("Streams");
	assertEquals(List.of("Streams"), state.getExhaustedCategories());
}

@ParameterizedTest
@ValueSource(strings = {"{}", "{\"completedEpochs\":null,\"exhaustedCategories\":null}"})
void resumesLegacyTrackingListsAndPersistsProgress(String repositoryJson) throws IOException {
	Path file = tempDir.resolve("state.json");
	Files.writeString(file, ("{\"repositories\":{\"repo\":" + repositoryJson + "}}"), StandardCharsets.UTF_8);
	MiningState mining = MiningState.load(file);
	RepoState state = mining.getRepoState("repo");
	state.getCompletedEpochs().add("first");
	state.getExhaustedCategories().add("Collections");
	mining.save(file);

	RepoState reloaded = MiningState.load(file).getRepoState("repo");
	assertEquals(List.of("first"), reloaded.getCompletedEpochs());
	assertEquals(List.of("Collections"), reloaded.getExhaustedCategories());
}

@Test
void resumesNullRepositoryMapWithoutLosingGlobalProgress() throws IOException {
	Path file = tempDir.resolve("state.json");
	Files.writeString(file, """
			{"globalTotalProcessed":7,"repositories":null}
			""", StandardCharsets.UTF_8);
	MiningState state = MiningState.load(file);
	state.updateLastProcessedCommit("repo", "commit");
	state.save(file);

	MiningState reloaded = MiningState.load(file);
	assertEquals(8, reloaded.getGlobalTotalProcessed());
	assertEquals("commit", reloaded.getLastProcessedCommit("repo"));
}

@Test
void resumesNullDeferredQueuesAndHitCountsWithoutLosingRepositoryProgress() throws IOException {
	Path file = tempDir.resolve("state.json");
	Files.writeString(file, """
			{"repositories":{"repo":{"totalProcessed":4,"deferredCommits":null,
			 "permanentlySkipped":null,"categoryHitCounts":null},"unknown":null,
			 "retained":{"deferredCommits":[{"hash":"pending"}],"permanentlySkipped":["old"],
			 "categoryHitCounts":{"Streams":2}}}}
			""", StandardCharsets.UTF_8);
	MiningState state = MiningState.load(file);
	RepoState repo = state.getRepoState("repo");
	assertEquals(0, state.getRepositories().get("unknown").getTotalProcessed());
	assertTrue(repo.getDeferredCommits().isEmpty());
	assertTrue(repo.getPermanentlySkipped().isEmpty());
	assertTrue(repo.getCategoryHitCounts().isEmpty());
	repo.addDeferredCommit(new DeferredCommit("abc", "message", 5, "deferred", null, 0, 1));
	repo.moveToPermanentlySkipped("abc");
	repo.incrementCategoryHitCount("Collections");
	state.save(file);

	MiningState restored = MiningState.load(file);
	assertEquals(List.of("repo", "unknown", "retained"), new ArrayList<>(restored.getRepositories().keySet()));
	RepoState retained = restored.getRepoState("retained");
	assertEquals("pending", retained.getDeferredCommits().getFirst().getHash());
	assertEquals(List.of("old"), retained.getPermanentlySkipped());
	assertEquals(2, retained.getCategoryHitCounts().get("Streams"));
	RepoState reloaded = restored.getRepoState("repo");
	assertEquals(4, reloaded.getTotalProcessed());
	assertTrue(reloaded.getDeferredCommits().isEmpty());
	assertEquals(List.of("abc"), reloaded.getPermanentlySkipped());
	assertEquals(1, reloaded.getCategoryHitCounts().get("Collections"));
}

@Test
void resumesDeferredQueueAfterEntriesWithoutCommitIdentity() throws IOException {
	Path file = tempDir.resolve("state.json");
	Files.writeString(file, """
			{"repositories":{"repo":{"totalProcessed":7,
			 "deferredCommits":[null,{"hash":"retained","retryCount":2},{},
			 {"hash":" "},{"hash":"complete"},{"hash":"skip"}],
			 "permanentlySkipped":["previous"]}}}
			""", StandardCharsets.UTF_8);
	MiningState state = MiningState.load(file);
	RepoState repo = state.getRepoState("repo");
	repo.addDeferredCommit(new DeferredCommit("retained", "duplicate", 0, null, null, 0, 3));
	repo.addDeferredCommit(new DeferredCommit("previous", "skip", 0, null, null, 0, 3));
	repo.addDeferredCommit(new DeferredCommit("new", "retry", 0, null, null, 0, 3));
	repo.removeDeferredCommit("complete");
	repo.moveToPermanentlySkipped("skip");
	state.save(file);

	RepoState restored = MiningState.load(file).getRepoState("repo");
	assertEquals(7, restored.getTotalProcessed());
	assertEquals(List.of("retained", "new"),
			restored.getDeferredCommits().stream().map(DeferredCommit::getHash).toList());
	assertEquals(2, restored.getDeferredCommits().getFirst().getRetryCount());
	assertEquals(List.of("previous", "skip"), restored.getPermanentlySkipped());
}

@Test
void testDeferredCommitCreationAndGetters() {
DeferredCommit dc = new DeferredCommit("abc123", "Fix bug", 50,
"too large", Instant.now().toString(), 0, 3);
assertEquals("abc123", dc.getHash());
assertEquals("Fix bug", dc.getMessage());
assertEquals(50, dc.getDiffLines());
assertEquals("too large", dc.getReason());
assertEquals(0, dc.getRetryCount());
assertEquals(3, dc.getMaxRetries());
assertNotNull(dc.getDeferredAt());
}

@Test
void testRepoStateAddDeferredCommitAndMoveToPermanentlySkipped() {
RepoState state = new RepoState();
DeferredCommit dc = new DeferredCommit("abc123", "Fix bug", 50,
"too large", Instant.now().toString(), 0, 3);
state.addDeferredCommit(dc);
assertEquals(1, state.getDeferredCommits().size());
assertEquals("abc123", state.getDeferredCommits().get(0).getHash());

state.moveToPermanentlySkipped("abc123");
assertTrue(state.getDeferredCommits().isEmpty());
assertTrue(state.getPermanentlySkipped().contains("abc123"));
}

@Test
void testRepoStateLearnedMaxDiffLinesDefault() {
RepoState state = new RepoState();
assertEquals(-1, state.getLearnedMaxDiffLines());
state.setLearnedMaxDiffLines(200);
assertEquals(200, state.getLearnedMaxDiffLines());
}

@Test
void testRepoStateLastModelUsedGetterSetter() {
RepoState state = new RepoState();
state.setLastModelUsed("gemini-2.5-flash");
assertEquals("gemini-2.5-flash", state.getLastModelUsed());
}

@Test
void testSaveLoadRoundtripWithDeferredCommits() throws IOException {
Path stateFile = tempDir.resolve("state.json");
MiningState state = new MiningState();
RepoState repoState = state.getRepoState("https://github.com/test/repo");
repoState.addDeferredCommit(new DeferredCommit("abc123", "Fix bug", 50,
"too large", Instant.now().toString(), 1, 3));
repoState.setLearnedMaxDiffLines(150);
repoState.setLastModelUsed("gemini-2.5-flash");

state.save(stateFile);
assertTrue(Files.exists(stateFile));

MiningState loaded = MiningState.load(stateFile);
RepoState loadedRepo = loaded.getRepoState("https://github.com/test/repo");
assertEquals(1, loadedRepo.getDeferredCommits().size());
assertEquals("abc123", loadedRepo.getDeferredCommits().get(0).getHash());
assertEquals(150, loadedRepo.getLearnedMaxDiffLines());
assertEquals("gemini-2.5-flash", loadedRepo.getLastModelUsed());
}

@Test
void testAtomicSaveCreatesTempFileAndRenames() throws IOException {
Path stateFile = tempDir.resolve("state.json");
MiningState state = new MiningState();
state.updateLastProcessedCommit("https://github.com/test/repo", "abc123");

state.save(stateFile);
assertTrue(Files.exists(stateFile));
assertFalse(Files.exists(stateFile.resolveSibling("state.json.tmp")));
}

@Test
void testBackupCreatesBackFile() throws IOException {
Path stateFile = tempDir.resolve("state.json");
MiningState state = new MiningState();
state.save(stateFile);

MiningState.backup(stateFile);
Path bakFile = stateFile.resolveSibling("state.json.bak");
assertTrue(Files.exists(bakFile));
}

@Test
void testGetRepoStateCreatesNewStateIfNotExists() {
MiningState state = new MiningState();
RepoState repoState = state.getRepoState("https://github.com/test/new-repo");
assertNotNull(repoState);
assertEquals(-1, repoState.getLearnedMaxDiffLines());
assertTrue(repoState.getDeferredCommits().isEmpty());
}

@Test
void testAddDeferredCommitDeduplicatesByHash() {
RepoState repoState = new RepoState();
DeferredCommit dc1 = new DeferredCommit("abc123", "msg1", 500, "DIFF_TOO_LARGE",
Instant.now().toString(), 0, 3);
DeferredCommit dc2 = new DeferredCommit("abc123", "msg1 updated", 600, "DIFF_TOO_LARGE",
Instant.now().toString(), 1, 3);
repoState.addDeferredCommit(dc1);
repoState.addDeferredCommit(dc2);
assertEquals(1, repoState.getDeferredCommits().size());
assertEquals("msg1", repoState.getDeferredCommits().get(0).getMessage());
}

@Test
void testAddDeferredCommitSkipsPermanentlySkipped() {
RepoState repoState = new RepoState();
DeferredCommit dc = new DeferredCommit("abc123", "msg", 500, "DIFF_TOO_LARGE",
Instant.now().toString(), 0, 3);
repoState.addDeferredCommit(dc);
repoState.moveToPermanentlySkipped("abc123");
assertTrue(repoState.getDeferredCommits().isEmpty());
DeferredCommit dc2 = new DeferredCommit("abc123", "msg", 500, "DIFF_TOO_LARGE",
Instant.now().toString(), 0, 3);
repoState.addDeferredCommit(dc2);
assertTrue(repoState.getDeferredCommits().isEmpty());
}

@Test
void testRemoveDeferredCommit() {
RepoState repoState = new RepoState();
DeferredCommit dc = new DeferredCommit("abc123", "msg", 500, "DIFF_TOO_LARGE",
Instant.now().toString(), 0, 3);
repoState.addDeferredCommit(dc);
assertEquals(1, repoState.getDeferredCommits().size());
repoState.removeDeferredCommit("abc123");
assertTrue(repoState.getDeferredCommits().isEmpty());
}

@Test
void testEpochTrackingDefaults() {
RepoState state = new RepoState();
assertEquals(0, state.getCurrentEpoch());
assertTrue(state.getCompletedEpochs().isEmpty());
}

@Test
void testEpochRotation() {
RepoState state = new RepoState();
assertEquals(0, state.getCurrentEpoch());
state.getCompletedEpochs().add("2020-01-01 to 2026-01-01");
state.setCurrentEpoch(1);
state.setStatus("EPOCH_COMPLETE");
assertEquals(1, state.getCurrentEpoch());
assertEquals(1, state.getCompletedEpochs().size());
assertEquals("EPOCH_COMPLETE", state.getStatus());
}

@Test
void testCategoryHitCountTracking() {
RepoState state = new RepoState();
assertTrue(state.getCategoryHitCounts().isEmpty());
state.incrementCategoryHitCount("Collections");
state.incrementCategoryHitCount("Collections");
state.incrementCategoryHitCount("Performance");
assertEquals(2, state.getCategoryHitCounts().get("Collections"));
assertEquals(1, state.getCategoryHitCounts().get("Performance"));
}

@Test
void testExhaustedCategoriesAndFocusCategory() {
RepoState state = new RepoState();
assertTrue(state.getExhaustedCategories().isEmpty());
assertNull(state.getFocusCategory());
state.getExhaustedCategories().add("Collections");
state.setFocusCategory("Performance");
assertEquals(1, state.getExhaustedCategories().size());
assertEquals("Performance", state.getFocusCategory());
}

@Test
void testEpochStatePersistence() throws IOException {
Path stateFile = tempDir.resolve("epoch-state.json");
MiningState state = new MiningState();
RepoState repoState = state.getRepoState("https://github.com/test/repo");
repoState.setCurrentEpoch(2);
repoState.getCompletedEpochs().add("2020-01-01 to 2026-01-01");
repoState.getCompletedEpochs().add("2015-01-01 to 2020-01-01");
repoState.incrementCategoryHitCount("Collections");
repoState.setFocusCategory("Performance");

state.save(stateFile);
MiningState loaded = MiningState.load(stateFile);
RepoState loadedRepo = loaded.getRepoState("https://github.com/test/repo");
assertEquals(2, loadedRepo.getCurrentEpoch());
assertEquals(2, loadedRepo.getCompletedEpochs().size());
assertEquals(1, loadedRepo.getCategoryHitCounts().get("Collections"));
assertEquals("Performance", loadedRepo.getFocusCategory());
}
}
