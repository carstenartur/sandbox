package org.sandbox.quality;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StaticReportsTest {
    private static final String CLEAN = "<Errors errors='0' missingClasses='0'/>";
    @TempDir Path root;

    @Test void testBytecodeAndDuplicateFindingsAreRetained() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path tests = classes("target/test-classes", StaticReportsTest.class);
        Path sourceRoot = root.resolve("src/test/java");
        Path sourcePackage = Files.createDirectories(sourceRoot.resolve("org/sandbox/quality"));
        Files.writeString(sourcePackage.resolve("StaticReportsTest.java"),
                "package org.sandbox.quality; class StaticReportsTest {}", StandardCharsets.UTF_8);
        Path report = report(main, tests, CLEAN, 2, bug(3) + bug(30), Finding.class, StaticReportsTest.class);
        Map<Finding, Integer> found = StaticReports.spotbugs(root, report, main, tests);
        assertEquals(1, found.size());
        assertEquals(2, found.values().iterator().next());
        assertEquals("src/test/java/org/sandbox/quality/StaticReportsTest.java", found.keySet().iterator().next().source());
    }

    @Test void analyzerFailureInsideAnOtherwiseValidReportFails() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path report = report(main, null, "<Errors errors='1' missingClasses='0'><Error>detector failed</Error></Errors>",
                0, "", Finding.class);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, root.resolve("absent")));
    }

    @Test void explicitCleanStatusIsRequired() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path absent = root.resolve("absent");
        for (String invalid : List.of("", "<Errors/>", "<Errors errors='0'/>", "<Errors missingClasses='0'/>", CLEAN + CLEAN)) {
            Path report = report(main, null, invalid, 0, "", Finding.class);
            assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, absent), invalid);
        }
    }

    @Test void aMissingTestOutputInTheAnalysisFails() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path tests = classes("target/test-classes", StaticReportsTest.class);
        Path report = report(main, null, CLEAN, 0, "", Finding.class);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, tests));
    }

    @Test void listedInputsWithPartialOrSubstitutedClassesFail() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path tests = classes("target/test-classes", StaticReportsTest.class);
        for (List<Class<?>> reported : List.<List<Class<?>>>of(List.of(Finding.class), List.of(StaticReportsTest.class),
                List.of(Finding.class, QualityGate.class), List.of(Finding.class, Finding.class))) {
            Path report = report(main, tests, CLEAN, 0, "", reported.toArray(Class<?>[]::new));
            assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, tests), reported.toString());
        }
    }

    @Test void scanMustAccountForShadowedTestAndProductionClasses() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path tests = classes("target/test-classes", Finding.class);
        Path report = report(main, tests, CLEAN, 0, "", Finding.class);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, tests));
    }

    @Test void summaryCountMustAgreeWithClassStats() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path report = report(main, null, CLEAN, 0, "", Finding.class);
        Files.writeString(report, Files.readString(report, StandardCharsets.UTF_8)
                .replace("total_classes='1'", "total_classes='2'"), StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, root.resolve("absent")));
    }

    @Test void missingOrTruncatedReportsFailWhenClassesExist() throws IOException {
        Path main = classes("target/classes", Finding.class);
        Path report = root.resolve("missing.xml");
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, root.resolve("absent")));
        Files.writeString(report, "<BugCollection>", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, report, main, root.resolve("absent")));
        Path inconsistent = report(main, null, CLEAN, 1, "", Finding.class);
        assertThrows(IOException.class, () -> StaticReports.spotbugs(root, inconsistent, main, root.resolve("absent")));
    }

    @Test void sourceFreeModulesNeedNoInventedAnalysis() throws IOException {
        assertEquals(Map.of(), StaticReports.spotbugs(root, root.resolve("missing.xml"), root.resolve("classes"), root.resolve("tests")));
    }

    private Path classes(String relative, Class<?> binary) throws IOException {
        Path output = root.resolve(relative);
        Path pkg = Files.createDirectories(output.resolve(binary.getPackageName().replace('.', '/')));
        String filename = binary.getSimpleName() + ".class";
        try (var bytes = Objects.requireNonNull(binary.getResourceAsStream(filename))) {
            Files.copy(bytes, pkg.resolve(filename));
        }
        return output;
    }

    private Path report(Path main, Path tests, String errors, int count, String bugs, Class<?>... binaries) throws IOException {
        StringBuilder stats = new StringBuilder();
        for (Class<?> binary : binaries) {
            stats.append("<ClassStats class='").append(binary.getName()).append("'/>");
        }
        Path report = root.resolve("report.xml");
        Files.writeString(report, "<BugCollection version='4.10.5'><Project><Jar>" + main + "</Jar>"
                + (tests == null ? "" : "<Jar>" + tests + "</Jar>") + "<SrcDir>" + root.resolve("src/test/java")
                + "</SrcDir></Project>" + bugs + errors + "<FindBugsSummary total_classes='" + binaries.length
                + "' total_bugs='" + count + "'><PackageStats package='org.sandbox.quality'>" + stats
                + "</PackageStats></FindBugsSummary></BugCollection>", StandardCharsets.UTF_8);
        return report;
    }

    private static String bug(int line) {
        return "<BugInstance type='EI_EXPOSE_REP' priority='2' instanceHash='same-hash'>"
                + "<Class classname='org.sandbox.quality.StaticReportsTest' primary='true'/>"
                + "<Method classname='org.sandbox.quality.StaticReportsTest' name='get' signature='()Ljava/lang/Object;' primary='true'/>"
                + "<SourceLine sourcepath='org/sandbox/quality/StaticReportsTest.java' start='" + line + "' primary='true'/></BugInstance>";
    }
}
