package org.sandbox.quality;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CompilerReportsTest {
    private final Path root;
    private final Path module;
    private final Path target;

    CompilerReportsTest(@TempDir Path root) {
        this.root = root;
        this.module = root.resolve("module");
        this.target = module.resolve("target");
    }

    @Test void tracksBothJavacExecutionsAndDuplicateOccurrences() throws IOException {
        Path first = source("src/main/java/a/Dirty.java", javaSource("a", "first", 2));
        Path other = source("src/test/java/b/Dirty.java", javaSource("b", "second", 1));
        javac(first, "main");
        javac(other, "test");
        var findings = read(false);
        assertEquals(6, findings.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(Set.of("module/src/main/java/a/Dirty.java", "module/src/test/java/b/Dirty.java"),
                findings.keySet().stream().map(Finding::source).collect(Collectors.toSet()));
        assertEquals(2, findings.values().stream().filter(n -> n == 2).count());
        Files.writeString(first, "\n\n" + Files.readString(first));
        javac(first, "main");
        assertEquals(findings, read(false));
        Files.writeString(first, javaSource("a", "differentMember", 2));
        javac(first, "main");
        assertNotEquals(findings, read(false));
    }

    @Test void requiresWholeJavacReportsEvenWhenClean() throws IOException {
        javac(source("src/test/java/T.java", "class T {}"), "test");
        assertTrue(read(false).isEmpty());
        Path report = target.resolve("quality-javac-test.log");
        Files.writeString(report, "");
        assertThrows(IOException.class, () -> read(false));
        Files.delete(report);
        assertThrows(IOException.class, () -> read(false));
    }

    @Test void rejectsMissingWarningSummary() throws IOException {
        javac(source("src/main/java/a/Dirty.java", javaSource("a", "f", 1)), "main");
        Path report = target.resolve("quality-javac-main.log");
        Files.writeString(report, Files.readString(report).replace("2 warnings", ""));
        assertThrows(IOException.class, () -> read(false));
    }

    @Test void externalCompilerPathsDoNotChangeFindingIdentity() throws IOException {
        Path input = source("src/main/java/Clean.java", "class Clean {}");
        Path classes = Files.createDirectories(target.resolve("classes"));
        Path report = target.resolve("quality-javac-main.log");
        String repository = System.getProperty("maven.repo.local",
                Path.of(System.getProperty("user.home"), ".m2", "repository").toString());
        String javaHome = System.getProperty("java.home");
        String dependency = Path.of(repository, "org", "example", "quality-missing", "1.0", "quality-missing-1.0.jar").toString();
        String jdkEntry = Path.of(javaHome, "lib", "quality-missing.jar").toString();
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-verbose", "-Xlint:all",
                "-Xstdout", report.toString(), "-classpath", dependency + java.io.File.pathSeparator + jdkEntry,
                "-d", classes.toString(), input.toString()));
        Map<Finding, Integer> findings = read(false);
        assertEquals(2, findings.size());
        String identities = findings.keySet().stream().map(Finding::identity).collect(Collectors.joining("\n"));
        assertTrue(identities.contains("<maven-repository>/org/example/quality-missing/1.0/quality-missing-1.0.jar"));
        assertTrue(identities.contains("<java-home>/lib/quality-missing.jar"));
        assertFalse(identities.contains(repository));
        assertFalse(identities.contains(javaHome));

        String original = Files.readString(report);
        Files.writeString(report, original.replace(dependency, dependency.replace('/', '\\'))
                .replace(jdkEntry, jdkEntry.replace('/', '\\')));
        assertEquals(findings, read(false));

        Files.writeString(report, original.replace("quality-missing-1.0.jar", "quality-missing-2.0.jar"));
        assertNotEquals(findings, read(false));
    }

    @Test void requiresReportWhenConfiguredTestSourcesWereNeverCompiled() throws IOException {
        source("src/tests/Only.java", "package tests; class Only {}");
        assertThrows(IOException.class, () -> CompilerReports.read(root, module, target, target.resolve("classes"),
                target.resolve("test-classes"), false, module.resolve("src/main/java"), module.resolve("src")));
    }

    @Test void readsBundledTestSourcesAndChecksEachEcjSummary() throws IOException {
        String content = "package tests;\nimport java.util.ArrayList;\nclass DirtyTest { void run() { new ArrayList().add(1); } }\n";
        Path one = source("src/tests/DirtyTest.java", content);
        Path two = source("test-src/tests/DirtyTest.java", content);
        String report;
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/ecj-warnings.xml"))) {
            report = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        Path a = Files.createDirectories(target.resolve("quality-ecj-main")).resolve("@dot.xml");
        Path b = Files.createDirectories(target.resolve("quality-ecj-test")).resolve("test.xml");
        Files.writeString(a, report.replace("SOURCE_PATH", one.toString()));
        Files.writeString(b, report.replace("SOURCE_PATH", two.toString()));
        assertEquals(4, read(true).size());
        String original = Files.readString(b);
        Files.writeString(b, original.replaceFirst("problems=\"2\"", "problems=\"3\""));
        assertThrows(IOException.class, () -> read(true));
        Files.writeString(b, original.replace("warnings=\"2\"", "warnings=\"3\""));
        assertThrows(IOException.class, () -> read(true));
        Files.writeString(b, "<compiler><sources/>");
        assertThrows(IOException.class, () -> read(true));
        Files.delete(b);
        Files.createDirectories(target.resolve("test-classes"));
        Files.write(target.resolve("test-classes/DirtyTest.class"), new byte[0]);
        assertThrows(IOException.class, () -> read(true));
    }

    private static String javaSource(String pkg, String member, int occurrences) {
        return "package " + pkg + ";\nclass Dirty {\nvoid " + member + "() {\n"
                + "new java.util.ArrayList().add(1);\n".repeat(occurrences) + "}\n}";
    }

    private void javac(Path source, String scope) throws IOException {
        Path out = target.resolve("test".equals(scope) ? "test-classes" : "classes");
        Files.createDirectories(out);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-verbose", "-Xlint:all",
                "-Xstdout", target.resolve("quality-javac-" + scope + ".log").toString(),
                "-d", out.toString(), source.toString()));
    }

    private Path source(String relative, String text) throws IOException {
        Path file = module.resolve(relative);
        Files.createDirectories(Objects.requireNonNull(file.getParent()));
        return Files.writeString(file, text);
    }

    private Map<Finding, Integer> read(boolean eclipse) throws IOException {
        return CompilerReports.read(root, module, target, target.resolve("classes"),
                target.resolve("test-classes"), eclipse);
    }
}
