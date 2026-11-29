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
package org.sandbox.mining.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MiningReportTest {

	@Test
	void testErrorTracking() {
		var report = new MiningReport();
		assertFalse(report.hasErrors());
		assertTrue(report.getErrors().isEmpty());

		report.addError("failedRepo", "Connection timed out");
		assertTrue(report.hasErrors());
		assertEquals(1, report.getErrors().size());
		assertEquals("Connection timed out", report.getErrors().get("failedRepo"));

		// Error repo with zero file count should appear in fileCounts
		report.addFileCount("failedRepo", 0);
		assertEquals(0, report.getFileCounts().get("failedRepo"));
	}

	@Test
	void reportViewsFollowUpdatesAndProtectRecordedResults() {
		var report = new MiningReport();
		var counts = report.getFileCounts();
		var errors = report.getErrors();
		var matches = report.getMatches();
		report.addFileCount("repo", 2);
		report.addError("repo", "offline");
		report.addMatch("repo", "hints", "rule", "A.java", 1, "before", "after");

		assertEquals(2, counts.get("repo"));
		assertEquals("offline", errors.get("repo"));
		assertEquals(1, matches.size());
		assertThrows(UnsupportedOperationException.class, counts::clear);
		assertThrows(UnsupportedOperationException.class, errors::clear);
		assertThrows(UnsupportedOperationException.class, matches::clear);
	}

	@Test
	void testMergeWithErrors() {
		var report1 = new MiningReport();
		report1.addFileCount("repo1", 10);
		report1.addError("repo2", "Clone failed");

		var report2 = new MiningReport();
		report2.addFileCount("repo3", 20);
		report2.addError("repo4", "Timeout");

		report1.merge(report2);
		assertEquals(2, report1.getErrors().size());
		assertEquals("Clone failed", report1.getErrors().get("repo2"));
		assertEquals("Timeout", report1.getErrors().get("repo4"));
	}

	@Test
	void testMiningReportBasics() {
		var report = new MiningReport();
		assertFalse(report.hasMatches());

		report.addFileCount("repo1", 10);
		report.addMatch("repo1", "collections", "use-isEmpty", "Foo.java", 42, "x.size() == 0", "x.isEmpty()");

		assertTrue(report.hasMatches());
		assertEquals(1, report.getMatches().size());
		assertEquals(10, report.getFileCounts().get("repo1"));
		assertEquals(1, report.getDistinctRuleCount("repo1"));
	}

	@Test
	void testReportMerge() {
		var report1 = new MiningReport();
		report1.addFileCount("repo1", 10);
		report1.addMatch("repo1", "h1", "r1", "A.java", 1, "code1", null);

		var report2 = new MiningReport();
		report2.addFileCount("repo2", 20);
		report2.addMatch("repo2", "h2", "r2", "B.java", 2, "code2", "replacement");

		report1.merge(report2);

		assertEquals(2, report1.getMatches().size());
		assertEquals(10, report1.getFileCounts().get("repo1"));
		assertEquals(20, report1.getFileCounts().get("repo2"));
		assertFalse(report1.getMatchesByRepo().isEmpty());
	}
}
