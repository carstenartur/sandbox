package org.sandbox.quality;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.*;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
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

    @Test void ecjClasspathRestrictionsHavePortableIdentities() throws IOException, XMLStreamException {
        Path input = source("src/DependencyUse.java", "class DependencyUse {}");
        String repository = System.getProperty("maven.repo.local",
                Path.of(System.getProperty("user.home"), ".m2", "repository").toString());
        String javaHome = System.getProperty("java.home");
        String artifact = Path.of(repository, "p2", "osgi", "bundle", "org.example.bundle", "1.0", "org.example.bundle-1.0.jar").toString();
        String jdkEntry = Path.of(javaHome, "lib", "jdk.jar").toString();
        String checkoutEntry = module.resolve("lib/workspace.jar").toString();
        List<String> entries = List.of(artifact, jdkEntry, checkoutEntry);
        Path report = Files.createDirectories(target.resolve("quality-ecj-main")).resolve("@dot.xml");
        Files.writeString(report, ecjRestrictions(input, entries));
        Map<Finding, Integer> found = read(true);
        assertEquals(3, found.size());
        String identities = found.keySet().stream().map(Finding::identity).collect(Collectors.joining("\n"));
        assertTrue(identities.contains("<maven-repository>/p2/osgi/bundle/org.example.bundle/1.0/org.example.bundle-1.0.jar"));
        assertTrue(identities.contains("<java-home>/lib/jdk.jar"));
        assertTrue(identities.contains("classpath entry 'module/lib/workspace.jar'"));
        assertFalse(identities.contains(repository));
        assertFalse(identities.contains(javaHome));
        assertFalse(identities.contains(root.toString()));

        Files.writeString(report, ecjRestrictions(input, entries.stream().map(entry -> entry.replace('/', '\\')).toList()));
        assertEquals(found, read(true));
        Files.writeString(report, ecjRestrictions(input, List.of(
                artifact.replace("org.example.bundle-1.0.jar", "org.example.bundle-2.0.jar"), jdkEntry, checkoutEntry)));
        assertNotEquals(found, read(true));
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

    @Test void ecjInfosHaveSeparateLocalCountsAndRemainInTheInventory() throws IOException {
        Path info = source("src/InfoOnly.java", """
                class InfoOnly {
                    @SuppressWarnings("unused")
                    void run(Object input) {}
                }
                """);
        Path mixed = source("src/Mixed.java", """
                class Mixed {
                    @SuppressWarnings("unused")
                    void run(Object input) {}
                    @SuppressWarnings("unchecked")
                    void plain() {}
                }
                """);
        String original;
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/ecj-infos.xml"))) {
            original = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                    .replace("INFO_SOURCE_PATH", info.toString()).replace("MIXED_SOURCE_PATH", mixed.toString());
        }
        Path report = Files.createDirectories(target.resolve("quality-ecj-main")).resolve("@dot.xml");
        Files.writeString(report, original);
        Map<Finding, Integer> found = read(true);
        assertEquals(3, found.size());
        assertEquals(3, found.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(2, found.keySet().stream().filter(finding -> finding.identity().contains(" | INFO ")).count());
        assertEquals(1, found.keySet().stream().filter(finding -> finding.identity().contains(" | WARNING ")).count());
        assertEquals(Set.of("module/src/InfoOnly.java", "module/src/Mixed.java"),
                found.keySet().stream().map(Finding::source).collect(Collectors.toSet()));

        for (String corrupt : List.of(original.replaceFirst("infos=\"1\"", "infos=\"0\""),
                original.replaceFirst("problems=\"0\"", "problems=\"1\""),
                original.replace("infos=\"2\"", "infos=\"1\""),
                original.replace("problems=\"3\"", "problems=\"1\""),
                original.replaceFirst("(?s)<problem .*?</problem>", ""))) {
            Files.writeString(report, corrupt);
            assertThrows(IOException.class, () -> read(true));
        }
    }

    private static String ecjRestrictions(Path input, Collection<String> entries) throws XMLStreamException {
        StringWriter output = new StringWriter();
        var xml = XMLOutputFactory.newFactory().createXMLStreamWriter(output);
        String count = Integer.toString(entries.size());
        xml.writeStartElement("compiler");
        xml.writeStartElement("sources");
        xml.writeStartElement("source");
        xml.writeAttribute("path", input.toString());
        xml.writeStartElement("problems");
        xml.writeAttribute("errors", "0");
        xml.writeAttribute("infos", "0");
        xml.writeAttribute("problems", count);
        xml.writeAttribute("warnings", count);
        for (String entry : entries) {
            xml.writeStartElement("problem");
            xml.writeAttribute("severity", "WARNING");
            xml.writeAttribute("id", "DiscouragedReference");
            xml.writeAttribute("line", "1");
            xml.writeAttribute("charStart", "0");
            xml.writeEmptyElement("message");
            xml.writeAttribute("value", "Discouraged access: The type 'Example' is not API (restriction on classpath entry '" + entry + "')");
            xml.writeEndElement();
        }
        xml.writeEndElement();
        xml.writeEndElement();
        xml.writeEndElement();
        xml.writeStartElement("stats");
        xml.writeEmptyElement("problem_summary");
        xml.writeAttribute("errors", "0");
        xml.writeAttribute("infos", "0");
        xml.writeAttribute("problems", count);
        xml.writeAttribute("tasks", "0");
        xml.writeAttribute("warnings", count);
        xml.writeEndDocument();
        xml.close();
        return output.toString();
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
