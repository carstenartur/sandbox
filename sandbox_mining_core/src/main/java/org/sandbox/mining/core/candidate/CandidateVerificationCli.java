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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Post-processes staged candidate JSON after discovery. */
public final class CandidateVerificationCli {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private CandidateVerificationCli() {
	}

	public static void main(String[] args) {
		try {
			int exitCode = run(args);
			if (exitCode != 0) {
				System.exit(exitCode);
			}
		} catch (Exception e) {
			System.err.println("Candidate verification failed (" + e.getClass().getSimpleName() //$NON-NLS-1$
					+ "). Check the options, candidate files and report directory."); //$NON-NLS-1$
			System.exit(1);
		}
	}

	static int run(String[] args) throws IOException {
		Path candidateDir = Path.of("mining-candidates"); //$NON-NLS-1$
		Path reportDir = Path.of("docs/mining-report"); //$NON-NLS-1$
		Path curatedHintDir = null;
		Path reviewIssues = null;
		Path reviewIssueIndex = null;
		String defaultSourceVersion = "21"; //$NON-NLS-1$

		for (int i = 0; i < args.length; i++) {
			switch (args[i]) {
			case "--candidate-dir": //$NON-NLS-1$
				candidateDir = Path.of(requireValue(args, ++i, "--candidate-dir")); //$NON-NLS-1$
				break;
			case "--report-dir": //$NON-NLS-1$
				reportDir = Path.of(requireValue(args, ++i, "--report-dir")); //$NON-NLS-1$
				break;
			case "--curated-hint-dir": //$NON-NLS-1$
				curatedHintDir = Path.of(requireValue(args, ++i, "--curated-hint-dir")); //$NON-NLS-1$
				break;
			case "--source-version": //$NON-NLS-1$
				defaultSourceVersion = requireValue(args, ++i, "--source-version"); //$NON-NLS-1$
				break;
			case "--review-issues": //$NON-NLS-1$
				reviewIssues = Path.of(requireValue(args, ++i, "--review-issues")); //$NON-NLS-1$
				break;
			case "--review-issue-index": //$NON-NLS-1$
				reviewIssueIndex = Path.of(requireValue(args, ++i, "--review-issue-index")); //$NON-NLS-1$
				break;
			default:
				throw new IllegalArgumentException("Unknown option: " + args[i]); //$NON-NLS-1$
			}
		}
		if (reviewIssueIndex != null && reviewIssues == null) {
			throw new IllegalArgumentException("--review-issue-index requires --review-issues");
		}

		Map<String, String> curatedRuleIndex = curatedHintDir == null
				? Map.of() : RuleFingerprintIndex.loadCurated(curatedHintDir);
		if (!curatedRuleIndex.isEmpty()) {
			System.out.println("Loaded " + curatedRuleIndex.size() //$NON-NLS-1$
					+ " curated rule fingerprints from " + curatedHintDir); //$NON-NLS-1$
		}

		CandidateStore store = new CandidateStore(candidateDir);
		List<MiningCandidate> candidates = new ArrayList<>(store.loadAll());
		List<CandidateReviewIssues.ReviewIssue> reviews = reviewIssues == null
				? List.of() : CandidateReviewIssues.reconcile(candidates, reviewIssues);
		migrateLegacyCandidates(candidates, store);
		for (MiningCandidate candidate : candidates) {
			if (!candidate.hasDeclaredSourceVersion()) {
				candidate.setSourceVersion(defaultSourceVersion);
				// A changed fallback may invalidate this revision's review.
				// Complete that reset before selecting canonical candidates.
				store.save(candidate);
			}
		}
		candidates.sort(candidatePriority());
		Map<String, String> reviewedRuleIndex = indexReviewedRules(candidates, curatedRuleIndex);
		CandidateVerifier verifier = new CandidateVerifier();
		Map<String, String> canonicalByRuleFingerprint = new HashMap<>();

		int verified = 0;
		int failed = 0;
		int duplicates = 0;
		for (MiningCandidate candidate : candidates) {
			if (isDiscarded(candidate.getStatus())) {
				store.save(candidate);
				continue;
			}

			if (candidate.getStatus() == CandidateStatus.PROMOTED
					|| candidate.getStatus() == CandidateStatus.APPROVED) {
				canonicalByRuleFingerprint.putIfAbsent(
						semanticFingerprint(candidate), candidate.getCandidateId());
				store.save(candidate);
				continue;
			}

			if (candidate.getStatus() == CandidateStatus.READY_FOR_REVIEW) {
				String fingerprint = semanticFingerprint(candidate);
				String reviewedReference = reviewedRuleIndex.get(fingerprint);
				if (reviewedReference != null) {
					markDuplicate(candidate, reviewedReference);
					duplicates++;
				} else {
					String canonicalId = canonicalByRuleFingerprint.putIfAbsent(
							fingerprint, candidate.getCandidateId());
					if (canonicalId != null && !canonicalId.equals(candidate.getCandidateId())) {
						markDuplicate(candidate, "staged candidate " + canonicalId); //$NON-NLS-1$
						duplicates++;
					}
				}
				store.save(candidate);
				continue;
			}

			CandidateVerification verification = verifier.verify(candidate);
			candidate.setVerification(verification);
			if (!verification.successful()) {
				failed++;
				System.out.println("Candidate " + candidate.getCandidateId() + " failed at " //$NON-NLS-1$ //$NON-NLS-2$
						+ verification.stage() + ": " + verification.message()); //$NON-NLS-1$
				store.save(candidate);
				continue;
			}

			String fingerprint = semanticFingerprint(candidate);
			String reviewedReference = reviewedRuleIndex.get(fingerprint);
			if (reviewedReference != null) {
				markDuplicate(candidate, reviewedReference);
				duplicates++;
			} else {
				String canonicalId = canonicalByRuleFingerprint.putIfAbsent(
						fingerprint, candidate.getCandidateId());
				if (canonicalId != null && !canonicalId.equals(candidate.getCandidateId())) {
					markDuplicate(candidate, "staged candidate " + canonicalId); //$NON-NLS-1$
					duplicates++;
				} else {
					advanceToReadyForReview(candidate);
					verified++;
					System.out.println("Verified candidate " + candidate.getCandidateId()); //$NON-NLS-1$
				}
			}
			store.save(candidate);
		}

		List<MiningCandidate> updated = store.loadAll().stream()
				.sorted(Comparator.comparing(MiningCandidate::getCandidateId))
				.toList();
		ReportSummary summary = writeReport(updated, candidateDir, reportDir);
		if (reviewIssueIndex != null) {
			Files.writeString(reviewIssueIndex, GSON.toJson(CandidateReviewIssues.index(updated, reviews)), StandardCharsets.UTF_8);
		}
		System.out.println("Candidate verification summary: " + verified + " verified, " //$NON-NLS-1$ //$NON-NLS-2$
				+ failed + " failed, " + duplicates + " duplicates, " //$NON-NLS-1$ //$NON-NLS-2$
				+ summary.readyForReview() + " ready for review"); //$NON-NLS-1$
		return 0;
	}

