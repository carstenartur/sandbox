/* *****************************************************************************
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
 *     Carsten Hammer - initial API and implementation
 *******************************************************************************/
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Random;
import java.util.Set;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.util.FS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests exact ref/commit checkout and cleanup without command-line Git.
 *
 * @since 1.3.4
 */
public class PinnedGitRepositoryTest {

	@TempDir
	Path temporaryDirectory;

	@ParameterizedTest
	@CsvSource({
			"false, refs/heads/fixture", //$NON-NLS-1$
			"false, refs/tags/lightweight", //$NON-NLS-1$
			"false, refs/tags/annotated", //$NON-NLS-1$
			"true, refs/heads/fixture", //$NON-NLS-1$
			"true, refs/tags/lightweight", //$NON-NLS-1$
			"true, refs/tags/annotated" //$NON-NLS-1$
	})
	void testAdvertisedTipRetainsEveryPinnedFileWithoutObsoleteGitBlobs(boolean historical, String ref) throws Exception {
		Path source = temporaryDirectory.resolve("source"), checkout = temporaryDirectory.resolve("checkout"); //$NON-NLS-1$ //$NON-NLS-2$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			sourceGit.getRepository().getConfig().setBoolean("core", null, "autocrlf", false); //$NON-NLS-1$ //$NON-NLS-2$
			sourceGit.getRepository().getConfig().save();
			byte[] obsolete = new byte[1024 * 1024];
			new Random(2054).nextBytes(obsolete);
			Files.write(source.resolve("obsolete.bin"), obsolete); //$NON-NLS-1$
			sourceGit.add().addFilepattern("obsolete.bin").call(); //$NON-NLS-1$
			RevCommit old = commit(sourceGit, source, "fixture.txt", "old\n", "Historical tree"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			ObjectId oldBlob = sourceGit.getRepository().resolve(old.name() + ":obsolete.bin"); //$NON-NLS-1$
			sourceGit.rm().addFilepattern("obsolete.bin").call(); //$NON-NLS-1$
			RevCommit pinned = commit(sourceGit, source, "fixture.txt", "pinned\r\n", "Pinned tree"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("fixture").setStartPoint(pinned).call(); //$NON-NLS-1$
			sourceGit.tag().setName("lightweight").setAnnotated(false).setObjectId(pinned).call(); //$NON-NLS-1$
			sourceGit.tag().setName("annotated").setObjectId(pinned).setMessage("Pinned release") //$NON-NLS-1$ //$NON-NLS-2$
					.setTagger(new PersonIdent("Fixture", "fixture@example.invalid")).call(); //$NON-NLS-1$ //$NON-NLS-2$
			try (var fixture = historical
					? PinnedGitRepository.cloneAtCommitCompact(checkout, source.toUri(), ref, pinned.name())
					: PinnedGitRepository.cloneAtCompact(checkout, source.toUri(), ref, pinned.name());
					var inspected = Git.open(checkout.toFile())) {
				assertEquals(pinned.name(), fixture.headCommit());
				assertEquals("pinned\r\n", fixture.readString("fixture.txt")); //$NON-NLS-1$ //$NON-NLS-2$
				assertFalse(Files.exists(checkout.resolve("obsolete.bin"))); //$NON-NLS-1$
				assertFalse(inspected.getRepository().getObjectDatabase().has(oldBlob),
						"Removed historical blobs must not occupy the shallow fixture's object store"); //$NON-NLS-1$
				assertFalse(inspected.getRepository().getObjectDatabase().has(old));
				assertEquals(Set.of(pinned), inspected.getRepository().getObjectDatabase().getShallowCommits());
				assertTrue(inspected.status().call().isClean());
			}
			// Default callers (including the release-aligned LTK patch) inspect parent trees.
			try (var fixture = historical
					? PinnedGitRepository.cloneAtCommit(checkout, source.toUri(), ref, pinned.name())
					: PinnedGitRepository.cloneAt(checkout, source.toUri(), ref, pinned.name());
					var inspected = Git.open(checkout.toFile())) {
				assertEquals(pinned.name(), fixture.headCommit());
				assertEquals(old, inspected.getRepository().resolve("HEAD^1")); //$NON-NLS-1$
				assertTrue(inspected.getRepository().getObjectDatabase().has(oldBlob));
				assertTrue(inspected.getRepository().getObjectDatabase().getShallowCommits().isEmpty());
			}
			assertTrue(sourceGit.getRepository().getObjectDatabase().has(oldBlob),
					"The source repository's historical objects must remain untouched"); //$NON-NLS-1$
		}
		assertFalse(Files.exists(checkout));
	}

	@Test
	void testExistingDanglingCheckoutLinkIsNeverTakenOver() throws Exception {
		assumeTrue(FS.DETECTED.supportsSymlinks(), "This filesystem cannot create symbolic links"); //$NON-NLS-1$
		Path source = temporaryDirectory.resolve("source"), checkout = temporaryDirectory.resolve("checkout"); //$NON-NLS-1$ //$NON-NLS-2$
		Path outside = temporaryDirectory.resolve("not-owned"); //$NON-NLS-1$
		Files.createSymbolicLink(checkout, outside);
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit pinned = commit(sourceGit, source, "fixture.txt", "pinned\n", "Pinned fixture"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("fixture").setStartPoint(pinned).call(); //$NON-NLS-1$
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAt(checkout,
					source.toUri(), "fixture", pinned.name())); //$NON-NLS-1$
			assertTrue(Files.exists(checkout, LinkOption.NOFOLLOW_LINKS));
			assertEquals(outside, Files.readSymbolicLink(checkout));
			assertFalse(Files.exists(outside, LinkOption.NOFOLLOW_LINKS));
		}
	}

