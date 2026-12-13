/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.triggerpattern.test.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Execute the real report gate against complete and incomplete native evidence. */
@SuppressWarnings("nls")
class PatchedJdtUiTestReportsTest {
    private static final String IMPORTS = "org.eclipse.jdt.ui.tests.core.ImportOrganizeTest25";
    private static final List<String> CLASSES = List.of(IMPORTS,
            "org.eclipse.jdt.ui.tests.quickfix.CoordinatedCleanUpPreviewTest",
            "org.eclipse.jdt.ui.tests.quickfix.MultiFileCleanUpScopeExpansionTest");
    private static final List<String> MODULE_TESTS = List.of(
            "testGeneratedModuleChangeJoinsSourceOnlyPreviewAndUndoesEveryFile",
            "testSharedDescriptorConnectsCandidatesAndContributorsButNotIndependentImports",
            "testExistingModuleEditsAndUnchangedSourceRemainCoordinated");
    @TempDir static Path verifierClasses;
    @TempDir Path reports;

    @BeforeAll
    static void compileActualVerifier() throws Exception {
        String relative = ".github/scripts/VerifyPatchedJdtUiTestReports.java";
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve(relative))) root = root.getParent();
        assertTrue(root != null, "Cannot locate the actual native report verifier");
        Path output = verifierClasses.resolve("compile.log");
        assertEquals(0, execute(List.of(tool("javac"), "-J-Xmx128m", "-d", verifierClasses.toString(),
                root.resolve(relative).toString()), output), Files.readString(output, StandardCharsets.UTF_8));
    }

    @BeforeEach
    void createCompleteReports() throws Exception {
        for (String className : CLASSES) {
            write(className, className.equals(IMPORTS) ? MODULE_TESTS : List.of("nativeRegression"), "");
        }
    }

    @Test
    void acceptsAllThreeClassesAndEveryModuleRegression() throws Exception {
        verify(true, "Verified 5 native tests in all three required classes");
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void rejectsAnyMissingClass(int index) throws Exception {
        Files.delete(report(CLASSES.get(index)));
        verify(false, "Missing native test report");
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void rejectsAnyMissingModuleRegression(int index) throws Exception {
        List<String> methods = new ArrayList<>(MODULE_TESTS);
        methods.remove(index);
        write(IMPORTS, methods, "");
        verify(false, "Required module regression did not execute");
    }

    @ParameterizedTest
    @ValueSource(strings = { "failure", "error", "skipped" })
    void rejectsFailedOrSkippedCasesEvenWithMisleadingSuiteCounts(String outcome) throws Exception {
        write(IMPORTS, MODULE_TESTS, "<" + outcome + "/>");
        verify(false, "testcase with " + outcome);
    }

    @Test
    void rejectsZeroTestsAndInconsistentCounts() throws Exception {
        write(CLASSES.get(1), List.of(), "");
        verify(false, "Missing or inconsistent test cases");
        write(CLASSES.get(1), List.of("nativeRegression"), "");
        Path report = report(CLASSES.get(1));
        Files.writeString(report, Files.readString(report).replace("tests=\"1\"", "tests=\"2\""),
				StandardCharsets.UTF_8);
        verify(false, "Missing or inconsistent test cases");
    }

    @Test
    void rejectsForeignCasesAndExternalEntities() throws Exception {
        Path report = report(IMPORTS);
        Files.writeString(report,
				Files.readString(report).replace("classname=\"" + IMPORTS, "classname=\"unexpected.Test"),
				StandardCharsets.UTF_8);
        verify(false, "Unexpected testcase class");
        Files.writeString(report, ("<!DOCTYPE testsuite [<!ENTITY xxe SYSTEM 'file:///unreadable'>]>"
				+ "<testsuite name='" + IMPORTS + "'>&xxe;</testsuite>"), StandardCharsets.UTF_8);
        verify(false, "DOCTYPE is disallowed");
    }

    private void write(String className, List<String> methods, String outcome) throws Exception {
        StringBuilder xml = new StringBuilder("<testsuite name=\"").append(className)
                .append("\" tests=\"").append(methods.size()).append("\" failures=\"0\" errors=\"0\" skipped=\"0\">");
        for (String method : methods) {
            xml.append("<testcase classname=\"").append(className).append("\" name=\"")
                    .append(method).append("\">").append(outcome).append("</testcase>");
        }
        Files.writeString(report(className), xml.append("</testsuite>").toString(), StandardCharsets.UTF_8);
    }

    private Path report(String className) {
        return reports.resolve("TEST-" + className + ".xml");
    }

    private void verify(boolean accepted, String diagnostic) throws Exception {
        Path log = reports.resolve("verification.log");
        int exit = execute(List.of(tool("java"), "-Xmx128m", "-cp", verifierClasses.toString(),
                "VerifyPatchedJdtUiTestReports", reports.toString()), log);
        String message = Files.readString(log, StandardCharsets.UTF_8);
        if (accepted) assertEquals(0, exit, message);
        else assertNotEquals(0, exit, message);
        assertTrue(message.contains(diagnostic), message);
    }

    private static String tool(String name) {
        Path executable = Path.of(System.getProperty("java.home"), "bin", name);
        return (Files.isRegularFile(executable) ? executable : executable.resolveSibling(name + ".exe")).toString();
    }

    private static int execute(List<String> command, Path output) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Native report verifier timed out");
            return process.exitValue();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