	private static Map<String, String> indexReviewedRules(List<MiningCandidate> candidates,
			Map<String, String> curatedRuleIndex) {
		Map<String, String> reviewed = new HashMap<>();
		// Rejections sort after active candidates. Index them first so another
		// source commit cannot make the same reviewed rule ready again.
		for (MiningCandidate candidate : candidates) {
			CandidateVerification verification = candidate.getVerification();
			if (candidate.getStatus() != CandidateStatus.REJECTED
					|| verification == null || !verification.successful()) {
				continue;
			}
			try {
				String reference = "rejected candidate " + candidate.getCandidateId(); //$NON-NLS-1$
				String reason = candidate.getRejectionReason();
				if (reason != null && !reason.isBlank()) {
					reference += ": " + reason; //$NON-NLS-1$
				}
				reviewed.putIfAbsent(semanticFingerprint(candidate), reference);
			} catch (IOException e) {
				// A malformed legacy rejection must not block unrelated candidates.
				System.err.println("Cannot index rejected candidate " + candidate.getCandidateId() //$NON-NLS-1$
						+ ": " + e.getMessage()); //$NON-NLS-1$
			}
		}
		curatedRuleIndex.forEach((fingerprint, reference) ->
				reviewed.putIfAbsent(fingerprint, "curated rule " + reference)); //$NON-NLS-1$
		return reviewed;
	}

	private static String semanticFingerprint(MiningCandidate candidate) throws IOException {
		return RuleFingerprintIndex.fingerprintDsl(candidate.getDslRule());
	}

	private static void markDuplicate(MiningCandidate candidate, String duplicateOf) {
		String message = "Normalized DSL duplicates " + duplicateOf; //$NON-NLS-1$
		candidate.setVerification(CandidateVerification.failure(
				CandidateVerification.Stage.DUPLICATE, message,
				CandidateVerifier.VERSION, 0, 0));
		candidate.transitionTo(CandidateStatus.DUPLICATE,
				"CandidateVerificationCli", message); //$NON-NLS-1$
	}

