/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.oomph.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CandidateGitRevisionTest {
    @TempDir
    Path temporary;

    @Test
    void selectsTheQueuedCommitBeforeImportWhenMainHasAdvanced() throws Exception {
        try (Git upstream = Git.init().setDirectory(temporary.resolve("upstream").toFile())
                .setInitialBranch("main").call()) {
            String queued = commit(upstream, "queued");
            String current = commit(upstream, "later merge");
            Path clone = temporary.resolve("checkout");
            String remote = upstream.getRepository().getDirectory().getAbsolutePath();
            try (Git git = Git.cloneRepository().setURI(remote).setBranch("main").setDirectory(clone.toFile()).call()) {
                assertEquals(current, git.getRepository().resolve(Constants.HEAD).name());
                CandidateGitRevision.checkout(clone, remote, queued);
                assertEquals(queued, git.getRepository().resolve(Constants.HEAD).name());
                assertEquals("queued", Files.readString(clone.resolve("source.txt")));
                // Subsequent Eclipse restarts/manual setup preserve a developer-owned untracked file.
                Files.writeString(clone.resolve("user.txt"), "user content");
                CandidateGitRevision.checkout(clone, remote, queued);
                assertEquals("user content", Files.readString(clone.resolve("user.txt")));
                assertEquals(queued, git.getRepository().resolve(Constants.HEAD).name());
            }
        }
    }

    @Test
    void rejectsUnrelatedCommitsEvenWhenAllBranchesWereCloned() throws Exception {
        try (Git upstream = Git.init().setDirectory(temporary.resolve("upstream").toFile())
                .setInitialBranch("main").call()) {
            commit(upstream, "shared");
            upstream.checkout().setCreateBranch(true).setName("unrelated").call();
            String unrelated = commit(upstream, "other branch");
            upstream.checkout().setName("main").call();
            String main = commit(upstream, "current main");
            Path clone = temporary.resolve("checkout");
            String remote = upstream.getRepository().getDirectory().getAbsolutePath();
            try (Git git = Git.cloneRepository().setURI(remote).setBranch("main").setDirectory(clone.toFile()).call()) {
                assertThrows(IllegalArgumentException.class,
                        () -> CandidateGitRevision.checkout(clone, remote, unrelated));
                assertEquals(main, git.getRepository().resolve(Constants.HEAD).name());
            }
        }
    }

    @Test
    void rejectsWrongRepositoryAndPreservesLocalChanges() throws Exception {
        try (Git upstream = Git.init().setDirectory(temporary.resolve("upstream").toFile())
                .setInitialBranch("main").call()) {
            String queued = commit(upstream, "queued");
            String current = commit(upstream, "later merge");
            Path clone = temporary.resolve("checkout");
            String remote = upstream.getRepository().getDirectory().getAbsolutePath();
            try (Git git = Git.cloneRepository().setURI(remote).setBranch("main").setDirectory(clone.toFile()).call()) {
                assertThrows(IllegalArgumentException.class,
                        () -> CandidateGitRevision.checkout(clone, temporary.toUri().toString(), queued));
                assertThrows(IllegalArgumentException.class,
                        () -> CandidateGitRevision.checkout(clone, remote, "main"));
                Files.writeString(clone.resolve("source.txt"), "local modification");
                assertThrows(IllegalStateException.class, () -> CandidateGitRevision.checkout(clone, remote, queued));
                assertEquals("local modification", Files.readString(clone.resolve("source.txt")));
                assertEquals(current, git.getRepository().resolve(Constants.HEAD).name());
            }
        }
    }

    private static String commit(Git git, String content) throws Exception {
        Files.writeString(git.getRepository().getWorkTree().toPath().resolve("source.txt"), content);
        git.add().addFilepattern("source.txt").call();
        return git.commit().setMessage(content).setAuthor("Test", "test@example.invalid")
                .setCommitter("Test", "test@example.invalid").call().name();
    }
}
