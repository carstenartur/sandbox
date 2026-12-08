/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.qa.cleanup;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.eclipse.jgit.api.Git;
import org.sandbox.jdt.triggerpattern.test.policy.NativeTestInventory;
import com.google.gson.Gson;

class BouncyCastleQualificationTest {
    @Test
    void nativeModelKeepsReleaseAndExactSelectedFilesAndRejectsMissingInputs(@TempDir Path checkout) throws Exception {
        Path root = Files.createDirectories(checkout.resolve("src"));
        Path source = Files.writeString(root.resolve("Kept.java"), "class Kept {}\n");
        Files.writeString(root.resolve("NotSelected.java"), "deliberately invalid historical source\n");
        var view = new BouncyCastleModel.View("bc-core-main", ":core:compileJava", "1.8", "1.8", 8,
                "UTF-8", System.getProperty("java.home"), List.of(root.toString()), List.of(source.toString()),
                List.of(), List.of(), List.of(), checkout.resolve("classes").toString());
        var model = new BouncyCastleModel(List.of(view), List.of(new BouncyCastleModel.Empty("bc-core-java9", ":core:compileJava9Java")));
        Path json = Files.writeString(checkout.resolve("model.json"), new Gson().toJson(model));
        assertEquals(model, BouncyCastleModel.read(checkout, json));
        Files.delete(source);
        assertThrows(AssertionError.class, () -> BouncyCastleModel.read(checkout, json), "Missing selected source must fail, never disappear from the corpus");
    }

    @Test
    void identicalDeltaReuseDistinguishesPathsBytesAndDeletion() throws Exception {
        Path first = Path.of("core/src/main/java/First.java"), second = Path.of("core/src/main/java/Second.java");
        var bytes = Map.of(first, new byte[0]);
        var deletion = new TreeMap<Path, byte[]>();
        deletion.put(first, null);
        assertAll(() -> assertNotEquals(NativeBouncyCastle.deltaDigest(bytes), NativeBouncyCastle.deltaDigest(deletion)),
                () -> assertNotEquals(NativeBouncyCastle.deltaDigest(bytes), NativeBouncyCastle.deltaDigest(Map.of(second, new byte[0]))),
                () -> assertNotEquals(NativeBouncyCastle.deltaDigest(bytes), NativeBouncyCastle.deltaDigest(Map.of(first, new byte[] {1}))));
    }

