/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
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
package org.sandbox.mining.core.candidate;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.google.gson.JsonParser;

/** Tests end-to-end candidate verification, migration, and duplicate policy. */
class CandidateVerificationCliTest {

	@TempDir
	Path tempDir;

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "/* comment */", "[{number:1539,state:'closed',body:''}]" })
	void refusesMalformedIssueSnapshotBeforeMutatingCandidates(String snapshot) throws IOException {
		Path candidateDir = tempDir.resolve("empty-snapshot");
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate candidate = readyCandidate("snapshot", "2026-01-01T00:00:00Z");
		store.save(candidate);
		Path issues = tempDir.resolve("empty-issues.jsonl");
		Files.writeString(issues, snapshot, StandardCharsets.UTF_8);
		assertThrows(IOException.class, () -> CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), "--report-dir", tempDir.resolve("empty-report").toString(),
				"--review-issues", issues.toString() }));
		assertEquals(CandidateStatus.READY_FOR_REVIEW, store.findById(candidate.getCandidateId()).orElseThrow().getStatus());
	}

	@ParameterizedTest
	@ValueSource(strings = { "null", "0", "-1", "1.9", "2147483648", "\"1\"", "true", "{}", "[]" })
	void invalidIssueNumbersInvalidateEntireSnapshot(String number) throws IOException {
		MiningCandidate candidate = readyCandidate("invalid-number", "2026-01-01T00:00:00Z");
		var invalid = com.google.gson.JsonParser.parseString(issue(candidate, 12, "open", null)).getAsJsonObject();
		invalid.add("number", com.google.gson.JsonParser.parseString(number));
		assertSnapshotRejectedWithoutWrites(candidate, "[" + issue(candidate, 11, "closed", "not_planned") + "," + invalid + "]");
	}

	@ParameterizedTest
	@ValueSource(strings = { "body", "number", "user", "state_reason" })
	void omittedRequiredIssueFieldsInvalidateEntireSnapshot(String field) throws IOException {
		MiningCandidate candidate = readyCandidate("missing-" + field, "2026-01-01T00:00:00Z");
		var invalid = com.google.gson.JsonParser.parseString(issue(candidate, 12, "open", null)).getAsJsonObject();
		invalid.remove(field);
		assertSnapshotRejectedWithoutWrites(candidate, "[" + issue(candidate, 11, "closed", "not_planned") + "," + invalid + "]");
	}

	@ParameterizedTest
	@ValueSource(strings = { "123", "true", "{}", "[]" })
	void invalidBodyTypesInvalidateEntireSnapshot(String body) throws IOException {
		MiningCandidate candidate = readyCandidate("invalid-body", "2026-01-01T00:00:00Z");
		var invalid = com.google.gson.JsonParser.parseString(issue(candidate, 12, "open", null)).getAsJsonObject();
		invalid.add("body", com.google.gson.JsonParser.parseString(body));
		assertSnapshotRejectedWithoutWrites(candidate, "[" + issue(candidate, 11, "closed", "not_planned") + "," + invalid + "]");
	}

	private void assertSnapshotRejectedWithoutWrites(MiningCandidate candidate, String snapshot) throws IOException {
		Path directory = tempDir.resolve("invalid-candidates");
		CandidateStore store = new CandidateStore(directory);
		store.save(candidate);
		Path file;
		try (var files = Files.list(directory)) {
			file = files.filter(path -> path.toString().endsWith("-candidate.json")).findFirst().orElseThrow();
		}
		String original = Files.readString(file, StandardCharsets.UTF_8);
		Path issues = tempDir.resolve("invalid-issues.json");
		Files.writeString(issues, snapshot, StandardCharsets.UTF_8);
		Path report = tempDir.resolve("invalid-report");
		Path index = tempDir.resolve("invalid-index.json");
		assertThrows(IOException.class, () -> CandidateReviewIssues.reconcile(List.of(candidate), issues));
		assertEquals(CandidateStatus.READY_FOR_REVIEW, candidate.getStatus());
		assertThrows(IOException.class, () -> CandidateVerificationCli.run(new String[] {
				"--candidate-dir", directory.toString(), "--report-dir", report.toString(), "--review-issues", issues.toString(),
				"--review-issue-index", index.toString() }));
		assertEquals(original, Files.readString(file, StandardCharsets.UTF_8));
		assertEquals(CandidateStatus.READY_FOR_REVIEW, candidate.getStatus());
		assertFalse(Files.exists(report));
		assertFalse(Files.exists(index));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"id\":123,\"login\":\"ordinary-author\",\"type\":\"User\"}",
			"{\"id\":123,\"login\":\"github-actions[bot]\",\"type\":\"Bot\"}",
			"{\"id\":41898282,\"login\":\"ordinary-author\",\"type\":\"Bot\"}",
			"{\"id\":41898282,\"login\":\"github-actions[bot]\",\"type\":\"User\"}" })
	void copiedReviewBodyFromUntrustedCreatorCannotTerminateOrRejectEquivalentRule(String user) throws IOException {
		MiningCandidate candidate = readyCandidate("forged", "2026-01-01T00:00:00Z");
		MiningCandidate equivalent = readyCandidate("equivalent", "2026-01-02T00:00:00Z");
		var forged = com.google.gson.JsonParser.parseString(issue(candidate, 11, "closed", "not_planned")).getAsJsonObject();
		forged.add("user", com.google.gson.JsonParser.parseString(user));
		Path issues = tempDir.resolve("forged-issues.json");
		Files.writeString(issues, ("[" + forged + "]"), StandardCharsets.UTF_8);
		CandidateReviewIssues.reconcile(List.of(candidate, equivalent), issues);
		assertEquals(CandidateStatus.READY_FOR_REVIEW, candidate.getStatus());
		assertEquals(CandidateStatus.READY_FOR_REVIEW, equivalent.getStatus());
	}

	@Test
	void explicitNullBodyIsAValidOrdinaryIssue() throws IOException {
		MiningCandidate candidate = readyCandidate("null-body", "2026-01-01T00:00:00Z");
		var ordinary = com.google.gson.JsonParser.parseString(issue(candidate, 12, "closed", "not_planned")).getAsJsonObject();
		ordinary.add("body", com.google.gson.JsonNull.INSTANCE);
		Path issues = tempDir.resolve("null-body.json");
		Files.writeString(issues, ("[" + ordinary + "]"), StandardCharsets.UTF_8);
		CandidateReviewIssues.reconcile(List.of(candidate), issues);
		assertEquals(CandidateStatus.READY_FOR_REVIEW, candidate.getStatus());
	}

	@Test
	void creationDedupIndexContainsOnlyTrustedCurrentRevisionMarkers() throws IOException {
		MiningCandidate candidate = readyCandidate("index", "2026-01-01T00:00:00Z");
		CandidateStore store = new CandidateStore(tempDir.resolve("index-candidates"));
		store.save(candidate);
		String trusted = issue(candidate, 21, "open", null);
		String forged = issue(candidate, 20, "open", null).replace("41898282", "123");
		String old = issue(candidate, 19, "open", null).replace("`1`", "`2`");
		String quoted = issue(candidate, 18, "open", null).replace("<!-- mining-candidate-id:", "Quoted: <!-- mining-candidate-id:");
		var pullRequest = com.google.gson.JsonParser.parseString(issue(candidate, 17, "open", null)).getAsJsonObject();
		pullRequest.add("pull_request", new com.google.gson.JsonObject());
		Path issues = tempDir.resolve("index-issues.json");
		Path index = tempDir.resolve("index.json");
		Files.writeString(issues, ("[[" + String.join(",", forged, old, quoted, pullRequest.toString()) + "]]"),
				StandardCharsets.UTF_8);
		String[] args = { "--candidate-dir", tempDir.resolve("index-candidates").toString(), "--report-dir", tempDir.resolve("index-report").toString(),
				"--review-issues", issues.toString(), "--review-issue-index", index.toString() };
		assertEquals(0, CandidateVerificationCli.run(args));
		assertEquals("{}", Files.readString(index, StandardCharsets.UTF_8).strip());
		Files.writeString(issues,
				("[[" + String.join(",", forged, old, quoted, pullRequest.toString(), trusted) + "]]"),
				StandardCharsets.UTF_8);
		assertEquals(0, CandidateVerificationCli.run(args));
		var json = com.google.gson.JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals(1, json.size());
		assertEquals(21, json.get(candidate.getCandidateId()).getAsInt());
	}

	@Test
	void closedTrustedReviewRemainsInCreationIndexWithoutInferringPromotion() throws IOException {
		MiningCandidate candidate = readyCandidate("closed-index", "2026-01-01T00:00:00Z");
		Path issues = tempDir.resolve("closed-index.json");
		Files.writeString(issues, ("[" + issue(candidate, 1284, "closed", "completed") + "]"), StandardCharsets.UTF_8);
		var reviews = CandidateReviewIssues.reconcile(List.of(candidate), issues);
		assertEquals(CandidateStatus.SUPERSEDED, candidate.getStatus());
		assertEquals(java.util.Map.of(candidate.getCandidateId(), 1284), CandidateReviewIssues.index(List.of(candidate), reviews));
	}

	@Test
	void issueIndexRequiresSnapshotBeforeAnyWrites() {
		Path output = tempDir.resolve("missing-index.json");
		assertThrows(IllegalArgumentException.class, () -> CandidateVerificationCli.run(new String[] {
				"--candidate-dir", tempDir.resolve("absent-candidates").toString(),
				"--review-issue-index", output.toString() }));
		assertFalse(Files.exists(output));
		assertFalse(Files.exists(tempDir.resolve("absent-candidates")));
	}

	@Test
	void closedReviewIssuesLeaveReadyQueueWithoutInventingPromotion() throws IOException {
		Path candidateDir = tempDir.resolve("closed-reviews");
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("not-planned", "2026-01-01T00:00:00Z");
		MiningCandidate historical = readyCandidate("completed", "2026-01-02T00:00:00Z");
		MiningCandidate open = readyCandidate("open", "2026-01-03T00:00:00Z");
		open.setDslRule("$x * 1\n=> $x\n;;");
		open.setBeforeExample("class T { int m() { return 1 * 1; } }");
		open.setAfterExample("class T { int m() { return 1; } }");
		open.setNegativeExample("class T { int m() { return 1 * 2; } }");
		open.setVerification(new CandidateVerifier().verify(open));
		MiningCandidate alreadyRejected = readyCandidate("decision", "2026-01-04T00:00:00Z");
		alreadyRejected.transitionTo(CandidateStatus.REJECTED, "human", "Keep original decision #1781");
		for (MiningCandidate candidate : List.of(rejected, historical, open, alreadyRejected)) {
			store.save(candidate);
		}
		Path issues = tempDir.resolve("issues.jsonl");
		Files.writeString(issues,
				("[[" + String.join(",", issue(rejected, 1539, "closed", "not_planned"),
						issue(historical, 1284, "closed", "completed"), issue(open, 2000, "open", null),
						issue(alreadyRejected, 1781, "closed", "completed")) + "]]"),
				StandardCharsets.UTF_8);
		String[] args = { "--candidate-dir", candidateDir.toString(), "--report-dir",
				tempDir.resolve("closed-report").toString(), "--review-issues", issues.toString() };
		assertEquals(0, CandidateVerificationCli.run(args));
		assertEquals(CandidateStatus.REJECTED, store.findById(rejected.getCandidateId()).orElseThrow().getStatus());
		assertEquals(CandidateStatus.SUPERSEDED, store.findById(historical.getCandidateId()).orElseThrow().getStatus());
		assertTrue(store.findById(historical.getCandidateId()).orElseThrow().getTransitions().getLast().reason().contains("#1284"));
		assertEquals(CandidateStatus.READY_FOR_REVIEW, store.findById(open.getCandidateId()).orElseThrow().getStatus());
		assertEquals(alreadyRejected.getTransitions(), store.findById(alreadyRejected.getCandidateId()).orElseThrow().getTransitions());
		var transitions = store.findById(rejected.getCandidateId()).orElseThrow().getTransitions();
		assertEquals(0, CandidateVerificationCli.run(args));
		assertEquals(transitions, store.findById(rejected.getCandidateId()).orElseThrow().getTransitions());
		assertTrue(Files.readString(tempDir.resolve("closed-report/candidate-summary.md"), StandardCharsets.UTF_8)
				.contains("Historical closed reviews: 1"));
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 2 })
	void closedIssueMustMatchExactMarkerAndCurrentRevision(int revision) throws IOException {
		Path candidateDir = tempDir.resolve("marker-revisions");
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate candidate = readyCandidate("marker", "2026-01-01T00:00:00Z");
		candidate.setRevision(revision);
		store.save(candidate);
		Path issues = tempDir.resolve("old-issues.jsonl");
		Files.writeString(issues, ("["
				+ issue(candidate, 111, "closed", "not_planned").replace("`" + revision + "`",
						"`" + (revision == 1 ? 2 : 1) + "`")
				+ ","
				+ issue(candidate, 112, "closed", "not_planned").replace("<!-- mining-candidate-id:",
						"Quoted: <!-- mining-candidate-id:")
				+ "," + issue(candidate, 113, "closed", "not_planned").replace("| Revision |", "| Old Revision |") + ","
				+ issue(candidate, 114, "closed", "not_planned").replace("`" + revision + "`", "`invalid`") + "]"),
				StandardCharsets.UTF_8);
		assertEquals(0, CandidateVerificationCli.run(new String[] { "--candidate-dir", candidateDir.toString(),
				"--report-dir", tempDir.resolve("marker-report").toString(), "--review-issues", issues.toString() }));
		assertEquals(CandidateStatus.READY_FOR_REVIEW, store.findById(candidate.getCandidateId()).orElseThrow().getStatus());
	}

	private static String issue(MiningCandidate candidate, int number, String state, String reason) {
		return new com.google.gson.GsonBuilder().disableHtmlEscaping().create().toJson(java.util.Map.of("body",
				"<!-- mining-candidate-id: " + candidate.getCandidateId() + " -->\n| Revision | `" + candidate.getRevision() + "` |",
				"number", number, "state", state, "state_reason", reason == null ? "" : reason,
				"user", java.util.Map.of("id", 41898282, "login", "github-actions[bot]", "type", "Bot"))) + "\n";
	}

	@Test
	void publishesOnlyThePublicRepositoryWhileRetainingStagedProvenance() throws IOException {
		Path candidateDir = tempDir.resolve("staged");
		Path reportDir = tempDir.resolve("report");
		String origin = "https://marker-user:marker-password@example.test:8443/org/encoded%2Frepo.git?marker-query#marker-fragment";
		String publicRepo = "https://example.test:8443/org/encoded%2Frepo.git";
		MiningCandidate candidate = readyCandidate("test-commit", "2026-01-01T00:00:00Z");
		candidate.setSourceRepo(origin);
		candidate.setRevision(3);
		new CandidateStore(candidateDir).save(candidate);
		String fileName = candidate.toFileName();

		assertEquals(0, CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), "--report-dir", reportDir.toString() }));
		var staged = JsonParser.parseString(Files.readString(candidateDir.resolve(fileName), StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals(origin, staged.get("sourceRepo").getAsString());
		assertEquals(candidate.getCandidateId(), staged.get("candidateId").getAsString());
		assertEquals(3, staged.get("revision").getAsInt());
		staged.addProperty("sourceRepo", publicRepo);
		var index = JsonParser.parseString(Files.readString(reportDir.resolve("candidates.json"), StandardCharsets.UTF_8)).getAsJsonArray();
		var individual = JsonParser.parseString(Files.readString(reportDir.resolve("candidates").resolve(fileName), StandardCharsets.UTF_8));
		String html = Files.readString(reportDir.resolve("candidates.html"), StandardCharsets.UTF_8);
		assertAll(
				() -> assertEquals(staged, index.get(0)),
				() -> assertEquals(staged, individual),
				() -> assertTrue(html.contains("href=\"https://example.test:8443/org/encoded%2Frepo/commit/test-commit\"")),
				() -> assertFalse(html.contains("marker-")));
	}

	@Test
	void rerunningVerificationRemovesOnlyObsoleteCandidateReports() throws IOException {
		Path stagedDir = tempDir.resolve("staged");
		Path reportDir = tempDir.resolve("report");
		CandidateStore store = new CandidateStore(stagedDir);
		MiningCandidate retained = readyCandidate("retained", "2026-01-01T00:00:00Z");
		MiningCandidate removed = readyCandidate("removed", "2026-01-02T00:00:00Z");
		store.save(retained);
		store.save(removed);
		String[] args = { "--candidate-dir", stagedDir.toString(), "--report-dir", reportDir.toString() };
		assertEquals(0, CandidateVerificationCli.run(args));
		Path exports = reportDir.resolve("candidates");
		String removedFileName = removed.toFileName();
		Path obsolete = exports.resolve(removedFileName);
		assertTrue(Files.isRegularFile(obsolete));
		Files.writeString(obsolete, "{\"sourceRepo\":\"https://example.test/repo?legacy-marker\"}",
				StandardCharsets.UTF_8);
		Files.delete(stagedDir.resolve(removedFileName));
		Path note = exports.resolve("notes-candidate.json");
		Files.writeString(note, "keep", StandardCharsets.UTF_8);
		Path directory = Files.createDirectory(exports.resolve("a".repeat(64) + "-candidate.json"));

		assertEquals(0, CandidateVerificationCli.run(args));
		assertTrue(Files.notExists(obsolete));
		assertTrue(Files.isRegularFile(exports.resolve(retained.toFileName())));
		String retainedId = retained.getCandidateId();
		assertTrue(store.findById(retainedId).isPresent());
		var index = JsonParser.parseString(Files.readString(reportDir.resolve("candidates.json"), StandardCharsets.UTF_8)).getAsJsonArray();
		assertEquals(1, index.size());
		assertEquals(retainedId, index.get(0).getAsJsonObject().get("candidateId").getAsString());
		assertEquals("keep", Files.readString(note, StandardCharsets.UTF_8));
		assertTrue(Files.isDirectory(directory));
	}

	@Test
	void reportDirectoryCannotReplaceTheStagedRecords() throws IOException {
		Path stagedDir = tempDir.resolve("candidates");
		MiningCandidate candidate = readyCandidate("staging", "2026-01-01T00:00:00Z");
		String origin = "https://example.test/repo?marker-query";
		candidate.setSourceRepo(origin);
		CandidateStore store = new CandidateStore(stagedDir);
		store.save(candidate);

		assertThrows(IOException.class, () -> CandidateVerificationCli.run(new String[] {
				"--candidate-dir", stagedDir.toString(), "--report-dir", tempDir.toString() }));
		assertEquals(origin, store.findById(candidate.getCandidateId()).orElseThrow().getSourceRepo());
	}

	@Test
	void reportLinksOnlyToWebRepositories() throws IOException {
		Path candidateDir = tempDir.resolve("repositories");
		Path reportDir = tempDir.resolve("report");
		CandidateStore store = new CandidateStore(candidateDir);
		store.save(candidate("web-commit", "2026-01-01T00:00:00Z"));
		MiningCandidate offline = candidate("offline", "2026-01-02T00:00:00Z");
		offline.setSourceRepo("urn:example:offline");
		store.save(offline);
		assertEquals(0, CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), "--report-dir", reportDir.toString() }));
		String html = Files.readString(reportDir.resolve("candidates.html"), StandardCharsets.UTF_8);
		assertTrue(html.contains("href=\"https://github.com/example/repo/commit/web-commit\""));
		assertTrue(html.contains("<td><code>offline</code></td>"));
		assertFalse(html.contains("urn:example:offline"));
	}

	@Test
	void verifiesOneCandidateAndMarksCrossOriginRuleDuplicate() throws IOException {
		Path candidateDir = tempDir.resolve("candidates"); //$NON-NLS-1$
		Path reportDir = tempDir.resolve("report"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		store.save(candidate("commit-a", "2026-01-01T00:00:00Z")); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(candidate("commit-b", "2026-01-02T00:00:00Z")); //$NON-NLS-1$ //$NON-NLS-2$

		CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", reportDir.toString(), //$NON-NLS-1$
				"--source-version", "21" //$NON-NLS-1$ //$NON-NLS-2$
		});

		List<MiningCandidate> candidates = store.loadAll();
		assertEquals(1, candidates.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.READY_FOR_REVIEW)
				.count());
		MiningCandidate duplicate = candidates.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.DUPLICATE)
				.findFirst().orElseThrow();
		assertEquals(CandidateVerification.Stage.DUPLICATE,
				duplicate.getVerification().stage());
		assertTrue(duplicate.getVerification().message().contains("staged candidate")); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(reportDir.resolve("candidates.json"))); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(reportDir.resolve("candidates.html"))); //$NON-NLS-1$
	}

	@Test
	void failedEarlierCandidateDoesNotSuppressLaterValidRule() throws IOException {
		Path candidateDir = tempDir.resolve("failed-before-valid"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate invalid = candidate("commit-invalid", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		invalid.setAfterExample("class T { int m() { return 99; } }"); //$NON-NLS-1$
		store.save(invalid);
		store.save(candidate("commit-valid", "2026-01-02T00:00:00Z")); //$NON-NLS-1$ //$NON-NLS-2$

		CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("failed-before-valid-report").toString() //$NON-NLS-1$ //$NON-NLS-2$
		});

		List<MiningCandidate> candidates = store.loadAll();
		assertEquals(1, candidates.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.READY_FOR_REVIEW)
				.count());
		assertEquals(0, candidates.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.DUPLICATE)
				.count());
		MiningCandidate failed = candidates.stream()
				.filter(candidate -> "commit-invalid".equals(candidate.getSourceCommit())) //$NON-NLS-1$
				.findFirst().orElseThrow();
		assertFalse(failed.getVerification().successful());
		assertEquals(CandidateVerification.Stage.AFTER_REWRITE,
				failed.getVerification().stage());
	}

	@Test
	void approvedCandidateRemainsCanonicalForLaterDuplicate() throws IOException {
		Path candidateDir = tempDir.resolve("approved-candidates"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate approved = candidate("commit-z", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		approved.setVerification(CandidateVerification.success(CandidateVerifier.VERSION, 1, 1));
		approved.transitionTo(CandidateStatus.DSL_VALID, "test", "valid"); //$NON-NLS-1$ //$NON-NLS-2$
		approved.transitionTo(CandidateStatus.BEHAVIOR_VALID, "test", "valid"); //$NON-NLS-1$ //$NON-NLS-2$
		approved.transitionTo(CandidateStatus.READY_FOR_REVIEW, "test", "valid"); //$NON-NLS-1$ //$NON-NLS-2$
		approved.transitionTo(CandidateStatus.APPROVED, "reviewer", "approved"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(approved);
		store.save(candidate("commit-a", "2026-01-01T00:00:00Z")); //$NON-NLS-1$ //$NON-NLS-2$

		CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("approved-report").toString() //$NON-NLS-1$ //$NON-NLS-2$
		});

		List<MiningCandidate> candidates = store.loadAll();
		assertEquals(CandidateStatus.APPROVED, candidates.stream()
				.filter(candidate -> candidate.getCandidateId().equals(approved.getCandidateId()))
				.findFirst().orElseThrow().getStatus());
		assertEquals(1, candidates.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.DUPLICATE)
				.count());
	}

	@Test
	void marksCandidateThatDuplicatesCuratedRule() throws IOException {
		Path candidateDir = tempDir.resolve("curated-duplicate-candidates"); //$NON-NLS-1$
		Path curatedDir = tempDir.resolve("curated-rules"); //$NON-NLS-1$
		Files.createDirectories(curatedDir);
		Files.writeString(curatedDir.resolve("arithmetic.sandbox-hint"), """
				<!id: arithmetic>
				<!description: Existing reviewed arithmetic rules>

				$x + 0
				=> $x
				;;
				""", StandardCharsets.UTF_8); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		store.save(candidate("commit-new", "2026-03-01T00:00:00Z")); //$NON-NLS-1$ //$NON-NLS-2$

		CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("curated-duplicate-report").toString(), //$NON-NLS-1$ //$NON-NLS-2$
				"--curated-hint-dir", curatedDir.toString() //$NON-NLS-1$
		});

		MiningCandidate duplicate = store.loadAll().get(0);
		assertEquals(CandidateStatus.DUPLICATE, duplicate.getStatus());
		assertEquals(CandidateVerification.Stage.DUPLICATE,
				duplicate.getVerification().stage());
		assertTrue(duplicate.getVerification().message()
				.contains("curated rule arithmetic.sandbox-hint#rule 1")); //$NON-NLS-1$
	}

	@ParameterizedTest
	@EnumSource(value = CandidateStatus.class, names = { "DISCOVERED", "READY_FOR_REVIEW" })
	void rejectedRuleDoesNotReturnFromAnotherCommit(CandidateStatus initialStatus) throws IOException {
		Path candidateDir = tempDir.resolve("rejected-rule"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("reviewed", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		String reason = "Already covered by a binding-aware cleanup"; //$NON-NLS-1$
		rejected.transitionTo(CandidateStatus.REJECTED, "reviewer", reason); //$NON-NLS-1$
		store.save(rejected);

		// An earlier discovery date and different metadata must not bypass review.
		MiningCandidate rediscovered = initialStatus == CandidateStatus.READY_FOR_REVIEW
				? readyCandidate("other-commit", "2026-01-01T00:00:00Z") //$NON-NLS-1$ //$NON-NLS-2$
				: candidate("other-commit", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		rediscovered.setDslRule("@id: rediscovered\n// Another source\n$x + 0\n=> $x\n;;"); //$NON-NLS-1$
		store.save(rediscovered);

		verifyCandidates(candidateDir);

		MiningCandidate retained = store.findById(rejected.getCandidateId()).orElseThrow();
		assertEquals(CandidateStatus.REJECTED, retained.getStatus());
		assertEquals(reason, retained.getRejectionReason());
		assertEquals(rejected.getTransitions(), retained.getTransitions());
		assertEquals(rejected.getVerification(), retained.getVerification());
		assertEquals(rejected.getRevision(), retained.getRevision());
		MiningCandidate duplicate = store.findById(rediscovered.getCandidateId()).orElseThrow();
		assertEquals(CandidateStatus.DUPLICATE, duplicate.getStatus());
		assertEquals(CandidateVerification.Stage.DUPLICATE, duplicate.getVerification().stage());
		assertTrue(duplicate.getVerification().message().contains(rejected.getCandidateId()));
		assertTrue(duplicate.getVerification().message().contains(reason));
		assertTrue(store.loadByStatus(CandidateStatus.READY_FOR_REVIEW).isEmpty());

		verifyCandidates(candidateDir);
		assertEquals(duplicate.getTransitions(),
				store.findById(duplicate.getCandidateId()).orElseThrow().getTransitions());
		assertEquals(rejected.getTransitions(),
				store.findById(rejected.getCandidateId()).orElseThrow().getTransitions());
	}

	@Test
	void guardDistinctRefinementCanBeReviewedAfterRejection() throws IOException {
		Path candidateDir = tempDir.resolve("guarded-refinement"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("unguarded", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		rejected.transitionTo(CandidateStatus.REJECTED, "reviewer", "String concatenation is not addition"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(rejected);
		MiningCandidate refined = candidate("guarded", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		refined.setDslRule("$x + 0 :: instanceof($x, \"int\")\n=> $x\n;;"); //$NON-NLS-1$
		refined.setNegativeExample("class T { String m(String value) { return value + 0; } }"); //$NON-NLS-1$
		store.save(refined);

		verifyCandidates(candidateDir);

		MiningCandidate result = store.findById(refined.getCandidateId()).orElseThrow();
		assertEquals(CandidateStatus.READY_FOR_REVIEW, result.getStatus());
		assertTrue(result.getVerification().successful());
		assertEquals(CandidateStatus.REJECTED,
				store.findById(rejected.getCandidateId()).orElseThrow().getStatus());
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void unverifiedRejectionDoesNotSuppressValidProposal(boolean failedVerification) throws IOException {
		Path candidateDir = tempDir.resolve("unverified-rejection"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = candidate("invalid", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		if (failedVerification) {
			rejected.setVerification(CandidateVerification.failure(
					CandidateVerification.Stage.AFTER_REWRITE, "Invalid example", CandidateVerifier.VERSION, 1, 1)); //$NON-NLS-1$
		}
		rejected.transitionTo(CandidateStatus.REJECTED, "policy", "Incomplete proposal"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(rejected);
		MiningCandidate valid = candidate("valid", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(valid);

		verifyCandidates(candidateDir);

		assertEquals(CandidateStatus.READY_FOR_REVIEW,
				store.findById(valid.getCandidateId()).orElseThrow().getStatus());
	}

	@Test
	void sourceVersionRevisionInvalidatesRejectionBeforeDuplicateSelection() throws IOException {
		Path candidateDir = tempDir.resolve("source-version-revision"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("reviewed", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		// Blank legacy data uses the implicit source 21 until the CLI supplies 17.
		rejected.setSourceVersion(""); //$NON-NLS-1$
		rejected.transitionTo(CandidateStatus.REJECTED, "reviewer", "Review of the source-21 revision"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(rejected);
		assertFalse(store.findById(rejected.getCandidateId()).orElseThrow().hasDeclaredSourceVersion());
		MiningCandidate valid = candidate("source-17", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		valid.setSourceVersion("17"); //$NON-NLS-1$
		store.save(valid);

		assertEquals(0, CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("report").toString(), //$NON-NLS-1$ //$NON-NLS-2$
				"--source-version", "17" //$NON-NLS-1$ //$NON-NLS-2$
		}));

		MiningCandidate revised = store.findById(rejected.getCandidateId()).orElseThrow();
		assertEquals(2, revised.getRevision());
		assertEquals("17", revised.getSourceVersion()); //$NON-NLS-1$
		assertNull(revised.getRejectionReason());
		assertEquals(CandidateStatus.READY_FOR_REVIEW,
				store.findById(valid.getCandidateId()).orElseThrow().getStatus());
	}

	@Test
	void legacyFilenameMigrationPrecedesSourceVersionInvalidation() throws IOException {
		Path candidateDir = tempDir.resolve("legacy-rejection"); //$NON-NLS-1$
		Files.createDirectories(candidateDir);
		Path legacyPath = candidateDir.resolve("legacy-rejected-candidate.json"); //$NON-NLS-1$
		MiningCandidate example = candidate("same-commit", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		writeLegacyCandidate(legacyPath, example.getDslRule(), example.getBeforeExample(),
				example.getAfterExample(), example.getNegativeExample());
		// Raw schema-v1 data has neither a canonical filename nor sourceVersion.
		Files.writeString(legacyPath, Files.readString(legacyPath).replace("\"status\": \"DSL_VALID\"", """
				"status": "REJECTED",
				"rejectionReason": "Review of the implicit source-21 revision",
				"verification": { "successful": true, "stage": "SUCCESS",
				  "message": "Candidate behavior verified", "verifierVersion": "7",
				  "verifiedAt": "2026-01-01T00:00:00Z", "matches": 1, "replacements": 1 }
				"""), StandardCharsets.UTF_8); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate valid = candidate("source-17", "2025-12-31T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		valid.setSourceVersion("17"); //$NON-NLS-1$
		store.save(valid);

		assertEquals(0, CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("report").toString(), //$NON-NLS-1$ //$NON-NLS-2$
				"--source-version", "17" //$NON-NLS-1$ //$NON-NLS-2$
		}));

		assertEquals(CandidateStatus.READY_FOR_REVIEW,
				store.findById(valid.getCandidateId()).orElseThrow().getStatus());
		MiningCandidate revised = store.findById(example.getCandidateId()).orElseThrow();
		assertEquals(2, revised.getRevision());
		assertEquals("17", revised.getSourceVersion()); //$NON-NLS-1$
		assertNull(revised.getRejectionReason());
		assertEquals(2, store.loadAll().size());
		assertFalse(Files.exists(legacyPath));
	}

	@Test
	void malformedRejectedRuleDoesNotAbortVerification() throws IOException {
		Path candidateDir = tempDir.resolve("malformed-rejection"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("legacy", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		rejected.transitionTo(CandidateStatus.REJECTED, "reviewer", "Unusable legacy proposal"); //$NON-NLS-1$ //$NON-NLS-2$
		rejected.setDslRule(""); //$NON-NLS-1$
		store.save(rejected);
		MiningCandidate valid = candidate("valid", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(valid);

		verifyCandidates(candidateDir);

		assertEquals(CandidateStatus.READY_FOR_REVIEW,
				store.findById(valid.getCandidateId()).orElseThrow().getStatus());
		assertEquals(CandidateStatus.REJECTED,
				store.findById(rejected.getCandidateId()).orElseThrow().getStatus());
	}

	@ParameterizedTest
	@EnumSource(value = CandidateStatus.class, names = { "APPROVED", "PROMOTED" })
	void rejectionDoesNotOverrideExistingApproval(CandidateStatus approvedStatus) throws IOException {
		Path candidateDir = tempDir.resolve("existing-approval"); //$NON-NLS-1$
		CandidateStore store = new CandidateStore(candidateDir);
		MiningCandidate rejected = readyCandidate("rejected", "2026-01-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		rejected.transitionTo(CandidateStatus.REJECTED, "reviewer", "Rejected source proposal"); //$NON-NLS-1$ //$NON-NLS-2$
		store.save(rejected);
		MiningCandidate approved = readyCandidate("approved", "2026-02-01T00:00:00Z"); //$NON-NLS-1$ //$NON-NLS-2$
		approved.transitionTo(CandidateStatus.APPROVED, "reviewer", "Separate approval"); //$NON-NLS-1$ //$NON-NLS-2$
		if (approvedStatus == CandidateStatus.PROMOTED) {
			approved.transitionTo(CandidateStatus.PROMOTED, "reviewer", "Merged"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		store.save(approved);

		verifyCandidates(candidateDir);

		MiningCandidate retained = store.findById(approved.getCandidateId()).orElseThrow();
		assertEquals(approvedStatus, retained.getStatus());
		assertEquals(approved.getTransitions(), retained.getTransitions());
		assertEquals(approved.getVerification(), retained.getVerification());
	}

	private void verifyCandidates(Path candidateDir) throws IOException {
		assertEquals(0, CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("report").toString() //$NON-NLS-1$ //$NON-NLS-2$
		}));
	}

	private static MiningCandidate readyCandidate(String commit, String discoveredAt) {
		MiningCandidate candidate = candidate(commit, discoveredAt);
		candidate.setSourceVersion("21"); //$NON-NLS-1$
		CandidateVerification verification = new CandidateVerifier().verify(candidate);
		assertTrue(verification.successful(), verification.message());
		candidate.setVerification(verification);
		candidate.transitionTo(CandidateStatus.DSL_VALID, "test", "verified"); //$NON-NLS-1$ //$NON-NLS-2$
		candidate.transitionTo(CandidateStatus.BEHAVIOR_VALID, "test", "verified"); //$NON-NLS-1$ //$NON-NLS-2$
		candidate.transitionTo(CandidateStatus.READY_FOR_REVIEW, "test", "verified"); //$NON-NLS-1$ //$NON-NLS-2$
		return candidate;
	}

	@Test
	void migratesMultipleLegacyCandidatesFromOneOriginWithoutCollision() throws IOException {
		Path candidateDir = tempDir.resolve("legacy-candidates"); //$NON-NLS-1$
		Files.createDirectories(candidateDir);
		writeLegacyCandidate(candidateDir.resolve("legacy-a-candidate.json"), //$NON-NLS-1$
				"$x + 0\n=> $x\n;;", //$NON-NLS-1$
				"class T { int m() { return 1 + 0; } }", //$NON-NLS-1$
				"class T { int m() { return 1; } }", //$NON-NLS-1$
				"class T { int m() { return 1 + 2; } }"); //$NON-NLS-1$
		writeLegacyCandidate(candidateDir.resolve("legacy-b-candidate.json"), //$NON-NLS-1$
				"$x * 1\n=> $x\n;;", //$NON-NLS-1$
				"class T { int m() { return 2 * 1; } }", //$NON-NLS-1$
				"class T { int m() { return 2; } }", //$NON-NLS-1$
				"class T { int m() { return 2 * 3; } }"); //$NON-NLS-1$

		CandidateVerificationCli.run(new String[] {
				"--candidate-dir", candidateDir.toString(), //$NON-NLS-1$
				"--report-dir", tempDir.resolve("legacy-report").toString() //$NON-NLS-1$ //$NON-NLS-2$
		});

		List<MiningCandidate> migrated = new CandidateStore(candidateDir).loadAll();
		assertEquals(2, migrated.size());
		assertTrue(migrated.stream().allMatch(candidate -> candidate.getSchemaVersion() == 2));
		assertTrue(migrated.stream().allMatch(candidate -> candidate.getRevision() == 1));
		Set<Integer> ordinals = migrated.stream()
				.map(MiningCandidate::getCandidateOrdinal)
				.collect(Collectors.toSet());
		assertEquals(Set.of(0, 1), ordinals);
		assertEquals(2, migrated.stream()
				.filter(candidate -> candidate.getStatus() == CandidateStatus.READY_FOR_REVIEW)
				.count());
		assertFalse(Files.exists(candidateDir.resolve("legacy-a-candidate.json"))); //$NON-NLS-1$
		assertFalse(Files.exists(candidateDir.resolve("legacy-b-candidate.json"))); //$NON-NLS-1$
	}

	private static void writeLegacyCandidate(Path path, String dslRule, String before,
			String after, String negative) throws IOException {
		String json = """
				{
				  "dslRule": %s,
				  "beforeExample": %s,
				  "afterExample": %s,
				  "negativeExample": %s,
				  "targetHintFile": "performance.sandbox-hint",
				  "sourceCommit": "same-commit",
				  "sourceRepo": "https://github.com/example/repo",
				  "category": "arithmetic",
				  "summary": "Legacy candidate",
				  "status": "DSL_VALID",
				  "discoveredAt": "2026-01-01T00:00:00Z"
				}
				""".formatted(jsonString(dslRule), jsonString(before),
				jsonString(after), jsonString(negative));
		Files.writeString(path, json, StandardCharsets.UTF_8);
	}

	private static String jsonString(String value) {
		return '"' + value.replace("\\", "\\\\") //$NON-NLS-1$ //$NON-NLS-2$
				.replace("\"", "\\\"") //$NON-NLS-1$ //$NON-NLS-2$
				.replace("\n", "\\n") + '"'; //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static MiningCandidate candidate(String commit, String discoveredAt) {
		return new MiningCandidate(
				"$x + 0\n=> $x\n;;", //$NON-NLS-1$
				"class T { int m() { return 1 + 0; } }", //$NON-NLS-1$
				"class T { int m() { return 1; } }", //$NON-NLS-1$
				"class T { int m() { return 1 + 2; } }", //$NON-NLS-1$
				"performance.sandbox-hint", //$NON-NLS-1$
				commit,
				"https://github.com/example/repo", //$NON-NLS-1$
				"arithmetic", //$NON-NLS-1$
				"Remove addition of zero", //$NON-NLS-1$
				discoveredAt);
	}
}
