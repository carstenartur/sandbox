/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0, available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.mining.core.candidate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.sandbox.mining.core.candidate.CandidateReviewIssues.ReviewIssue;

class CandidateReviewIssuesTest {

	@Test
	void indexesOnlySelectedRevisionsAndKeepsTheLowestMatchingIssueNumber() {
		MiningCandidate first = new MiningCandidate();
		String id = first.getCandidateId();
		MiningCandidate second = new MiningCandidate();
		second.setCandidateId(id);
		second.setRevision(2);

		List<ReviewIssue> reviews = List.of(
				new ReviewIssue(id, 2, 42, null, false),
				new ReviewIssue(id, 3, 1, "completed", true),
				new ReviewIssue(id, 1, 31, "not_planned", true),
				new ReviewIssue(id, 2, 14, "completed", true));

		assertEquals(Map.of(id, 31), CandidateReviewIssues.index(List.of(first), reviews));
		assertEquals(Map.of(id, 14), CandidateReviewIssues.index(List.of(first, second), reviews));
	}
}