    @Test
    void nativeTaskReceiptRejectsSkippedCompilationEvenWhenTestsCouldPass(@TempDir Path directory) throws Exception {
        var view = new BouncyCastleModel.View("bc-core-main", ":core:compileJava", "1.8", "1.8", 8,
                "UTF-8", System.getProperty("java.home"), List.of(), List.of(), List.of(), List.of(), List.of(), "classes");
        var model = new BouncyCastleModel(List.of(view), List.of(new BouncyCastleModel.Empty("bc-core-java9", ":core:compileJava9Java")));
        String successful = """
                [
                  {"task":":core:compileJava","kind":"compile","didWork":true,"noSource":false,"skipped":false,"upToDate":false,"failure":null},
                  {"task":":core:compileJava9Java","kind":"compile","didWork":false,"noSource":true,"skipped":true,"upToDate":false,"failure":null},
                  {"task":":core:jar","kind":"jar","didWork":true,"noSource":false,"skipped":false,"upToDate":false,"failure":null}
                ]
                """;
        Path receipt = Files.writeString(directory.resolve("tasks.json"), successful);
        NativeBouncyCastle.assertNativeCompilerTasks(receipt, model, Set.of(":core:jar"));
        Files.writeString(receipt, successful.replaceFirst("\"didWork\":true", "\"didWork\":false"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNativeCompilerTasks(receipt, model, Set.of(":core:jar")));
        Files.writeString(receipt, successful.replaceFirst("\"noSource\":false", "\"noSource\":true"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNativeCompilerTasks(receipt, model, Set.of(":core:jar")));
        Files.writeString(receipt, successful.replaceFirst("\"failure\":null", "\"failure\":\"contradictory task failure\""));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNativeCompilerTasks(receipt, model, Set.of(":core:jar")));
    }

    @Test
    void vectorIdentityDetectsModifiedAndAdditionalFiles(@TempDir Path vectors) throws Exception {
        Path original = Files.writeString(vectors.resolve("original.rsp"), "fixed vectors\n");
        var identity = NativeBouncyCastle.vectorFingerprints(vectors);
        Files.writeString(original, "modified vectors\n");
        assertNotEquals(identity, NativeBouncyCastle.vectorFingerprints(vectors));
        Files.writeString(original, "fixed vectors\n");
        Files.writeString(vectors.resolve("untracked.rsp"), "additional vectors\n");
        assertNotEquals(identity, NativeBouncyCastle.vectorFingerprints(vectors), "Untracked vector additions must not escape the gate");
    }

    @Test
    void verifiedVectorExportPreservesAllBytesAfterClosingItsPrivateGitStore(@TempDir Path temporary) throws Exception {
        Path remote = Files.createDirectory(temporary.resolve("remote"));
        byte[] binary = {0, 13, 10, (byte) 255};
        Path nested = Files.createDirectories(remote.resolve("nested vectors"));
        Files.write(nested.resolve("binary.rsp"), binary);
        Files.writeString(remote.resolve(".vector-config"), "exact\r\n");
        try (var repository = Git.init().setInitialBranch("main").setDirectory(remote.toFile()).call()) {
            repository.add().addFilepattern(".").call();
            String commit = repository.commit().setMessage("Pinned vectors").setAuthor("Fixture", "fixture@example.invalid")
                    .setCommitter("Fixture", "fixture@example.invalid").call().name();
            var original = NativeBouncyCastle.vectorFingerprints(remote);
            Path output = Files.createDirectory(temporary.resolve("output"));
            try (var data = NativeBouncyCastle.exportVectors(output, remote.toUri(), "refs/heads/main", commit, 2, 11)) {
                assertEquals(commit, data.headCommit());
                assertEquals(original, NativeBouncyCastle.vectorFingerprints(data.directory()));
                assertArrayEquals(binary, Files.readAllBytes(data.directory().resolve("nested vectors/binary.rsp")));
                assertFalse(Files.exists(data.directory().resolve(".git")));
                assertFalse(Files.exists(output.resolve("bc-test-data-git")), "Closed private Git storage must be released");
                assertThrows(AssertionError.class, () -> NativeBouncyCastle.exportVectors(output, remote.toUri(),
                        "refs/heads/main", commit, 2, 11), "An existing vector tree must never be overwritten or deleted");
                assertEquals(original, NativeBouncyCastle.vectorFingerprints(data.directory()));
            }
            assertFalse(Files.exists(output.resolve("bc-test-data")));
            assertTrue(Files.isRegularFile(output.resolve("test-data-identity.txt")));
            assertTrue(Files.isRegularFile(output.resolve("test-data-sha256.tsv")));
            assertEquals(original, NativeBouncyCastle.vectorFingerprints(remote), "The source repository must remain untouched");
        }
    }

    @Test
    void nativeWarningsAndMissingTestsCannotHideBehindAnExitZero(@TempDir Path directory) throws Exception {
        Path before = Files.createDirectories(directory.resolve("before"));
        Path after = Files.createDirectories(directory.resolve("after"));
        String report = "<testsuite name='suite'><testcase classname='Original' name='mustRun'/></testsuite>";
        Files.writeString(before.resolve("TEST-suite.xml"), report);
        Path actual = Files.writeString(after.resolve("TEST-suite.xml"), report);
        NativeTestInventory.compare(before, after, directory.resolve("comparison.json"));
        Files.writeString(actual, report.replace("mustRun", "differentTest"));
        assertThrows(AssertionError.class, () -> NativeTestInventory.compare(before, after, directory.resolve("missing.json")));
        String skipped = report.replace("name='mustRun'/>", "name='mustRun'><skipped/></testcase>");
        Files.writeString(before.resolve("TEST-suite.xml"), skipped);
        Files.writeString(actual, skipped);
        assertThrows(AssertionError.class, () -> NativeTestInventory.compare(before, after, directory.resolve("skipped.json")),
                "An entirely skipped native task is not an executed behavioral check");
        String originalWarning = compilerLog(":core:compileJava", "/input/Type.java:5: warning: known diagnostic\n");
        Path originalLog = Files.writeString(directory.resolve("before.log"), originalWarning);
        Path changedLog = Files.writeString(directory.resolve("after.log"), originalWarning.replace(":5:", ":7:"));
        NativeBouncyCastle.assertNoNewWarnings(originalLog, changedLog, Path.of("/input"));
        Files.writeString(changedLog, originalWarning.replace("known diagnostic", "introduced diagnostic"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(originalLog, changedLog, Path.of("/input")));
    }

    @Test
    void warningsCannotMoveBetweenNativeCompilationContextsOrDisappear(@TempDir Path directory) throws Exception {
        String warning = "/input/Type.java:5: warning: known diagnostic\n";
        Path before = Files.writeString(directory.resolve("before.log"), compilerLog(":core:compileJava", warning));
        Path after = Files.writeString(directory.resolve("after.log"), compilerLog(":core:compileTestJava", warning));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, Path.of("/input")),
                "The same file compiled in another context needs its own diagnostic baseline");
        Files.writeString(after, compilerLog(":core:compileJava", warning + "warning: newly introduced option warning\n"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, Path.of("/input")));
        Files.writeString(after, compilerLog(":core:compileJava", "only showing the first 100 warnings, of 300 total\n"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, Path.of("/input")));
        Files.writeString(after, warning);
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, Path.of("/input")),
                "Unattributed diagnostics cannot be accepted as a complete inventory");
    }

    @Test
    void auxiliaryClassWarningsPreserveBothRelativeSourcePathsAcrossCheckouts(@TempDir Path directory) throws Exception {
        Path first = Files.createDirectory(directory.resolve("matrix"));
        Path second = Files.createDirectory(directory.resolve("native"));
        String task = ":mls:compileJava";
        String message = ":5: warning: [auxiliaryclass] auxiliary class Helper in ";
        String beforeWarning = first.resolve("Access.java") + message + first.resolve("Owner.java")
                + " should not be accessed from outside its own source file\n";
        String afterWarning = second.resolve("Access.java") + message + second.resolve("Owner.java")
                + " should not be accessed from outside its own source file\n";
        Path before = Files.writeString(directory.resolve("before.log"), compilerLog(task, beforeWarning));
        Path after = Files.writeString(directory.resolve("after.log"), compilerLog(task, afterWarning));
        NativeBouncyCastle.assertNoNewWarnings(before, after, first, second);
        Files.writeString(after, compilerLog(task, afterWarning.replace("Owner.java", "DifferentOwner.java")));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, first, second));
        Files.writeString(after, compilerLog(task, afterWarning + afterWarning));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, first, second));
        Files.writeString(after, compilerLog(task, afterWarning.replace(second.resolve("Owner.java").toString(),
                directory.resolve("native-other").resolve("Owner.java").toString())));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, first, second));
    }

    private static String compilerLog(String task, String diagnostics) {
        return "SANDBOX_JAVAC_BEGIN\t" + task + "\n" + diagnostics + "SANDBOX_JAVAC_END\t" + task + "\n";
    }

    @Test
    void nativePackagingWarningsRetainTheirSeparateTaskContext(@TempDir Path directory) throws Exception {
        String packaging = "> Task :util:jar\nwarning: Unused Import-Package instructions: [javax.*]\n";
        Path before = Files.writeString(directory.resolve("before.log"), packaging);
        Path after = Files.writeString(directory.resolve("after.log"), packaging);
        NativeBouncyCastle.assertNoNewWarnings(before, after, directory);
        Files.writeString(after, packaging.replace(":util:jar", ":pkix:jar"));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, directory));
        Files.writeString(after, "> Task :util:compileJava\nwarning: unframed compiler diagnostic\n");
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, directory));
    }

    @Test
    void nativeCompilerDiagnosticsStayReadableUnderAnInheritedForeignLocale(@TempDir Path directory) throws Exception {
        Path source = Files.writeString(directory.resolve("LocaleProbe.java"), "class LocaleProbe { java.util.List values; }\n");
        Path log = directory.resolve("javac.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "javac").toString(),
                "-Xlint:all", "-d", directory.toString(), source.toString()).redirectErrorStream(true).redirectOutput(log.toFile());
        process.environment().put("JAVA_TOOL_OPTIONS", "-Duser.language=ja -Duser.country=JP");
        NativeBouncyCastle.configureDiagnosticLocale(process.environment());
        Process compiler = process.start();
        try {
            assertTrue(compiler.waitFor(1, java.util.concurrent.TimeUnit.MINUTES), "Compiler locale probe timed out");
            assertEquals(0, compiler.exitValue());
        } finally { if (compiler.isAlive()) compiler.destroyForcibly(); }
        String diagnostics = Files.readString(log);
        assertTrue(diagnostics.contains("warning: [rawtypes]"), diagnostics);
        Path before = Files.writeString(directory.resolve("before.log"), compilerLog(":core:compileJava", ""));
        Path after = Files.writeString(directory.resolve("after.log"), compilerLog(":core:compileJava", diagnostics));
        assertThrows(AssertionError.class, () -> NativeBouncyCastle.assertNoNewWarnings(before, after, directory));
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.cleanup.bcPrepareCheckout", matches = ".+")
    void actualNativePreparationPreservesThePinnedInputs(@TempDir Path temporary) throws Exception {
        Path checkout = Path.of(System.getProperty("sandbox.cleanup.bcPrepareCheckout")).toRealPath();
        try (var git = org.eclipse.jgit.api.Git.open(checkout.toFile())) {
            assertEquals(NativeBouncyCastle.COMMIT, git.getRepository().resolve("HEAD").name());
            assertTrue(git.status().call().isClean(), "Native preparation requires an untouched pinned checkout");
        }
        Path output = Files.createDirectories(Path.of(System.getProperty("sandbox.cleanup.output", temporary.toString())));
        Path fixtures = Path.of(System.getProperty("sandbox.cleanup.repo")).resolve("qa/upstream-cleanups/src/testFixtures");
        var nativeBuild = new NativeBouncyCastle(checkout, output, fixtures);
        nativeBuild.prepare();
        nativeBuild.assertPreparedInputs();
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.cleanup.bcModel", matches = ".+")
    void actualNativeModelHasNoJdtBaselineErrors(@TempDir Path temporary) throws Exception {
        runJdtModel(temporary, "sandbox.cleanup.bcModel", "bc-baseline", 45);
    }

    @Test
    @EnabledIfSystemProperty(named = "sandbox.cleanup.bcApplyModel", matches = ".+")
    void actualNativeModelRunsTheCleanupMatrix(@TempDir Path temporary) throws Exception {
        runJdtModel(temporary, "sandbox.cleanup.bcApplyModel", "bc", 330);
    }

    private static void runJdtModel(Path temporary, String modelProperty, String family, long minutes) throws Exception {
        Path output = Files.createDirectories(Path.of(System.getProperty("sandbox.cleanup.output", temporary.toString())));
        Files.writeString(output.resolve("diagnostic-only.txt"),
                "This diagnostic checkpoint does not verify product source identity or execute the native test suites.\n");
        Path model = Path.of(System.getProperty(modelProperty)).toRealPath();
        Path checkout = Path.of(System.getProperty("sandbox.cleanup.bcCheckout")).toRealPath();
        BouncyCastleModel.read(checkout, model);
        Files.copy(model, output.resolve("bc-model.json"));
        Path runtime = output.resolve("runtime");
        UpstreamCleanupTest.copyTree(Path.of(System.getProperty("sandbox.cleanup.product")).toRealPath(), runtime);
        UpstreamCleanupTest.compileHelper(runtime, output);
        Path fixtures = Path.of(System.getProperty("sandbox.cleanup.repo")).resolve("qa/upstream-cleanups/src/testFixtures");
        assertEquals(0, UpstreamCleanupTest.launch(runtime, output, checkout, fixtures.resolve("profiles"),
                output.resolve("corpus"), family, minutes), "Native model diagnostics failed: " + output);
    }
}
