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
package org.sandbox.jdt.triggerpattern.git;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises batch iteration against a local repository with deterministic commit times. */
class CommitWalkerTest {

	@TempDir
	Path repoDir;

	@Test
	void readsInitialCommit() throws Exception {
		RevCommit initial;
		try (Git git = Git.init().setDirectory(repoDir.toFile()).call()) {
			initial = commit(git, 0);
		}
		try (CommitWalker walker = new CommitWalker(repoDir)) {
			assertEquals(List.of(initial), walker.nextBatch(null, null, 10));
		}
	}

	@Test
	void testNextBatchWithDateFilter() throws Exception {
		try (Git git = Git.init().setDirectory(repoDir.toFile()).call()) {
			commit(git, 0);
		}
		try (CommitWalker walker = new CommitWalker(repoDir)) {
			assertEquals(List.of(), walker.nextBatch(null, "2021-01-01", 10));
		}
	}

	@Test
	void testBatchSizeLimiting() throws Exception {
		try (Git git = Git.init().setDirectory(repoDir.toFile()).call()) {
			for (int i = 0; i < 5; i++) {
				commit(git, i);
			}
		}
		try (CommitWalker walker = new CommitWalker(repoDir)) {
			assertEquals(3, walker.nextBatch(null, null, 3).size());
		}
	}

	private static RevCommit commit(Git git, int sequence) throws GitAPIException {
		PersonIdent identity = new PersonIdent("Test", "test@example.org",
				Instant.parse("2020-01-01T00:00:00Z").plusSeconds(sequence), ZoneOffset.UTC);
		return git.commit().setAllowEmpty(true).setMessage("Commit " + sequence)
				.setAuthor(identity).setCommitter(identity).call();
	}
}
