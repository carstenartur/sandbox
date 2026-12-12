/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import com.fasterxml.jackson.databind.ObjectMapper;

class ProjectMathScanTest {
    @TempDir Path directory;
    @Test void realPipelineWritesActualRankedChangesWithoutMutatingTheInput() throws Exception {
        String source = "public class Sample { public int f(int u,int v,int w) { return (u & v) | (~u & w); } "
                + "public int g(int[] x,int[] z) { int c=x[0]; z[0]=c; return c; } }";
        Path java = directory.resolve("Sample.java"); Files.writeString(java, source);
        var compiler = ToolProvider.getSystemJavaCompiler(); assertNotNull(compiler);
        assertEquals(0, compiler.run(null, null, null, "--release", "17", "-d", directory.toString(), java.toString()));
        Path binary = archive("binary.jar", "Sample.class", Files.readAllBytes(directory.resolve("Sample.class")));
        Path sources = archive("sources.jar", "Sample.java", source.getBytes(StandardCharsets.UTF_8));
        Path profile = profile(); String hash = CorpusFiles.sha256(sources);
        Path output = directory.resolve("result");
        ProjectMathScan.main(new String[] {binary.toString(), sources.toString(), profile.toString(), output.toString(), hash, "17", "--tasks", "Sample.java"});
        var json = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        var inputs = new ObjectMapper().readTree(output.resolve("inputs.json").toFile());
        assertEquals("warning", inputs.path("compilerOptions")
                .path(org.eclipse.jdt.core.JavaCore.COMPILER_PB_UNNECESSARY_TYPE_CHECK).asText());
        assertTrue(json.path("files").get(0).path("originalWarnings").isArray());
        assertTrue(json.path("files").get(0).path("generatedWarnings").isArray());
        assertEquals("COMPLETED", json.path("status").asText());
        assertEquals(1, json.path("parsedFiles").asInt());
        assertEquals(0, json.path("parseErrorFiles").asInt());
        assertTrue(json.path("acceptedRegions").asInt() > 0);
        assertTrue(json.path("files").get(0).path("reviewCandidates").size() > 0);
        var tasks = json.path("files").get(0).path("computationTasks");
        assertEquals(2, tasks.size());
        var events = tasks.get(1).path("schedule");
        assertEquals(4, events.size());
        assertEquals("SOURCE_READ", events.get(0).path("kind").asText());
        assertEquals("LOCAL_COMMIT", events.get(1).path("kind").asText());
        assertEquals("ARRAY_STORE", events.get(2).path("kind").asText());
        assertEquals("RETURN", events.get(3).path("kind").asText());
        assertEquals(3, tasks.get(1).path("outputTypes").size());
        assertEquals(hash, CorpusFiles.sha256(sources)); assertEquals(source, Files.readString(java));
        assertNotEquals(source, Files.readString(output.resolve("generated/Sample.java")));
        assertTrue(Files.exists(output.resolve("COMPLETED")));
        var fixture = new Properties();
        try (var input = Files.newInputStream(output.resolve("benchmark.properties"))) { fixture.load(input); }
        assertEquals("sandbox.generated-corpus-fixture/v1", fixture.getProperty("schema"));
        assertEquals(CorpusFiles.sha256(binary), fixture.getProperty("binarySha256"));
        assertEquals(hash, fixture.getProperty("sourcesSha256"));
        assertEquals(CorpusFiles.sha256(output.resolve("original/Sample.java")), fixture.getProperty("original.Sample.java"));
        assertEquals(CorpusFiles.sha256(output.resolve("generated/Sample.java")), fixture.getProperty("generated.Sample.java"));
        assertEquals("17", fixture.getProperty("targetJava"));
        assertThrows(IOException.class, () -> ProjectMathScan.main(new String[] {binary.toString(), sources.toString(), profile.toString(), output.toString(), hash, "17"}));
    }
    @Test void incompleteProfileFailsBeforeAnalysis() throws Exception {
        Path path = directory.resolve("partial.properties"); Files.writeString(path, "cleanup.mathematics=true\n");
        assertThrows(IOException.class, () -> ProjectMathScan.profile(path, 17));
    }
    @Test void legacyProfileNeverGrantsPrivateStorageOrRelaxesRequiredKeys() throws Exception {
        Path path = profile();
        var expected = ProjectMathScan.profile(path, 17);
        String original = Files.readString(path);
        String flag = MathCleanUpOptions.PRIVATE_ARRAY_STORAGE + "=false\n";
        assertTrue(original.contains(flag));
        String legacy = original.replace(flag, "");
        Files.writeString(path, legacy);
        assertEquals(expected, ProjectMathScan.profile(path, 17));
        assertFalse(ProjectMathScan.profile(path, 17).privateArrayStorage());
        for (String invalid : java.util.List.of(
                legacy.replace(MathCleanUpOptions.WORK_BUDGET + "=1000000\n", ""),
                legacy + "cleanup.mathematics.privateArayStorage=true\n",
                legacy.replace(MathCleanUpOptions.CLEANUP + "=true", MathCleanUpOptions.CLEANUP + "=false"))) {
            Files.writeString(path, invalid);
            assertThrows(IOException.class, () -> ProjectMathScan.profile(path, 17), invalid);
        }
        Files.writeString(path, legacy + MathCleanUpOptions.PRIVATE_ARRAY_STORAGE + "=yes\n");
        assertThrows(IllegalArgumentException.class, () -> ProjectMathScan.profile(path, 17));
        Files.writeString(path, legacy + MathCleanUpOptions.PRIVATE_ARRAY_STORAGE + "=true\n");
        assertTrue(ProjectMathScan.profile(path, 17).privateArrayStorage());
    }
    @Test void strictReedMullerRetainsTheVerifiedRuntimeMaskSpan() throws Exception {
        String entry = "org/bouncycastle/pqc/crypto/hqc/ReedMuller.java";
        String binary = System.getProperty("sandbox.math.bc.mavenBinary");
        Path output = directory.resolve("reed-muller");
        ProjectMathScan.main(new String[] {binary, System.getProperty("sandbox.math.bc.mavenSources"),
                "qa/math-optimization/profiles/bc-strict.properties", output.toString(),
                "b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f", "17", entry});
        var mapper = new ObjectMapper(); var report = mapper.readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.path("status").asText());
        var candidates = report.path("files").get(0).path("reviewCandidates");
        assertTrue(java.util.stream.StreamSupport.stream(candidates.spliterator(), false)
                .anyMatch(e -> e.path("offset").asInt() == 2062 && e.path("length").asInt() == 42),
                "Missing accepted ReedMuller span 2062/42: " + candidates);
        var evidence = mapper.readTree(output.resolve("evidence/" + entry + ".json").toFile());
        var accepted = java.util.stream.StreamSupport.stream(evidence.spliterator(), false)
                .filter(e -> e.path("offset").asInt() == 2062 && e.path("length").asInt() == 42).findFirst().orElseThrow();
        assertEquals("int abs = (posMask & t) | (~posMask & -t);", accepted.path("original").asText());
        assertEquals("BITVECTOR_TRUTH_TABLE", accepted.path("proof").path("proofMethods").get(0).asText());
        assertTrue(accepted.path("cost").path("estimatedRuntimeImprovement").asBoolean());
        for (String variant : java.util.List.of("original", "generated")) {
            Path source = output.resolve(variant + "/" + entry);
            assertTrue(Files.readString(source).contains("int posMask = t > 0 ? -1 : 0;"));
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-cp", binary,
                    "-d", Files.createDirectory(output.resolve(variant + "-classes")).toString(), source.toString()));
        }
    }
    @Test void oversizedSearchRegionsRemainLocalToTheirOwnCalculations() throws Exception {
        String field = "org/bouncycastle/math/ec/custom/sec/SecT131Field.java";
        String rainbow = "org/bouncycastle/pqc/legacy/rainbow/GF2Field.java";
        Path output = directory.resolve("transport");
        ProjectMathScan.main(new String[] { System.getProperty("sandbox.math.bc.mavenBinary"),
                System.getProperty("sandbox.math.bc.mavenSources"), "qa/math-optimization/profiles/bc-mathematical.properties",
                output.toString(), "b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f", "17", field, rainbow });
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.path("status").asText());
        var file = report.path("files").get(0);
        assertEquals(field, file.path("path").asText());
        assertEquals(54, file.path("extractedRegions").asInt());
        var rejected = java.util.stream.StreamSupport.stream(file.path("diagnostics").spliterator(), false)
                .filter(d -> d.path("code").asText().equals("UNSUPPORTED"))
                .filter(d -> d.path("message").asText().contains("expanded frontier AST exceeds transport bound"))
                .map(d -> d.path("length").asInt()).toList();
        assertEquals(java.util.List.of(1351, 1406), rejected);
        var mixed = report.path("files").get(1);
        assertEquals(rainbow, mixed.path("path").asText());
        assertTrue(java.util.stream.StreamSupport.stream(mixed.path("diagnostics").spliterator(), false)
                .anyMatch(d -> d.path("message").asText().contains("expanded frontier AST exceeds transport bound")));
        assertTrue(java.util.stream.StreamSupport.stream(mixed.path("reviewCandidates").spliterator(), false)
                .anyMatch(c -> c.path("offset").asInt() == 7271 && c.path("length").asInt() == 189),
                "The proven scalar edit after an oversized region must still be emitted");
    }

    @Test void maintainedCorpusProfilesAreCompleteAndPreserveTheirExplicitBudgets() throws Exception {
        for (String name : java.util.List.of("bc-strict", "bc-mathematical", "swt-strict", "bc-bls", "bc-g2-observer")) {
            var options = ProjectMathScan.profile(Path.of("qa/math-optimization/profiles/" + name + ".properties"),
                    name.startsWith("swt") ? 21 : 17);
            boolean bls = name.equals("bc-bls"), observer = name.equals("bc-g2-observer");
            assertEquals(bls ? 20_000_000 : observer ? 3_000_000 : 1_000_000, options.workBudget());
            assertEquals(20_000, options.maxStates());
            assertEquals(observer ? 15 : 5, options.timeoutSeconds());
            assertEquals(name.equals("bc-mathematical") || bls, options.mathematicalOptIn());
            assertEquals(observer, options.rootObserverGuard());
            assertFalse(options.privateArrayStorage(), name);
        }
    }
    @Test void pinnedBouncyCastleVersionedSourcesAllQualify() throws Exception {
        String binary = System.getProperty("sandbox.math.bc.mavenBinary");
        String sources = System.getProperty("sandbox.math.bc.mavenSources");
        Path output = directory.resolve("versioned");
        var args = new ArrayList<>(java.util.List.of(binary, sources,
                "qa/math-optimization/profiles/bc-strict.properties", output.toString(),
                "b37ac84b1d5435ab7b8d166c16ab9f75e09f68f8ec50479bae433939b241b03f", "17"));
        try (var jar = new JarFile(sources)) {
            args.addAll(jar.stream().map(JarEntry::getName)
                    .filter(name -> name.startsWith("META-INF/versions/") && name.endsWith(".java"))
                    .toList());
        }
        assertEquals(27, args.size() - 6);
        ProjectMathScan.main(args.toArray(String[]::new));
        var report = new ObjectMapper().readTree(output.resolve("review.json").toFile());
        assertEquals("COMPLETED", report.path("status").asText());
        assertEquals(27, report.path("parsedFiles").asInt());
        assertEquals(0, report.path("parseErrorFiles").asInt());
        assertTrue(report.path("bcJava17UsesRuntimeApi").asBoolean());
        for (var entry : report.path("files")) {
            int release = entry.path("targetJava").asInt();
            assertEquals(release == 17 ? "running JDK" : "javac --release " + release, entry.path("platformApi").asText());
        }
    }
    private Path profile() throws Exception {
        var values = new HashMap<>(MathCleanUpOptions.defaults(17).toMap());
        values.put(MathCleanUpOptions.CLEANUP, "true"); values.put(MathCleanUpOptions.KINDS, "INT");
        values.put(MathCleanUpOptions.WORK_BUDGET, "1000000"); values.put(MathCleanUpOptions.MAX_STATES, "20000");
        values.put(MathCleanUpOptions.EXPLANATIONS, "NONE");
        var properties = new Properties(); properties.putAll(values); Path path = directory.resolve("profile.properties");
        try (var output = Files.newOutputStream(path)) { properties.store(output, "test input"); }
        return path;
    }
    private Path archive(String file, String entry, byte[] bytes) throws Exception {
        Path path = directory.resolve(file);
        try (var output = new JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new JarEntry(entry)); output.write(bytes); output.closeEntry();
        }
        return path;
    }
}
