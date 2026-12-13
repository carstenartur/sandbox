package org.sandbox.oomph.probe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** One native P2 restart may interrupt MANUAL; it never constitutes a successful setup. */
public final class PublicP2Restart {
    public static final int MAX_ADDITIONAL_RESTARTS = 1;
    private static final String REQUEST = "manual-p2-restart.txt";
    private static final String RESUMED = "manual-p2-restart-resumed.txt";

    private PublicP2Restart() {}

    public static boolean isRequired(String transcript) {
        return isManual(transcript)
                && transcript.lines().anyMatch(line -> line.startsWith("Performing P2 Director ("))
                && transcript.lines().anyMatch("A restart is needed for the following reasons:"::equals)
                && transcript.stripTrailing().endsWith("Press Finish to restart now or Cancel to restart later.");
    }

    /** Validate the trigger and import on a completed native progress page. */
    public static void requireCompletedManual(String transcript) {
        require(isManual(transcript), "Missing MANUAL trigger: " + transcript);
        require(transcript.contains("Sandbox Maven projects"), "Missing manual task: " + transcript);
    }

    private static boolean isManual(String transcript) {
        return transcript.lines().anyMatch("Executing manual tasks"::equals);
    }

    public static void request(Path evidence, String phase, String commit, Path launcher, Path workspace,
            String transcript) throws IOException {
        require("restart".equals(phase), "Only the MANUAL restart phase may request a P2 restart");
        require(isRequired(transcript), "No explicit completed P2 restart request in the native dialog");
        Path request = evidence.resolve(REQUEST);
        require(!Files.exists(request), "The maximum of " + MAX_ADDITIONAL_RESTARTS + " additional P2 restart was reached");
        Files.writeString(request, identity(commit, launcher, workspace) + transcript,
                StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    public static boolean resume(Path evidence, String phase, String commit, Path launcher, Path workspace)
            throws IOException {
        Path request = evidence.resolve(REQUEST);
        if (!Files.exists(request)) return false;
        require("restart".equals(phase), "A P2 restart cannot resume another acceptance phase");
        String identity = identity(commit, launcher, workspace);
        String receipt = Files.readString(request, StandardCharsets.UTF_8);
        require(receipt.startsWith(identity) && isRequired(receipt.substring(identity.length())),
                "The native P2 restart request does not belong to this commit, launcher and workspace");
        Path resumed = evidence.resolve(RESUMED);
        require(!Files.exists(resumed), "The maximum of " + MAX_ADDITIONAL_RESTARTS + " additional P2 restart was reached");
        Files.writeString(resumed, identity, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        return true;
    }

    private static String identity(String commit, Path launcher, Path workspace) {
        return "commit=" + commit + "\nlauncher=" + launcher.toUri().toASCIIString()
                + "\nworkspace=" + workspace.toUri().toASCIIString() + "\n";
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
