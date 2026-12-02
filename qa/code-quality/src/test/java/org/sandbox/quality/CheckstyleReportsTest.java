package org.sandbox.quality;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckstyleReportsTest {
    private static final String SOURCE_GENERATOR = """
            import java.io.IOException;
            import java.io.UncheckedIOException;
            import java.util.Set;
            import javax.annotation.processing.AbstractProcessor;
            import javax.annotation.processing.RoundEnvironment;
            import javax.annotation.processing.SupportedAnnotationTypes;
            import javax.annotation.processing.SupportedSourceVersion;
            import javax.lang.model.SourceVersion;
            import javax.lang.model.element.TypeElement;
            @SupportedAnnotationTypes("*")
            @SupportedSourceVersion(SourceVersion.RELEASE_25)
            public class Gen extends AbstractProcessor {
                private boolean generated;
                @Override public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
                    if (!generated && !round.processingOver()) {
                        generated = true;
                        try (var output = processingEnv.getFiler().createSourceFile("generated.Example").openWriter()) {
                            output.write("package generated; public class Example {}");
                        } catch (IOException failure) {
                            throw new UncheckedIOException(failure);
                        }
                    }
                    return false;
                }
            }
            """;
    @TempDir Path root;

    @Test void everyCompiledProductionAndTestSourceMustBeChecked() throws IOException {
        Path main = source("module/src/main/java/Main.java");
        Path tests = source("module/src/test/java/MainTest.java");
        Path target = Files.createDirectories(root.resolve("module/target"));
        inputs(target, "compile/default-compile", main);
        inputs(target, "testCompile/default-testCompile", tests);
        report(target, main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        report(target, main, tests);
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
    }

    @Test void generatedSourcesFromTheCompilerLogAreInScope() throws IOException {
        Path main = source("module/src/main/java/Main.java");
        Path generated = source("module/target/generated-sources/annotations/Generated.java");
        Path target = root.resolve("module/target");
        inputs(target, "compile/default-compile", main);
        Files.writeString(target.resolve("quality-javac-main.log"),
                parsing(main) + parsing(generated) + "[total 1ms]\n", StandardCharsets.UTF_8);
        report(target, main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        report(target, main, generated);
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
    }

    @Test void realAnnotationProcessorSourcesRetainCompleteCoverage() throws IOException {
        Path generator = root.resolve("Gen.java");
        Files.writeString(generator, SOURCE_GENERATOR, StandardCharsets.UTF_8);
        Path processors = Files.createDirectories(root.resolve("processors"));
        var compiler = ToolProvider.getSystemJavaCompiler();
        var output = new ByteArrayOutputStream();
        assertEquals(0, compiler.run(null, output, output, "-proc:none", "-d", processors.toString(), generator.toString()),
                output.toString(StandardCharsets.UTF_8));
        Path main = source("module/src/main/java/Main.java");
        Path target = Files.createDirectories(root.resolve("module/target"));
        Path generated = Files.createDirectories(target.resolve("generated-sources/annotations"));
        output.reset();
        assertEquals(0, compiler.run(null, output, output, "-processorpath", processors.toString(), "-processor", "Gen",
                "-s", generated.toString(), "-d", target.resolve("classes").toString(), "-verbose", main.toString()),
                output.toString(StandardCharsets.UTF_8));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("DirectoryFileObject["));
        Files.write(target.resolve("quality-javac-main.log"), output.toByteArray());
        report(target, main, generated.resolve("generated/Example.java"));
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
        report(target, main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
    }

    @Test void ecjProductionAndTestBundleInputsAreInScope() throws IOException {
        Path main = source("bundle/src/Main.java");
        Path tests = source("bundle/tests/MainTest.java");
        Path target = Files.createDirectories(root.resolve("bundle/target"));
        ecj(target, "main", main);
        ecj(target, "test", tests);
        report(target, main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        report(target, main, tests);
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
    }

    @Test void missingMalformedAndReportedFailuresCannotPass() throws IOException {
        Path main = source("module/src/Main.java");
        Path target = Files.createDirectories(root.resolve("module/target"));
        inputs(target, "compile/default-compile", main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        for (String invalid : List.of("", "<checkstyle>", "<other version='14.1.0'/>", "<checkstyle/>",
                "<checkstyle version='14.1.0'><error message='analysis failed'/></checkstyle>",
                "<checkstyle version='14.1.0'><file name='" + xml(main) + "'>"
                        + "<error severity='warning' message='Empty statement'/></file></checkstyle>")) {
            Files.writeString(target.resolve("checkstyle-result.xml"), invalid, StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        }
    }

    @Test void duplicateAndSubstitutedFilesDoNotProveCoverage() throws IOException {
        Path main = source("module/src/Main.java");
        Path unrelated = source("module/src/Other.java");
        Path target = Files.createDirectories(root.resolve("module/target"));
        inputs(target, "compile/default-compile", main);
        report(target, unrelated);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        report(target, main, main);
        assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
    }

    @Test void anExternalSourceCannotMasqueradeAsRepositoryCoverage() throws IOException {
        Path target = Files.createDirectories(root.resolve("module/target"));
        Path external = Files.createTempFile("quality-checkstyle-outside-", ".java");
        try {
            Files.writeString(external, "class Outside {}", StandardCharsets.UTF_8);
            inputs(target, "compile/default-compile", external);
            report(target, external);
            assertThrows(IOException.class, () -> CheckstyleReports.verify(root, target));
        } finally {
            Files.deleteIfExists(external);
        }
    }

    @Test void sourceFreeModulesNeedNoInventedCoverage() throws IOException {
        Path target = Files.createDirectories(root.resolve("pom/target"));
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
        report(target);
        assertDoesNotThrow(() -> CheckstyleReports.verify(root, target));
    }

    private Path source(String name) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(Objects.requireNonNull(file.getParent()));
        Files.writeString(file, "class Example {}", StandardCharsets.UTF_8);
        return file;
    }

    private static void inputs(Path target, String execution, Path... files) throws IOException {
        Path list = target.resolve("maven-status/maven-compiler-plugin/" + execution + "/inputFiles.lst");
        Files.createDirectories(Objects.requireNonNull(list.getParent()));
        Files.write(list, List.of(files).stream().map(Path::toString).toList(), StandardCharsets.UTF_8);
    }

    private static void ecj(Path target, String scope, Path source) throws IOException {
        Path directory = Files.createDirectories(target.resolve("quality-ecj-" + scope));
        Files.writeString(directory.resolve("@dot.xml"),
                "<compiler><sources><source path='" + xml(source) + "'/></sources></compiler>", StandardCharsets.UTF_8);
    }

    private static String parsing(Path source) {
        return "[parsing started SimpleFileObject[" + source + "]]\n";
    }

    private static void report(Path target, Path... sources) throws IOException {
        StringBuilder xml = new StringBuilder("<checkstyle version='14.1.0'>");
        for (Path source : sources) {
            xml.append("<file name='").append(xml(source)).append("'/>");
        }
        Files.writeString(target.resolve("checkstyle-result.xml"), xml.append("</checkstyle>").toString(),
                StandardCharsets.UTF_8);
    }

    private static String xml(Path path) {
        return path.toString().replace("&", "&amp;").replace("'", "&apos;").replace("<", "&lt;");
    }
}
