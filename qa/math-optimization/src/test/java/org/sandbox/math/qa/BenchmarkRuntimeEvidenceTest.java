/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BenchmarkRuntimeEvidenceTest {
    @TempDir Path temporary;
    private static final String SOURCE = "0".repeat(64);
    private static final BenchmarkRuntimeEvidence.Trial TRIAL = new BenchmarkRuntimeEvidence.Trial("example.original", "integers", SOURCE);

    @Test void archivesTheExecutedOriginalAndGeneratedBytesAndRejectsMissingForks() throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of());
        for (String variant : List.of("original", "generated")) {
            try (var loader = new URLClassLoader(new java.net.URL[]{compiled.resolve(variant).toUri().toURL()}, null)) {
                var method = loader.loadClass("Computation").getMethod("apply", int.class);
                for (int value : new int[]{Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE})
                    assertEquals(value * 3 + 1, method.invoke(null, value));
            }
            assertArrayEquals(Files.readAllBytes(compiled.resolve(variant + "/Computation.class")),
                    Files.readAllBytes(snapshot.directory().resolve("compiled/" + variant + "/Computation.class")));
        }
        snapshot.complete();
        var result = BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1));
        assertEquals("COMPLETE", result.get("status"));
        assertEquals(1, ((List<?>) result.get("forks")).size());
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 2)));
        var other = new BenchmarkRuntimeEvidence.Trial(TRIAL.benchmark(), TRIAL.workload(), "1".repeat(64));
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(other, 1)));
    }

    @Test void copyingOneSuccessfulForkDoesNotSupplyASecondIndependentFork() throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of()); snapshot.complete();
        Path duplicate = Files.createDirectory(evidence.resolve("duplicate"));
        try (var paths = Files.walk(snapshot.directory())) {
            for (Path path : paths.toList()) {
                Path target = duplicate.resolve(snapshot.directory().relativize(path));
                if (Files.isDirectory(path)) Files.createDirectories(target); else Files.copy(path, target);
            }
        }
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 2)));
    }

    @ParameterizedTest @ValueSource(strings = {"original", "generated"})
    void internallyConsistentReceiptStillRequiresBothCompiledVariants(String variant) throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of()); snapshot.complete();
        Path archived = snapshot.directory().resolve("compiled/" + variant + "/Computation.class");
        Files.delete(archived);
        var json = new ObjectMapper();
        var before = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(snapshot.directory().resolve("before.json").toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode) before.path("compiledFiles")).remove(variant + "/Computation.class");
        rewriteReceipts(snapshot.directory(), before);
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1)));
    }

    @ParameterizedTest @ValueSource(strings = {"", "not-an-instant"})
    void processIdentityRequiresAValidStartInstant(String start) throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of()); snapshot.complete();
        var json = new ObjectMapper();
        var before = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(snapshot.directory().resolve("before.json").toFile());
        before.put("processStartedAt", start); rewriteReceipts(snapshot.directory(), before);
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1)));
    }

    @ParameterizedTest @ValueSource(strings = {"changed-class", "added-class", "removed-class", "dependency"})
    void afterCheckRejectsActualBinaryAndInventoryDrift(String mutation) throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        Path dependency = temporary.resolve("runtime.jar"); Files.write(dependency, new byte[]{1, 2, 3});
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of(dependency));
        Path target = compiled.resolve("generated/Computation.class");
        switch (mutation) {
            case "changed-class" -> Files.write(target, new byte[]{0});
            case "added-class" -> Files.copy(target, compiled.resolve("generated/Unexpected.class"));
            case "removed-class" -> Files.delete(target);
            case "dependency" -> Files.write(dependency, new byte[]{4, 5, 6});
            default -> throw new AssertionError(mutation);
        }
        assertThrows(IOException.class, snapshot::complete);
        assertFalse(Files.exists(snapshot.directory().resolve("completed.json")));
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1)));
    }

    @Test void archivedClassDriftAndMissingCompletionCannotBecomeSuccessfulEvidence() throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of());
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1)));
        snapshot.complete();
        BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1));
        Files.write(snapshot.directory().resolve("compiled/generated/Computation.class"), new byte[]{0});
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 1)));
    }

    @Test void laterValidButDifferentCompiledVariantIsNotMixedWithTheFirstFork() throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of()).complete();
        Path generated = compiled.resolve("generated");
        compile(generated, "x * 3 + 2");
        BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of()).complete();
        assertThrows(IOException.class, () -> BenchmarkRuntimeEvidence.verify(evidence, Map.of(TRIAL, 2)));
    }

    @Test void beforeReceiptIsImmutableAndContainsActualClasspathAndJvmBytes() throws Exception {
        Path compiled = compileVariants(), evidence = Files.createDirectory(temporary.resolve("evidence"));
        var snapshot = BenchmarkRuntimeEvidence.begin(evidence, compiled, TRIAL, List.of());
        var before = new ObjectMapper().readTree(snapshot.directory().resolve("before.json").toFile());
        assertEquals(System.getProperty("java.class.path"), before.path("classPath").asText());
        assertEquals(new ObjectMapper().valueToTree(java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()),
                before.path("jvmArguments"));
        Path java = Path.of(org.openjdk.jmh.util.Utils.getCurrentJvm()).toRealPath();
        assertEquals(CorpusFiles.sha256(java), before.path("runtimeFiles").path(java.toString()).asText());
        Path modules = Path.of(System.getProperty("java.home"), "lib/modules").toRealPath();
        assertEquals(CorpusFiles.sha256(modules), before.path("runtimeFiles").path(modules.toString()).asText());
        Path ownClass = Path.of(BenchmarkRuntimeEvidence.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .resolve(BenchmarkRuntimeEvidence.class.getName().replace('.', '/') + ".class").toRealPath();
        assertEquals(CorpusFiles.sha256(ownClass), before.path("runtimeFiles").path(ownClass.toString()).asText());
        Files.writeString(snapshot.directory().resolve("before.json"), "{}", StandardCharsets.UTF_8);
        assertThrows(IOException.class, snapshot::complete);
    }

    private Path compileVariants() throws Exception {
        Path root = Files.createDirectory(temporary.resolve("compiled"));
        compile(Files.createDirectory(root.resolve("original")), "x * 3 + 1");
        compile(Files.createDirectory(root.resolve("generated")), "(x << 1) + x + 1");
        return root;
    }

    private static void rewriteReceipts(Path directory, com.fasterxml.jackson.databind.node.ObjectNode before) throws Exception {
        var json = new ObjectMapper(); Path beforePath = directory.resolve("before.json"), completed = directory.resolve("completed.json");
        json.writeValue(beforePath.toFile(), before);
        var after = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(completed.toFile());
        after.set("compiledFiles", before.path("compiledFiles"));
        after.put("beforeSha256", CorpusFiles.sha256(beforePath)); json.writeValue(completed.toFile(), after);
    }

    private static void compile(Path output, String expression) throws Exception {
        Path source = output.resolve("Computation.java");
        Files.writeString(source, "public final class Computation { public static int apply(int x) { return "
                + expression + "; } }\n", StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-proc:none", "-Xlint:all", "-Werror", "-d", output.toString(), source.toString()));
    }
}
