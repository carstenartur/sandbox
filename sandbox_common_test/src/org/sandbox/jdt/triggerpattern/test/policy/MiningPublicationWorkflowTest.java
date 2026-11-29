/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** Checks the ordering and data sources of the public mining workflow steps. */
class MiningPublicationWorkflowTest {
    @Test
    void partialDiscoveryCanPublishOnlyCheckedFiles() throws IOException {
        String workflow = workflow("mining-core");
        ordered(workflow, "Restore staged candidate history", "Check mining inputs before discovery",
                "Discover staged candidates", "Verify candidate behavior", "Stage checked mining outputs",
                "Persist candidate data outside main", "Create review issues for verified candidates");
        String stage = step(workflow, "Stage checked mining outputs");
        assertTrue(stage.contains("steps.publication_inputs.outcome == 'success'"));
        assertTrue(stage.contains("steps.discover.outcome == 'failure'"));
        ordered(stage, "--candidate-dir mining-candidates", "--state", "--candidate", "MiningPublicationCheck", "cp -R mining-candidates");
        for (String name : new String[] { "Persist candidate data outside main", "Add mining diagnostics to job summary",
                "Upload candidate artifacts" }) {
            assertTrue(step(workflow, name).contains("steps.publication.outcome == 'success'"), name);
        }
        for (String name : new String[] { "Persist candidate data outside main", "Create review issues for verified candidates",
                "Deploy mining report", "Upload candidate artifacts", "Persist resumable scan state outside main" }) {
            assertTrue(step(workflow, name).contains("mining-public"), name);
        }
    }

    @Test
    void issueIndexBranchAndArchiveUseTheirCheckedInputs() throws IOException {
        String workflow = workflow("mining-core");
        String stage = step(workflow, "Stage checked mining outputs");
        ordered(stage, "MiningPublicationCheck", "mkdir \"$public\"", "branch_candidates=\"$RUNNER_TEMP/mining-branch-candidates\"",
                "cp -R mining-candidates/. \"$branch_candidates/\"");
        assertFalse(stage.contains("$public/mining-candidates"));
        String persist = step(workflow, "Persist candidate data outside main");
        assertTrue(persist.contains("cp -R \"$RUNNER_TEMP/mining-branch-candidates/.\" \"$DATA_WORKTREE/mining-candidates/\""));
        String issue = step(workflow, "Create review issues for verified candidates");
        assertTrue(issue.contains("pathlib.Path(os.environ['RUNNER_TEMP'], 'mining-public', 'docs', 'mining-report', 'candidates.json')"));
        assertTrue(step(workflow, "Deploy mining report").contains("destination_dir: mining-report\n          keep_files: false"));
        assertTrue(step(workflow, "Upload candidate artifacts").contains("path: ${{ runner.temp }}/mining-public/\n"));
        assertTrue(step(workflow, "Persist resumable scan state outside main").contains("cp \"$RUNNER_TEMP/mining-public/$STATE\""));
    }

    @Test
    void manualAndScheduledReportsUseTheCheckedFreshOutput() throws IOException {
        String workflow = workflow("refactoring-mining");
        String inputs = step(workflow, "Check the requested mining origin");
        assertTrue(inputs.contains("--repo-url-env REQUESTED_REPO_URL"));
        assertTrue(inputs.contains("--config .github/refactoring-mining/repos.yml"));
        assertFalse(workflow.contains("${{ inputs.repo_url }}"));
        ordered(workflow, "Check the requested mining origin", "Generate triage-only pattern report",
                "Stage the checked triage report", "Upload report artifact");
        ordered(step(workflow, "Stage the checked triage report"), "--triage-report", "cp ", "README.md");
        for (String name : new String[] { "Upload report artifact", "Publish report outside main" }) {
            String sink = step(workflow, name);
            assertTrue(sink.contains("steps.publication.outcome == 'success'"), name);
            assertTrue(sink.contains("mining-pattern-public"), name);
        }
    }

    @Test
    void rawLifecycleRecordsAreCheckedBeforePublication() throws IOException {
        String review = workflow("review-mining-candidate");
        ordered(step(review, "Apply review decision"), "MiningPublicationCheck", "CandidateReviewCli");
        ordered(step(review, "Persist review decision on candidate-data branch"), "MiningPublicationCheck", "push origin");
        ordered(review, "Generate promotion changes", "Check promoted origin before opening the pull request",
                "--fixture", "Open or update promotion pull request");
        String completion = workflow("complete-candidate-promotion");
        ordered(step(completion, "Record successful promotion"), "MiningPublicationCheck", "--candidate", "--fixture", "CandidateReviewCli");
        ordered(step(completion, "Persist promoted lifecycle state"), "MiningPublicationCheck", "push origin");
    }

    private static String workflow(String name) throws IOException {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path file = dir.resolve(".github/workflows/" + name + ".yml");
            if (Files.isRegularFile(file)) return Files.readString(file, StandardCharsets.UTF_8);
        }
        throw new IOException("Cannot locate mining workflow " + name);
    }

    private static String step(String workflow, String name) {
        int begin = workflow.indexOf("      - name: " + name + "\n");
        assertTrue(begin >= 0, name);
        int end = workflow.indexOf("\n      - ", begin + 1);
        return end < 0 ? workflow.substring(begin) : workflow.substring(begin, end);
    }

    private static void ordered(String text, String... markers) {
        int end = 0;
        for (String marker : markers) {
            int offset = text.indexOf(marker, end);
            assertTrue(offset >= end, marker);
            end = offset + marker.length();
        }
    }
}