	/**
	 * Assigns deterministic ordinals before schema-v1 candidates are renamed.
	 * This prevents multiple proposals from one commit from collapsing onto the
	 * same schema-v2 filename during migration.
	 */
	private static void migrateLegacyCandidates(Collection<MiningCandidate> candidates,
			CandidateStore store) throws IOException {
		Map<String, Integer> nextOrdinalByOrigin = new HashMap<>();
		for (MiningCandidate candidate : candidates) {
			if (candidate.getSchemaVersion() >= 2) {
				nextOrdinalByOrigin.merge(originKey(candidate),
						candidate.getCandidateOrdinal() + 1, Math::max);
			}
		}
		for (MiningCandidate candidate : candidates) {
			if (candidate.getSchemaVersion() >= 2) {
				continue;
			}
			String origin = originKey(candidate);
			int ordinal = nextOrdinalByOrigin.getOrDefault(origin, 0);
			nextOrdinalByOrigin.put(origin, ordinal + 1);
			candidate.setCandidateId(null);
			candidate.setCandidateOrdinal(ordinal);
			candidate.setSchemaVersion(2);
			// Preserve the old source version under the canonical ID so a later
			// fallback change can invalidate its verification and review revision.
			store.save(candidate);
		}
	}

	private static String originKey(MiningCandidate candidate) {
		return String.join("\n", //$NON-NLS-1$
				nullToEmpty(candidate.getSourceRepo()),
				nullToEmpty(candidate.getSourceCommit()),
				nullToEmpty(candidate.getCategory()),
				nullToEmpty(candidate.getTargetHintFile()));
	}

	private static Comparator<MiningCandidate> candidatePriority() {
		return Comparator.comparingInt((MiningCandidate candidate) -> switch (candidate.getStatus()) {
		case PROMOTED -> 0;
		case APPROVED -> 1;
		case READY_FOR_REVIEW -> 2;
		case BEHAVIOR_VALID -> 3;
		case DSL_VALID -> 4;
		case DISCOVERED -> 5;
		case REJECTED, DUPLICATE, SUPERSEDED -> 9;
		}).thenComparing(candidate -> candidate.getDiscoveredAt() == null
				? "9999" : candidate.getDiscoveredAt()) //$NON-NLS-1$
				.thenComparing(MiningCandidate::getCandidateId);
	}

