/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.oomph.probe;

import java.io.IOException;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;

/** Selects a pinned candidate after Oomph has cloned its advertised source branch. */
final class CandidateGitRevision {
    private CandidateGitRevision() {
    }

    static void checkout(Path clone, String remote, String expectedCommit) throws IOException, GitAPIException {
        if (!ObjectId.isId(expectedCommit)) {
            throw new IllegalArgumentException("Expected a complete candidate commit ID: " + expectedCommit);
        }
        ObjectId expected = ObjectId.fromString(expectedCommit);
        try (Git git = Git.open(clone.toFile())) {
            var repository = git.getRepository();
            if (!remote.equals(repository.getConfig().getString("remote", "origin", "url"))) {
                throw new IllegalArgumentException("Unexpected candidate repository");
            }
            ObjectId head = repository.resolve(Constants.HEAD);
            try (RevWalk walk = new RevWalk(repository)) {
                if (!walk.isMergedInto(walk.parseCommit(expected), walk.parseCommit(head))) {
                    throw new IllegalArgumentException("Candidate commit " + expectedCommit
                            + " is not reachable from the cloned branch at " + head.name());
                }
            }
            if (!expected.equals(head)) {
                if (!git.status().call().isClean()) {
                    throw new IllegalStateException("Candidate checkout contains local changes");
                }
                git.checkout().setName(expectedCommit).call();
            }
            if (!expected.equals(repository.resolve(Constants.HEAD))) {
                throw new IllegalStateException("Candidate checkout did not select " + expectedCommit);
            }
        }
    }
}
