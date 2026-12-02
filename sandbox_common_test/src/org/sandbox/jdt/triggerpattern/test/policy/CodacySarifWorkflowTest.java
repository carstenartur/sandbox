/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Executes the workflow's real SARIF handling on the same tools used in CI. */
class CodacySarifWorkflowTest {
    private static final String SUCCESSFUL_INVOCATION = "[{\"executionSuccessful\":true}]";

    @TempDir
    Path temporary;

    @Test
    void anEmptyRunSetFailsWhileTheOtherReportIsPreserved() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", "{\"version\":\"2.1.0\",\"runs\":[]}");
        Result result = runSplitStep();
        assertRejected(result, "checkstyle");
        assertTrue(Files.readString(temporary.resolve("outputs"), StandardCharsets.UTF_8).contains("spotbugs_run0=true"));
        assertFalse(JsonParser.parseString(Files.readString(splitFile("spotbugs", 0), StandardCharsets.UTF_8))
                .getAsJsonObject().has("$schema"));
    }

    @Test
    void malformedReportingOutputFailsWhileTheOtherReportIsPreserved() throws Exception {
        writeReport("spotbugs", "not-json");
        writeReport("checkstyle", report("checkstyle"));
        Result result = runSplitStep();
        assertRejected(result, "spotbugs");
        assertTrue(Files.isRegularFile(splitFile("checkstyle", 0)));
    }

    @Test
    void missingReportsFailWithoutInventingAnUpload() throws Exception {
        Result result = runSplitStep();
        assertRejected(result, "spotbugs");
        assertRejected(result, "checkstyle");
    }

    @ParameterizedTest
    @ValueSource(strings = { "\"BROKEN\"", "null", "[{}]", "[{\"message\":{}}]" })
    void invalidRunResultsFailWithoutUploadingTheReport(String results) throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", document(run("checkstyle", results, SUCCESSFUL_INVOCATION)));
        assertRejected(runSplitStep(), "checkstyle");
    }

    @Test
    void omittedResultsCannotMasqueradeAsAnEmptySuccessfulAnalysis() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", report("checkstyle").replace(",\"results\":[]", ""));
        assertRejected(runSplitStep(), "checkstyle");
    }

    @Test
    void concatenatedJsonDocumentsAreRejectedAsOneInvalidReport() throws Exception {
        String report = report("spotbugs");
        writeReport("spotbugs", report + "\n" + report);
        writeReport("checkstyle", report("checkstyle"));
        Result result = runSplitStep();
        assertRejected(result, "spotbugs");
        assertTrue(Files.isRegularFile(splitFile("checkstyle", 0)));
    }

    @Test
    void validSchemaReferenceAndResultsArePreserved() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        String resultMessage = "[{\"message\":{\"text\":\"Empty statement\"}}]";
        writeReport("checkstyle", document(run("checkstyle", resultMessage, SUCCESSFUL_INVOCATION))
                .replace("{\"version\"", "{\"$schema\":\"https://example.invalid/sarif.json\",\"version\""));
        Result result = runSplitStep();
        assertEquals(0, result.exitCode(), result.output());
        var split = JsonParser.parseString(Files.readString(splitFile("checkstyle", 0), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("https://example.invalid/sarif.json", split.get("$schema").getAsString());
        assertEquals("Empty statement", split.getAsJsonArray("runs").asList().getFirst().getAsJsonObject()
                .getAsJsonArray("results").asList().getFirst().getAsJsonObject().getAsJsonObject("message").get("text").getAsString());
    }

    @Test
    void explicitEmptyResultsFromBothSuccessfulAnalyzersPass() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", report("checkstyle"));
        Result result = runSplitStep();
        assertEquals(0, result.exitCode(), result.output());
        assertTrue(Files.isRegularFile(splitFile("spotbugs", 0)));
        assertTrue(Files.isRegularFile(splitFile("checkstyle", 0)));
    }

    @Test
    void allThreeSupportedRunsArePreserved() throws Exception {
        String run = run("spotbugs", "[]", SUCCESSFUL_INVOCATION);
        writeReport("spotbugs", document(run + "," + run + "," + run));
        writeReport("checkstyle", report("checkstyle"));
        Result result = runSplitStep();
        assertEquals(0, result.exitCode(), result.output());
        for (int index = 0; index < 3; index++) {
            var split = JsonParser.parseString(Files.readString(splitFile("spotbugs", index), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(1, split.getAsJsonArray("runs").size());
        }
    }

    @Test
    void anUnsupportedFourthRunRejectsTheWholeReportInsteadOfTruncatingIt() throws Exception {
        String run = run("spotbugs", "[]", SUCCESSFUL_INVOCATION);
        writeReport("spotbugs", document(run + "," + run + "," + run + "," + run));
        writeReport("checkstyle", report("checkstyle"));
        Result result = runSplitStep();
        assertRejected(result, "spotbugs");
        assertTrue(Files.isRegularFile(splitFile("checkstyle", 0)));
    }

    @Test
    void aPartialRunCannotHideBesideACompleteRun() throws Exception {
        String complete = run("spotbugs", "[]", SUCCESSFUL_INVOCATION);
        String partial = complete.replace(",\"results\":[]", "");
        writeReport("spotbugs", document(complete + "," + partial));
        writeReport("checkstyle", report("checkstyle"));
        assertRejected(runSplitStep(), "spotbugs");
    }

    @Test
    void aDifferentAnalyzerCannotSatisfyTheRequiredTool() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", report("spotbugs"));
        assertRejected(runSplitStep(), "checkstyle");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "[]", "[{}]", "[{\"executionSuccessful\":false}]",
            "[{\"executionSuccessful\":true},{\"executionSuccessful\":false}]",
            "[{\"executionSuccessful\":true,\"exitCode\":1}]",
            "[{\"executionSuccessful\":true,\"toolExecutionNotifications\":[{\"level\":\"error\",\"message\":{\"text\":\"Analysis failed\"}}]}]",
            "[{\"executionSuccessful\":true,\"toolConfigurationNotifications\":[{\"level\":\"error\",\"message\":{\"text\":\"Configuration failed\"}}]}]"
    })
    void failedOrIncompleteInvocationsRejectTheWholeReport(String invocations) throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", document(run("checkstyle", "[]", invocations)));
        assertRejected(runSplitStep(), "checkstyle");
    }

    @Test
    void omittedInvocationEvidenceFails() throws Exception {
        writeReport("spotbugs", report("spotbugs"));
        writeReport("checkstyle", report("checkstyle").replace(",\"invocations\":" + SUCCESSFUL_INVOCATION, ""));
        assertRejected(runSplitStep(), "checkstyle");
    }

    @Test
    void reportingFailuresAreCollectedBeforeTheFinalGateRejectsIncompletePublication() throws Exception {
        String workflow = Files.readString(repositoryRoot().resolve(".github/workflows/codacy.yml"), StandardCharsets.UTF_8);
        assertFalse(step(workflow, "Build and run Maven analysis").contains("continue-on-error: true"));
        String gate = step(workflow, "Enforce complete Codacy analysis and publication");
        assertTrue(gate.contains("always()"));
        assertTrue(gate.contains("::error::"));
        assertTrue(gate.contains("exit 1"));
        assertFalse(gate.contains("continue-on-error: true"));
        assertTrue(gate.contains("steps.split_sarif.outcome != 'success'"));
        assertTrue(step(workflow, "Split SARIF into single-run files").contains("continue-on-error: true"));
        for (String tool : new String[] { "SpotBugs", "Checkstyle" }) {
            String toolId = tool.toLowerCase(Locale.ROOT);
            assertTrue(gate.contains("steps.codacy_" + toolId + ".outcome != 'success'"));
            for (int index = 0; index < 3; index++) {
                String id = "upload_" + toolId + "_" + index;
                String upload = step(workflow, "Upload " + tool + " SARIF run " + index);
                assertTrue(upload.contains("id: " + id), upload);
                assertTrue(upload.contains("continue-on-error: true"), upload);
                assertTrue(gate.contains("steps." + id + ".outcome != 'success'"), gate);
                if (index > 0) assertTrue(gate.contains("steps.split_sarif.outputs." + toolId + "_run" + index + " == 'true'"), gate);
            }
        }
        String retain = step(workflow, "Retain original Codacy SARIF");
        assertTrue(retain.contains("if: always()"), retain);
        assertTrue(retain.contains("${{ runner.temp }}/results-spotbugs.sarif"), retain);
        assertTrue(retain.contains("${{ runner.temp }}/results-checkstyle.sarif"), retain);
    }

    private void assertRejected(Result result, String tool) {
        assertEquals(1, result.exitCode(), result.output());
        assertTrue(result.output().contains("::error::Codacy " + tool), result.output());
        assertFalse(Files.exists(splitFile(tool, 0)));
        assertFalse(Files.exists(splitFile(tool, 1)));
        assertFalse(Files.exists(splitFile(tool, 2)));
    }

    private void writeReport(String tool, String content) throws IOException {
        Files.writeString(temporary.resolve("results-" + tool + ".sarif"), content, StandardCharsets.UTF_8);
    }

    private Path splitFile(String tool, int index) {
        return temporary.resolve("sarif_split_" + tool + "/run-" + index + ".sarif");
    }

    private static String report(String tool) {
        return document(run(tool, "[]", SUCCESSFUL_INVOCATION));
    }

    private static String document(String runs) {
        return "{\"version\":\"2.1.0\",\"runs\":[" + runs + "]}";
    }

    private static String run(String tool, String results, String invocations) {
        String name = "spotbugs".equals(tool) ? "Spotbugs (reported by Codacy)" : "Checkstyle (reported by Codacy)";
        return "{\"tool\":{\"driver\":{\"name\":\"" + name + "\"}},\"results\":" + results
                + ",\"invocations\":" + invocations + "}";
    }

    private Result runSplitStep() throws Exception {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux"));
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/bash")) && Files.isExecutable(Path.of("/usr/bin/jq")));
        Path workflow = repositoryRoot().resolve(".github/workflows/codacy.yml");
        String content = Files.readString(workflow, StandardCharsets.UTF_8);
        String marker = "      - name: Split SARIF into single-run files\n";
        int start = content.indexOf(marker);
        assertTrue(start >= 0, "Missing SARIF split step");
        int command = content.indexOf("        run: |\n", start);
        int end = content.indexOf("\n      - name:", command);
        assertTrue(command > start && end > command, "Cannot locate SARIF split commands");
        String script = content.substring(command + "        run: |\n".length(), end)
                .replaceAll("(?m)^          ", "");
        ProcessBuilder process = new ProcessBuilder("/usr/bin/bash", "-c", script);
        process.redirectErrorStream(true);
        process.environment().put("RUNNER_TEMP", temporary.toString());
        process.environment().put("GITHUB_OUTPUT", temporary.resolve("outputs").toString());
        Process child = process.start();
        String output = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(child.waitFor(), output);
    }

    private static String step(String workflow, String name) {
        String marker = "      - name: " + name + "\n";
        int start = workflow.indexOf(marker);
        assertTrue(start >= 0, "Missing workflow step: " + name);
        int end = workflow.indexOf("\n      - name:", start + marker.length());
        return end < 0 ? workflow.substring(start) : workflow.substring(start, end);
    }

    private static Path repositoryRoot() throws IOException {
        for (Path path = Path.of("").toAbsolutePath(); path != null; path = path.getParent()) {
            if (Files.isRegularFile(path.resolve(".github/workflows/codacy.yml"))) return path;
        }
        throw new IOException("Cannot find the repository workflow");
    }

    private record Result(int exitCode, String output) { }
}
