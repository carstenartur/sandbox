/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import com.fasterxml.jackson.databind.ObjectMapper;

class SourceContextProjectScanTest {
    @TempDir Path directory;
    @Test void versionedSourcesUseTheirLanguageLevelAndNearestDefinitions() throws Exception {
        Path binary = archive("binary.jar", List.of());
        Path sources = archive("sources.jar", List.of(
                new Source("sample/Helper.java", "package sample; class Helper { static String base() { return \"base\"; } }"),
                new Source("sample/Use.java", "package sample; class Use { String value() { return Helper.base(); } }"),
                new Source("META-INF/versions/11/sample/Helper.java", "package sample; class Helper { static int overlay() { return 11; } }"),
                new Source("META-INF/versions/21/sample/Use.java", """
                    package sample;
                    class Use {
                        record Value(int number) {}
                        int value(Object input) {
                            return input instanceof Value(int number) ? number : Helper.overlay();
                        }
                    }
                    """)));
        Path output = directory.resolve("result");
        scan(binary, sources, output);
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.path("status").asText());
        assertEquals(4, report.path("parsedFiles").asInt());
        assertEquals(0, report.path("parseErrorFiles").asInt());
        var entries = report.path("files");
        assertEquals("META-INF/versions/21/sample/Use.java", entries.get(1).path("path").asText());
        assertEquals(21, entries.get(1).path("targetJava").asInt());
        assertEquals("sample/Use.java", entries.get(3).path("path").asText());
        assertEquals(17, entries.get(3).path("targetJava").asInt());
    }

    @Test void unresolvedSelectedSourceKeepsItsDiagnosticsAndFailsQualification() throws Exception {
        Path binary = archive("binary.jar", List.of());
        Path sources = archive("sources.jar", List.of(
                new Source("Broken.java", "class Broken { Missing dependency; }"),
                new Source("Valid.java", "class Valid {}")));
        Path output = directory.resolve("result");
        assertThrows(IOException.class, () -> scan(binary, sources, output));
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("FAILED_WITH_PARSE_ERRORS", report.path("status").asText());
        assertEquals(1, report.path("parsedFiles").asInt());
        assertEquals(1, report.path("parseErrorFiles").asInt());
        assertTrue(report.path("files").get(0).path("parseErrors").get(0).asText().contains("Missing"));
        assertFalse(Files.exists(output.resolve("COMPLETED")));
        assertFalse(Files.exists(output.resolve("benchmark.properties")));
    }

    @Test void versionedSourceResolvesBinaryOnlyDependenciesFromItsLayer() throws Exception {
        Path java = directory.resolve("Dependency.java");
        Files.writeString(java, "package sample; public class Dependency { public static int value() { return 11; } }");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "11", "-d", directory.toString(), java.toString()));
        var manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Multi-Release", "true");
        Path binary = directory.resolve("binary.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(binary), manifest)) {
            jar.putNextEntry(new JarEntry("META-INF/versions/11/sample/Dependency.class"));
            jar.write(Files.readAllBytes(directory.resolve("sample/Dependency.class")));
            jar.closeEntry();
        }
        Path sources = archive("sources.jar", List.of(new Source("META-INF/versions/11/sample/Use.java",
                "package sample; class Use { int value() { return Dependency.value(); } }")));
        Path output = directory.resolve("result");
        scan(binary, sources, output);
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.path("status").asText());
        assertEquals(1, report.path("parsedFiles").asInt());
        assertEquals(0, report.path("parseErrorFiles").asInt());
    }

    @ParameterizedTest
    @ValueSource(ints = {11, 17})
    void versionedSourceRejectsPlatformApisIntroducedAfterItsRelease(int release) throws Exception {
        Path binary = archive("binary.jar", List.of());
        Path sources = archive("sources.jar", List.of(
                new Source("META-INF/versions/" + release + "/sample/Use.java",
                        "package sample; class Use { int value() { return java.util.List.of(1).getFirst(); } }")));
        Path output = directory.resolve("result");
        assertThrows(IOException.class, () -> scan(binary, sources, output));
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("FAILED_WITH_PARSE_ERRORS", report.path("status").asText());
        assertTrue(report.path("files").get(0).path("parseErrors").get(0).asText().contains("getFirst"));
    }

    @Test void invalidModuleDescriptorFailsOnAnUnresolvedExport() throws Exception {
        Path binary = archive("binary.jar", List.of());
        Path sources = archive("sources.jar", List.of(
                new Source("META-INF/versions/9/module-info.java", "module sample.module { exports missing.pkg; }")));
        Path output = directory.resolve("result");
        assertThrows(IOException.class, () -> scan(binary, sources, output));
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("FAILED_WITH_PARSE_ERRORS", report.path("status").asText());
        assertEquals(1, report.path("parseErrorFiles").asInt());
        assertTrue(report.path("files").get(0).path("parseErrors").get(0).asText().contains("missing.pkg"));
    }

    @Test void selectedScanUsesOtherSourceDefinitionsWithoutCountingThemAsScanned() throws Exception {
        Path binary=archive("binary.jar", List.of()), sources=archive("sources.jar", List.of(
            new Source("sample/Constants.java", "package sample; import java.math.BigInteger; public class Constants { public static final BigInteger Q = new BigInteger(\"1fffffff\",16); }"),
            new Source("sample/Bridge.java", "package sample; import java.math.BigInteger; public class Bridge { public static final BigInteger P = Constants.Q; }"),
            new Source("sample/Sample.java", """
                package sample;
                import java.math.BigInteger;
                public class Sample {
                    private static final BigInteger P = Bridge.P;
                    public byte[] calculate(byte digit) {
                        byte[] bytes = new byte[48];
                        bytes[47] = digit;
                        BigInteger x = new BigInteger(1, bytes);
                        if (x.compareTo(P) >= 0) { throw new IllegalArgumentException("range"); }
                        BigInteger result = x.multiply(x).mod(P).multiply(x).mod(P)
                            .add(BigInteger.valueOf(4)).mod(P);
                        return result.toByteArray();
                    }
                }
                """)));
        Path output=directory.resolve("result");
        Path profile=profile();
        String sourceHash=CorpusFiles.sha256(sources),binaryHash=CorpusFiles.sha256(binary);
        ProjectMathScan.main(new String[]{binary.toString(),sources.toString(),profile.toString(),output.toString(),sourceHash,"17","sample/Sample.java"});
        var report=new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED",report.path("status").asText());
        assertEquals(1,report.path("parsedFiles").asInt());
        assertEquals(0,report.path("parseErrorFiles").asInt());
        assertEquals(1,report.path("acceptedRegions").asInt());
        assertEquals(2,report.path("files").get(0).path("sourceDependencies").size());
        String generated=Files.readString(output.resolve("generated/sample/Sample.java"));
        assertFalse(generated.contains("getClass()"),generated);
        assertTrue(generated.contains(".add(BigInteger.valueOf(4)).mod(P)"),generated);
        assertTrue(generated.contains("result reference identity may change"),"Ordinary Apply keeps the existing contract documentation");
        String review=Files.readString(output.resolve("review-only/sample/Sample.java"));
        String original=Files.readString(output.resolve("original/sample/Sample.java"));
        assertEquals(original.replace("x.multiply(x).mod(P).multiply(x).mod(P)","x.multiply(x).multiply(x)"),review);
        assertTrue(report.path("reviewOnlyWarning").asText().contains("contract"));
        assertTrue(report.path("files").get(0).path("reviewOnlySourceSha256").asText().matches("[0-9a-f]{64}"));
        assertEquals(sourceHash,CorpusFiles.sha256(sources));assertEquals(binaryHash,CorpusFiles.sha256(binary));
    }
    @Test void aChangedOrAdditionalSnapshotFileCannotBeQualified() throws Exception {
        Path root=Files.createDirectory(directory.resolve("snapshot")), source=root.resolve("Sample.java");
        Files.writeString(source,"class Sample {}\n");
        var hashes=java.util.Map.of(source.toAbsolutePath().normalize().toString(),CorpusFiles.sha256(source));
        assertDoesNotThrow(() -> ProjectMathScan.verifySourceSnapshot(root,hashes));
        Files.writeString(source,"class Other {}\n");
        assertThrows(java.io.IOException.class,() -> ProjectMathScan.verifySourceSnapshot(root,hashes));
        Files.writeString(source,"class Sample {}\n");
        Files.writeString(root.resolve("New.java"),"class New {}\n");
        assertThrows(java.io.IOException.class,() -> ProjectMathScan.verifySourceSnapshot(root,hashes));
    }
    private void scan(Path binary, Path sources, Path output) throws Exception {
        ProjectMathScan.main(new String[] {binary.toString(), sources.toString(), profile().toString(),
                output.toString(), CorpusFiles.sha256(sources), "17"});
    }
    private Path profile() throws Exception {
        var values=new HashMap<>(MathCleanUpOptions.defaults(17).toMap());
        values.put(MathCleanUpOptions.CLEANUP,"true");values.put(MathCleanUpOptions.KINDS,"BIG_INTEGER,INT,BYTE");
        values.put(MathCleanUpOptions.WORK_BUDGET,"1000000");values.put(MathCleanUpOptions.MAX_STATES,"20000");
        values.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN,"true");values.put(MathCleanUpOptions.EXPLANATIONS,"NONE");
        var properties=new Properties();properties.putAll(values);Path result=directory.resolve("profile.properties");
        try(var stream=Files.newOutputStream(result)){properties.store(stream,"Explicit test profile");}
        return result;
    }
    private record Source(String path,String text) { }
    private Path archive(String name,List<Source> sources) throws Exception {
        Path path=directory.resolve(name);
        try(var output=new JarOutputStream(Files.newOutputStream(path))) {
            for(var source:sources){output.putNextEntry(new JarEntry(source.path()));output.write(source.text().getBytes(StandardCharsets.UTF_8));output.closeEntry();}
        }
        return path;
    }
}
