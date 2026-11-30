/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.mining.core.candidate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class CandidateReportSummaryTest {

	@Test
	void countsActiveFailuresAndHistoricalReviewsInOneTraversal() {
		var failure = CandidateVerification.failure(CandidateVerification.Stage.DSL_PARSE, "parse", "v1", 0, 0);
		var dependency = CandidateVerification.failure(CandidateVerification.Stage.DEPENDENCY_RESOLUTION,
				"import", "v1", 0, 0);
		var historical = candidate(CandidateStatus.SUPERSEDED, dependency);
		var closure = new CandidateTransition(CandidateStatus.READY_FOR_REVIEW, CandidateStatus.SUPERSEDED,
				"CandidateReviewIssues", "closed", "2026-01-01T00:00:00Z");
		historical.setTransitions(List.of(closure, closure));
		var candidates = Stream.of(
				candidate(CandidateStatus.READY_FOR_REVIEW, CandidateVerification.success("v1", 1, 1)),
				candidate(CandidateStatus.REJECTED, failure), candidate(CandidateStatus.DUPLICATE, dependency),
				historical, candidate(CandidateStatus.SUPERSEDED, null), candidate(CandidateStatus.DISCOVERED, null),
				candidate(CandidateStatus.DISCOVERED, failure), candidate(CandidateStatus.DSL_VALID, failure),
				candidate(CandidateStatus.DSL_VALID, dependency), candidate(CandidateStatus.DISCOVERED, dependency),
				candidate(CandidateStatus.BEHAVIOR_VALID, dependency));
		var cursor = candidates.iterator();
		assertEquals("""
				- Candidates ready for review: 1
				- Other deterministic verification failures: 2
				- Candidates with unresolved imports (invalid source or unavailable dependencies): 3
				- Rejected candidates: 1
				- Historical closed reviews: 1
				""", CandidateVerificationCli.ReportSummary.from(() -> cursor).toMarkdown());
	}

	private static MiningCandidate candidate(CandidateStatus status, CandidateVerification verification) {
		MiningCandidate candidate = new MiningCandidate();
		candidate.setStatus(status);
		candidate.setVerification(verification);
		return candidate;
	}
}