	@Test
	public void testPinnedRefAndCommitIdentity() throws Exception {
		Path source = temporaryDirectory.resolve("source"); //$NON-NLS-1$
		Path checkout = temporaryDirectory.resolve("checkout"); //$NON-NLS-1$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit pinnedCommit = commit(sourceGit, source, "fixture.txt", "pinned\n", "Pinned fixture"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("fixture").setStartPoint(pinnedCommit.name()).call(); //$NON-NLS-1$
			commit(sourceGit, source, "fixture.txt", "newer\n", "Advance default branch"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

			try (PinnedGitRepository fixture = PinnedGitRepository.cloneAt(checkout, source.toUri(),
					"fixture", pinnedCommit.name())) { //$NON-NLS-1$
				assertEquals(pinnedCommit.name(), fixture.headCommit());
				assertEquals("pinned\n", fixture.readString("fixture.txt")); //$NON-NLS-1$ //$NON-NLS-2$
				assertTrue(fixture.hasRef("refs/sandbox/pinned")); //$NON-NLS-1$
				assertFalse(fixture.hasRef(Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/fixture"), //$NON-NLS-1$
						"The fixture must not create tracking refs for unrelated remote history"); //$NON-NLS-1$
			}
		}
		assertFalse(Files.exists(checkout), "Closing the fixture must remove the checkout"); //$NON-NLS-1$
	}

	@Test
	public void testMismatchedCommitFailsAndCleansCheckout() throws Exception {
		Path source = temporaryDirectory.resolve("mismatch-source"); //$NON-NLS-1$
		Path checkout = temporaryDirectory.resolve("mismatch-checkout"); //$NON-NLS-1$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit pinnedCommit = commit(sourceGit, source, "fixture.txt", "pinned\n", "Pinned fixture"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("fixture").setStartPoint(pinnedCommit.name()).call(); //$NON-NLS-1$
			RevCommit newerCommit = commit(sourceGit, source, "fixture.txt", "newer\n", //$NON-NLS-1$ //$NON-NLS-2$
					"Advance default branch"); //$NON-NLS-1$

			assertThrows(IllegalArgumentException.class,
					() -> PinnedGitRepository.cloneAt(checkout, source.toUri(), "fixture", //$NON-NLS-1$
							newerCommit.name()));
		}
		assertFalse(Files.exists(checkout), "Failed identity verification must remove the checkout"); //$NON-NLS-1$
	}

