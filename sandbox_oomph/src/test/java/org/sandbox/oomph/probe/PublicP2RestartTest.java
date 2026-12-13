package org.sandbox.oomph.probe;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PublicP2RestartTest {
    private static final String COMMIT = "fad38a6a84bbcc481cff9c22c28f45377a948253";
    private static final String TRANSCRIPT = "Executing manual tasks\n"
            + "Performing P2 Director (Eclipse IDE for Java Developers (2026-12))\n"
            + "A restart is needed for the following reasons:\n  - New software has been installed.\n"
            + "Press Finish to restart now or Cancel to restart later.\n";
    @TempDir Path evidence;

    @Test
    void acceptsTheActualManualTriggerWithTheRequiredMavenImport() {
        assertDoesNotThrow(() -> PublicP2Restart.requireCompletedManual(
                "Opening Git clone\nExecuting manual tasks\nPerforming Sandbox Maven projects\n"));
    }

    @Test
    void completedStartupWithTheSameMavenImportCannotStandInForManualResume() {
        assertThrows(IllegalStateException.class, () -> PublicP2Restart.requireCompletedManual(
                "Executing startup tasks\nPerforming Sandbox Maven projects\n"));
    }

    @Test
    void manualCompletionStillRequiresTheMavenImport() {
        assertThrows(IllegalStateException.class, () -> PublicP2Restart.requireCompletedManual(
                "Executing manual tasks\nAll tasks completed\n"));
    }

    @Test
    void startupP2RestartCannotCreateAManualResumeReceipt() {
        String startup = TRANSCRIPT.replace("Executing manual tasks",
                "Executing startup tasks\nPerforming Sandbox Maven projects");
        assertFalse(PublicP2Restart.isRequired(startup));
        assertThrows(IllegalStateException.class, () -> request("restart", startup));
        assertThrows(IllegalStateException.class, () -> PublicP2Restart.requireCompletedManual(startup));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart.txt")));
    }

    @Test
    void noRequestKeepsTheNormalStartupAndManualFlow() throws Exception {
        assertFalse(resume("restart", COMMIT, launcher(), workspace()));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart-resumed.txt")));
    }

    @Test
    void preservesTheNativeRequestAndAllowsExactlyOneMatchingResume() throws Exception {
        String transcript = TRANSCRIPT.replace("New software", "Neue Software – geprüft");
        request("restart", transcript);
        Path receipt = evidence.resolve("manual-p2-restart.txt");
        String before = Files.readString(receipt, StandardCharsets.UTF_8);
        assertTrue(before.endsWith(transcript));
        assertTrue(before.contains(launcher().toUri().toASCIIString()));
        assertTrue(resume("restart", COMMIT, launcher(), workspace()));
        assertThrows(IllegalStateException.class, () -> resume("restart", COMMIT, launcher(), workspace()));
        assertThrows(IllegalStateException.class, () -> request("restart", TRANSCRIPT));
        assertEquals(before, Files.readString(receipt, StandardCharsets.UTF_8));
        assertFalse(Files.exists(evidence.resolve("restart.ok")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Executing manual tasks", "Performing P2 Director (", "A restart is needed for the following reasons:",
            "Press Finish to restart now or Cancel to restart later."})
    void rejectsIncompleteOrNonP2DialogEvidence(String missing) {
        String incomplete = TRANSCRIPT.replace(missing, "");
        assertFalse(PublicP2Restart.isRequired(incomplete));
        assertThrows(IllegalStateException.class, () -> request("restart", incomplete));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart.txt")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fresh", "other"})
    void onlyTheManualPhaseCanRequestAndResume(String phase) throws Exception {
        assertThrows(IllegalStateException.class, () -> request(phase, TRANSCRIPT));
        request("restart", TRANSCRIPT);
        assertThrows(IllegalStateException.class, () -> resume(phase, COMMIT, launcher(), workspace()));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart-resumed.txt")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"commit", "launcher", "workspace"})
    void rejectsARequestFromAnotherNativeInstallationOrRevision(String changed) throws Exception {
        request("restart", TRANSCRIPT);
        assertThrows(IllegalStateException.class, () -> resume("restart", changed.equals("commit") ? "other" : COMMIT,
                changed.equals("launcher") ? evidence.resolve("other IDE") : launcher(),
                changed.equals("workspace") ? evidence.resolve("other workspace") : workspace()));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart-resumed.txt")));
        assertTrue(resume("restart", COMMIT, launcher(), workspace()));
    }

    @Test
    void aTruncatedRequestCannotSkipStartup() throws Exception {
        request("restart", TRANSCRIPT);
        Path receipt = evidence.resolve("manual-p2-restart.txt");
        Files.writeString(receipt,
				Files.readString(receipt).replace("A restart is needed for the following reasons:", ""),
				StandardCharsets.UTF_8);
        assertThrows(IllegalStateException.class, () -> resume("restart", COMMIT, launcher(), workspace()));
        assertFalse(Files.exists(evidence.resolve("manual-p2-restart-resumed.txt")));
    }

    @Test
    void helperCompilesWithOnlyTheJava25RuntimeAndStrictWarnings() {
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "25", "-Xlint:all", "-Werror", "-classpath", evidence.toString(),
                "-d", evidence.toString(), "src/test/java/org/sandbox/oomph/probe/PublicP2Restart.java"));
    }

    private Path launcher() { return evidence.resolve("Eclipse IDE ä/eclipse"); }
    private Path workspace() { return evidence.resolve("Arbeitsbereich λ"); }
    private void request(String phase, String transcript) throws Exception {
        PublicP2Restart.request(evidence, phase, COMMIT, launcher(), workspace(), transcript);
    }
    private boolean resume(String phase, String commit, Path launcher, Path workspace) throws Exception {
        return PublicP2Restart.resume(evidence, phase, commit, launcher, workspace);
    }
}