	private static void advanceToReadyForReview(MiningCandidate candidate) {
		if (candidate.getStatus() == CandidateStatus.DISCOVERED) {
			candidate.transitionTo(CandidateStatus.DSL_VALID,
					"CandidateVerifier", "DSL parser and validator passed"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (candidate.getStatus() == CandidateStatus.DSL_VALID) {
			candidate.transitionTo(CandidateStatus.BEHAVIOR_VALID,
					"CandidateVerifier", "Positive and negative behavior examples passed"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (candidate.getStatus() == CandidateStatus.BEHAVIOR_VALID) {
			candidate.transitionTo(CandidateStatus.READY_FOR_REVIEW,
					"CandidateVerificationCli", "All deterministic candidate gates passed"); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	record ReportSummary(long readyForReview, long otherFailures, long unresolvedImports,
			long rejected, long historicalReviews) {

		static ReportSummary from(Iterable<MiningCandidate> candidates) {
			long ready = 0;
			long otherFailures = 0;
			long unresolvedImports = 0;
			long rejected = 0;
			long historicalReviews = 0;
			for (MiningCandidate candidate : candidates) {
				CandidateStatus status = candidate.getStatus();
				if (isDiscarded(status)) {
					if (status == CandidateStatus.REJECTED) {
						rejected++;
					} else if (status == CandidateStatus.SUPERSEDED && candidate.getTransitions().stream()
							.anyMatch(transition -> "CandidateReviewIssues".equals(transition.actor()))) {
						historicalReviews++;
					}
					continue;
				}
				if (status == CandidateStatus.READY_FOR_REVIEW) {
					ready++;
				}
				CandidateVerification verification = candidate.getVerification();
				if (verification != null) {
					if (verification.stage() == CandidateVerification.Stage.DEPENDENCY_RESOLUTION) {
						unresolvedImports++;
					} else if (!verification.successful()) {
						otherFailures++;
					}
				}
			}
			return new ReportSummary(ready, otherFailures, unresolvedImports, rejected, historicalReviews);
		}

		String toMarkdown() {
			return "- Candidates ready for review: " + readyForReview
					+ "\n- Other deterministic verification failures: " + otherFailures
					+ "\n- Candidates with unresolved imports (invalid source or unavailable dependencies): " + unresolvedImports
					+ "\n- Rejected candidates: " + rejected
					+ "\n- Historical closed reviews: " + historicalReviews + "\n";
		}
	}

	private static boolean isDiscarded(CandidateStatus status) {
		return status == CandidateStatus.REJECTED
				|| status == CandidateStatus.DUPLICATE
				|| status == CandidateStatus.SUPERSEDED;
	}

	private static ReportSummary writeReport(List<MiningCandidate> candidates, Path candidateDir,
			Path reportDir) throws IOException {
		Path reportCandidates = reportDir.resolve("candidates"); //$NON-NLS-1$
		Files.createDirectories(reportCandidates);
		if (Files.isDirectory(candidateDir) && Files.isSameFile(candidateDir, reportCandidates)) {
			throw new IOException("Candidate reports must be separate from the staged candidates"); //$NON-NLS-1$
		}
		int candidateCount = candidates.size();
		JsonArray index = new JsonArray(candidateCount);
		Set<String> currentIds = HashSet.newHashSet(candidateCount);
		for (MiningCandidate candidate : candidates) {
			JsonObject entry = GSON.toJsonTree(candidate).getAsJsonObject();
			if (entry.has("sourceRepo")) { //$NON-NLS-1$
				entry.addProperty("sourceRepo", publicRepositoryUrl(candidate.getSourceRepo())); //$NON-NLS-1$
			}
			index.add(entry);
			currentIds.add(candidate.getCandidateId());
			byte[] json = (GSON.toJson(entry) + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
			Files.copy(new ByteArrayInputStream(json), reportCandidates.resolve(candidate.toFileName()),
					StandardCopyOption.REPLACE_EXISTING);
		}
		removeObsoleteCandidateReports(reportCandidates, currentIds);
		Files.writeString(reportDir.resolve("candidates.json"), //$NON-NLS-1$
				GSON.toJson(index) + System.lineSeparator(), StandardCharsets.UTF_8);
		Files.writeString(reportDir.resolve("candidates.html"), buildHtml(candidates), //$NON-NLS-1$
				StandardCharsets.UTF_8);
		ReportSummary summary = ReportSummary.from(candidates);
		Files.writeString(reportDir.resolve("candidate-summary.md"), summary.toMarkdown(), StandardCharsets.UTF_8);
		return summary;
	}

	private static void removeObsoleteCandidateReports(Path directory, Set<String> currentIds) throws IOException {
		String suffix = MiningCandidate.FILE_SUFFIX;
		try (var entries = Files.newDirectoryStream(directory, "*" + suffix)) { //$NON-NLS-1$
			for (Path entry : entries) {
				String name = directory.relativize(entry).toString();
				String id = name.substring(0, name.length() - suffix.length());
				if (MiningCandidate.isValidCandidateId(id) && !currentIds.contains(id)
						&& Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
					Files.delete(entry);
				}
			}
		}
	}

	private static String buildHtml(Iterable<MiningCandidate> candidates) {
		StringBuilder html = new StringBuilder();
		html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">") //$NON-NLS-1$
				.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">") //$NON-NLS-1$
				.append("<title>Mining candidates</title>") //$NON-NLS-1$
				.append("<style>body{font-family:system-ui,sans-serif;max-width:1200px;margin:2rem auto;padding:0 1rem}") //$NON-NLS-1$
				.append("table{border-collapse:collapse;width:100%}th,td{border:1px solid #ccc;padding:.55rem;text-align:left;vertical-align:top}") //$NON-NLS-1$
				.append("th{background:#f4f4f4}code{overflow-wrap:anywhere}.ok{font-weight:600}.fail{font-weight:600}</style></head><body>") //$NON-NLS-1$
				.append("<h1>Staged mining candidates</h1>") //$NON-NLS-1$
				.append("<p>Closed not_planned reviews are REJECTED. Other closed reviews are historical SUPERSEDED entries; closure does not prove promotion. An unresolved import may identify invalid source or an unavailable dependency. These candidates remain unsuccessful; source validity and semantic equivalence have not been established.</p>")
				.append("<p>Only candidates marked <strong>READY_FOR_REVIEW</strong> passed deterministic DSL, duplicate, and behavior checks.</p>") //$NON-NLS-1$
				.append("<table><thead><tr><th>Status</th><th>Candidate</th><th>Proposal</th><th>Source</th><th>Verification</th></tr></thead><tbody>"); //$NON-NLS-1$
		for (MiningCandidate candidate : candidates) {
			CandidateVerification verification = candidate.getVerification();
			html.append("<tr><td>").append(escape(candidate.getStatus().name())); //$NON-NLS-1$
			if (!candidate.getTransitions().isEmpty()) {
				html.append("<br>").append(escape(candidate.getTransitions().getLast().reason()));
			}
			html.append("</td><td><a href=\"candidates/") //$NON-NLS-1$
					.append(escape(candidate.toFileName())).append("\"><code>") //$NON-NLS-1$
					.append(escape(candidate.getCandidateId())).append("</code></a><br>revision ") //$NON-NLS-1$
					.append(candidate.getRevision()).append("</td><td>") //$NON-NLS-1$
					.append(escape(candidate.getSummary())).append("<br><code>") //$NON-NLS-1$
					.append(escape(candidate.getTargetHintFile())).append("</code></td><td>"); //$NON-NLS-1$
			String sourceUrl = commitUrl(candidate);
			if (sourceUrl != null) {
				html.append("<a href=\"").append(escape(sourceUrl)).append("\">"); //$NON-NLS-1$ //$NON-NLS-2$
			}
			html.append("<code>").append(escape(shortCommit(candidate.getSourceCommit()))).append("</code>"); //$NON-NLS-1$ //$NON-NLS-2$
			if (sourceUrl != null) {
				html.append("</a>"); //$NON-NLS-1$
			}
			html.append("</td><td>"); //$NON-NLS-1$
			if (verification == null) {
				html.append("not run"); //$NON-NLS-1$
			} else {
				html.append("<span class=\"") //$NON-NLS-1$
						.append(verification.successful() ? "ok" : "fail") //$NON-NLS-1$ //$NON-NLS-2$
						.append("\">").append(escape(verification.stage().name())).append("</span><br>") //$NON-NLS-1$ //$NON-NLS-2$
						.append(escape(verification.message()));
			}
			html.append("</td></tr>"); //$NON-NLS-1$
		}
		return html.append("</tbody></table></body></html>\n").toString(); //$NON-NLS-1$
	}

	private static String publicRepositoryUrl(String repository) {
		if (repository == null) {
			return ""; //$NON-NLS-1$
		}
		try {
			URI uri = new URI(repository);
			if (uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme()) //$NON-NLS-1$
					|| "http".equalsIgnoreCase(uri.getScheme()))) { //$NON-NLS-1$
				// The raw path preserves encoded repository names without exposing transport credentials.
				String port = uri.getPort() < 0 ? "" : ":" + uri.getPort(); //$NON-NLS-1$ //$NON-NLS-2$
				return uri.getScheme() + "://" + uri.getHost() + port + uri.getRawPath(); //$NON-NLS-1$
			}
		} catch (URISyntaxException e) {
			// An unparseable origin cannot be projected to a public web URL.
		}
		return ""; //$NON-NLS-1$
	}

	private static String commitUrl(MiningCandidate candidate) {
		String repo = publicRepositoryUrl(candidate.getSourceRepo());
		if (repo.isEmpty() || candidate.getSourceCommit() == null) {
			return null;
		}
		while (repo.endsWith("/")) { //$NON-NLS-1$
			repo = repo.substring(0, repo.length() - 1);
		}
		if (repo.endsWith(".git")) { //$NON-NLS-1$
			repo = repo.substring(0, repo.length() - 4);
		}
		return repo + "/commit/" + candidate.getSourceCommit(); //$NON-NLS-1$
	}

	private static String shortCommit(String commit) {
		return commit == null ? "unknown" : commit.substring(0, Math.min(12, commit.length())); //$NON-NLS-1$
	}

	private static String escape(String value) {
		if (value == null) {
			return ""; //$NON-NLS-1$
		}
		return value.replace("&", "&amp;") //$NON-NLS-1$ //$NON-NLS-2$
				.replace("<", "&lt;") //$NON-NLS-1$ //$NON-NLS-2$
				.replace(">", "&gt;") //$NON-NLS-1$ //$NON-NLS-2$
				.replace("\"", "&quot;"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value; //$NON-NLS-1$
	}

	private static String requireValue(String[] args, int index, String option) {
		if (index >= args.length) {
			throw new IllegalArgumentException(option + " requires a value"); //$NON-NLS-1$
		}
		return args[index];
	}
}