	@Test
	public void testFetchMaintenanceCompletesBeforeFixtureCleanup() throws Exception {
		Path source = temporaryDirectory.resolve("maintenance-source"); //$NON-NLS-1$
		Path checkout = temporaryDirectory.resolve("maintenance-checkout"); //$NON-NLS-1$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit pinnedCommit = commit(sourceGit, source, "fixture.txt", "pinned\n", "Pinned fixture"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("fixture").setStartPoint(pinnedCommit.name()).call(); //$NON-NLS-1$
			try (PinnedGitRepository fixture = PinnedGitRepository.cloneAt(checkout, source.toUri(),
					"fixture", pinnedCommit.name()); Git inspected = Git.open(fixture.directory().toFile())) { //$NON-NLS-1$
				assertFalse(inspected.getRepository().getConfig().getBoolean("gc", "autoDetach", true), //$NON-NLS-1$ //$NON-NLS-2$
						"Fetch maintenance must not outlive the temporary checkout"); //$NON-NLS-1$
				assertEquals(pinnedCommit.name(), fixture.headCommit());
			}
		}
		assertFalse(Files.exists(checkout), "Closing the fixture must remove the checkout"); //$NON-NLS-1$
	}

	@Test
	void testCompactHistoricalFetchProvesReachabilityAcrossShallowBoundary() throws Exception {
		Path source = temporaryDirectory.resolve("history"), checkout = temporaryDirectory.resolve("clone"); //$NON-NLS-1$ //$NON-NLS-2$
		try (Git upstream = Git.init().setInitialBranch("main").setDirectory(source.toFile()).call()) { //$NON-NLS-1$
			byte[] obsolete = new byte[1024 * 1024];
			new Random(2054).nextBytes(obsolete);
			Files.write(source.resolve("obsolete.bin"), obsolete); //$NON-NLS-1$
			upstream.add().addFilepattern("obsolete.bin").call(); //$NON-NLS-1$
			var first = commit(upstream, source, "fixture.txt", "first", "Before removal"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			var obsoleteBlob = upstream.getRepository().resolve(first.name() + ":obsolete.bin"); //$NON-NLS-1$
			upstream.rm().addFilepattern("obsolete.bin").call(); //$NON-NLS-1$
			var history = new ArrayList<RevCommit>();
			for (int i = 0; i < 53; i++) {
				history.add(commit(upstream, source, "fixture.txt", "revision " + i, "Advance fixture")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			}
			var recent = history.get(33); // 19 commits behind the advertised tip.
			try (var fixture = PinnedGitRepository.cloneAtCommitCompact(checkout, source.toUri(), "refs/heads/main", recent.name()); //$NON-NLS-1$
					var inspected = Git.open(checkout.toFile())) {
				assertEquals(recent.name(), fixture.headCommit());
				assertEquals("revision 33", fixture.readString("fixture.txt")); //$NON-NLS-1$ //$NON-NLS-2$
				assertEquals(history.getLast(), inspected.getRepository().resolve("refs/sandbox/pinned")); //$NON-NLS-1$
				assertEquals(Set.of(history.get(21)), inspected.getRepository().getObjectDatabase().getShallowCommits());
				assertFalse(inspected.getRepository().getObjectDatabase().has(obsoleteBlob));
			}
			var distant = history.getFirst(); // Older than the shallow boundary.
			try (var fixture = PinnedGitRepository.cloneAtCommitCompact(checkout, source.toUri(), "refs/heads/main", distant.name()); //$NON-NLS-1$
					var inspected = Git.open(checkout.toFile())) {
				assertEquals(distant.name(), fixture.headCommit());
				assertEquals("revision 0", fixture.readString("fixture.txt")); //$NON-NLS-1$ //$NON-NLS-2$
				assertTrue(inspected.getRepository().getObjectDatabase().getShallowCommits().isEmpty());
				assertTrue(inspected.getRepository().getObjectDatabase().has(obsoleteBlob));
			}
			upstream.checkout().setName(distant.name()).call();
			var outside = commit(upstream, source, "fixture.txt", "other", "Divergent history"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAtCommitCompact(checkout,
					source.toUri(), "refs/heads/main", outside.name())); //$NON-NLS-1$
			assertFalse(Files.exists(checkout));
		}
	}

	@Test
	public void testHistoricalCommitSurvivesAdvertisedRefAdvanceWithoutWeakeningTipContract() throws Exception {
		Path source = temporaryDirectory.resolve("historical-source"), checkout = temporaryDirectory.resolve("historical-checkout"); //$NON-NLS-1$ //$NON-NLS-2$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit pinned = commit(sourceGit, source, "fixture.txt", "pinned\n", "Pinned fixture"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.checkout().setCreateBranch(true).setName("advancing").call(); //$NON-NLS-1$
			commit(sourceGit, source, "fixture.txt", "newer\n", "Advance source ref"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAt(checkout, source.toUri(),
					"refs/heads/advancing", pinned.name())); //$NON-NLS-1$
			assertFalse(Files.exists(checkout));
			try (var fixture = PinnedGitRepository.cloneAtCommitCompact(checkout, source.toUri(), "refs/heads/advancing", pinned.name()); //$NON-NLS-1$
					var inspected = Git.open(checkout.toFile())) {
				assertEquals(pinned.name(), fixture.headCommit());
				assertEquals("pinned\n", fixture.readString("fixture.txt")); //$NON-NLS-1$ //$NON-NLS-2$
				assertEquals(pinned.name(), inspected.getRepository().getFullBranch());
				assertEquals(source.toUri().toString(), inspected.getRepository().getConfig().getString("remote", "origin", "url")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				assertTrue(inspected.getRepository().getObjectDatabase().getShallowCommits().isEmpty(),
						"A historical pin keeps the fetched ancestry needed to prove reachability"); //$NON-NLS-1$
			}
		}
		assertFalse(Files.exists(checkout));
	}

	@Test
	public void testHistoricalCommitRejectsDivergentHistoryWrongCommitAndMissingSourceRef() throws Exception {
		Path source = temporaryDirectory.resolve("divergent-source"), checkout = temporaryDirectory.resolve("rejected-checkout"); //$NON-NLS-1$ //$NON-NLS-2$
		try (Git sourceGit = Git.init().setDirectory(source.toFile()).call()) {
			RevCommit root = commit(sourceGit, source, "fixture.txt", "root\n", "Root"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.checkout().setCreateBranch(true).setName("source").call(); //$NON-NLS-1$
			commit(sourceGit, source, "fixture.txt", "tip\n", "Source tip"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.checkout().setName(root.name()).call();
			RevCommit divergent = commit(sourceGit, source, "fixture.txt", "unrelated\n", "Divergent commit"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			sourceGit.branchCreate().setName("unrelated").call(); //$NON-NLS-1$
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAtCommit(checkout, source.toUri(),
					"refs/heads/source", divergent.name())); //$NON-NLS-1$
			assertFalse(Files.exists(checkout));
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAtCommit(checkout, source.toUri(),
					"refs/heads/source", "0000000000000000000000000000000000000000")); //$NON-NLS-1$ //$NON-NLS-2$
			assertFalse(Files.exists(checkout));
			assertThrows(IllegalArgumentException.class, () -> PinnedGitRepository.cloneAtCommit(checkout, source.toUri(),
					"refs/heads/missing", root.name())); //$NON-NLS-1$
			assertFalse(Files.exists(checkout));
		}
	}

	private static RevCommit commit(Git git, Path repository, String relativePath, String contents,
			String message) throws Exception {
		Path file = repository.resolve(relativePath);
		Files.createDirectories(file.getParent());
		Files.writeString(file, contents, StandardCharsets.UTF_8);
		git.add().addFilepattern(relativePath).call();
		return git.commit()
				.setMessage(message)
				.setAuthor("Sandbox policy test", "sandbox@example.invalid") //$NON-NLS-1$ //$NON-NLS-2$
				.setCommitter("Sandbox policy test", "sandbox@example.invalid") //$NON-NLS-1$ //$NON-NLS-2$
				.call();
	}
}
